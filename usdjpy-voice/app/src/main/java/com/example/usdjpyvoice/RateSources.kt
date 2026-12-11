package com.example.usdjpyvoice

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** 価格の取得元。start() 後、別スレッドから onPrice / onStatus を呼ぶ。 */
interface RateSource {
    fun start(onPrice: (Double) -> Unit, onStatus: (String) -> Unit)
    fun stop()
}

private val baseClient: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .build()

/**
 * OANDA v20 デモ口座のプライスストリーム。
 * 改行区切りJSONで PRICE と HEARTBEAT（約5秒ごと）が届く。
 */
class OandaSource(private val token: String, private var accountId: String) : RateSource {
    private val client = baseClient.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()
    @Volatile private var running = false
    @Volatile private var call: okhttp3.Call? = null
    private var thread: Thread? = null

    override fun start(onPrice: (Double) -> Unit, onStatus: (String) -> Unit) {
        running = true
        thread = Thread {
            var backoff = 2000L
            while (running) {
                try {
                    if (accountId.isBlank()) {
                        onStatus("OANDA: 口座IDを取得中…")
                        accountId = fetchAccountId()
                    }
                    onStatus("OANDA: 接続中…")
                    val req = Request.Builder()
                        .url("https://stream-fxpractice.oanda.com/v3/accounts/$accountId/pricing/stream?instruments=USD_JPY")
                        .header("Authorization", "Bearer $token")
                        .build()
                    val c = client.newCall(req)
                    call = c
                    c.execute().use { resp ->
                        checkOk(resp, "OANDA")
                        onStatus("OANDA: 受信中")
                        backoff = 2000L
                        val src = resp.body!!.source()
                        while (running) {
                            val line = src.readUtf8Line() ?: break
                            if (line.isBlank()) continue
                            val o = JSONObject(line)
                            if (o.optString("type") == "PRICE") {
                                val bid = o.getJSONArray("bids").getJSONObject(0).getString("price").toDouble()
                                val ask = o.getJSONArray("asks").getJSONObject(0).getString("price").toDouble()
                                onPrice((bid + ask) / 2.0)
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (!running) break
                    onStatus("OANDA: エラー（${e.message}）。再接続します")
                }
                if (running) sleepQuiet(backoff)
                backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }.also { it.start() }
    }

    private fun fetchAccountId(): String {
        val req = Request.Builder()
            .url("https://api-fxpractice.oanda.com/v3/accounts")
            .header("Authorization", "Bearer $token")
            .build()
        client.newCall(req).execute().use { resp ->
            checkOk(resp, "OANDA")
            val arr = JSONObject(resp.body!!.string()).getJSONArray("accounts")
            if (arr.length() == 0) throw IllegalStateException("口座が見つかりません")
            return arr.getJSONObject(0).getString("id")
        }
    }

    override fun stop() {
        running = false
        call?.cancel()
        thread?.interrupt()
    }
}

/** Finnhub WebSocket（シンボル OANDA:USD_JPY）。 */
class FinnhubSource(private val token: String) : RateSource {
    private val client = baseClient.newBuilder().pingInterval(20, TimeUnit.SECONDS).build()
    @Volatile private var running = false
    @Volatile private var ws: WebSocket? = null
    private var onPrice: (Double) -> Unit = {}
    private var onStatus: (String) -> Unit = {}
    private var backoff = 2000L

    override fun start(onPrice: (Double) -> Unit, onStatus: (String) -> Unit) {
        this.onPrice = onPrice
        this.onStatus = onStatus
        running = true
        connect()
    }

    private fun connect() {
        if (!running) return
        onStatus("Finnhub: 接続中…")
        val req = Request.Builder().url("wss://ws.finnhub.io?token=$token").build()
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                backoff = 2000L
                webSocket.send("""{"type":"subscribe","symbol":"OANDA:USD_JPY"}""")
                onStatus("Finnhub: 受信待ち（価格が届かない場合は無料プラン対象外の可能性）")
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                when (o.optString("type")) {
                    "trade" -> {
                        val data = o.optJSONArray("data") ?: return
                        if (data.length() == 0) return
                        val p = data.getJSONObject(data.length() - 1).optDouble("p", Double.NaN)
                        if (!p.isNaN()) {
                            onStatus("Finnhub: 受信中")
                            onPrice(p)
                        }
                    }
                    "error" -> onStatus("Finnhub: ${o.optString("msg")}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!running) return
                onStatus("Finnhub: エラー（${response?.code ?: t.message}）。再接続します")
                retry()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (running) retry()
            }
        })
    }

    private fun retry() {
        Thread {
            sleepQuiet(backoff)
            backoff = (backoff * 2).coerceAtMost(60_000L)
            connect()
        }.start()
    }

    override fun stop() {
        running = false
        ws?.close(1000, null)
        ws = null
    }
}

/** Twelve Data の /price を定期取得（無料枠: 毎分の回数制限あり → 最短8秒間隔）。 */
class TwelveDataSource(private val apiKey: String, intervalSec: Int) : RateSource {
    private val client = baseClient.newBuilder().readTimeout(15, TimeUnit.SECONDS).build()
    private val periodMs = intervalSec.coerceAtLeast(8) * 1000L
    @Volatile private var running = false
    private var thread: Thread? = null

    override fun start(onPrice: (Double) -> Unit, onStatus: (String) -> Unit) {
        running = true
        thread = Thread {
            while (running) {
                try {
                    val req = Request.Builder()
                        .url("https://api.twelvedata.com/price?symbol=USD/JPY&apikey=$apiKey")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        checkOk(resp, "Twelve Data")
                        val o = JSONObject(resp.body!!.string())
                        if (o.has("price")) {
                            onStatus("Twelve Data: 取得中（${periodMs / 1000}秒ごと）")
                            onPrice(o.getString("price").toDouble())
                        } else {
                            onStatus("Twelve Data: ${o.optString("message", "不明な応答")}")
                        }
                    }
                } catch (e: Exception) {
                    if (!running) break
                    onStatus("Twelve Data: エラー（${e.message}）")
                }
                sleepQuiet(periodMs)
            }
        }.also { it.start() }
    }

    override fun stop() {
        running = false
        thread?.interrupt()
    }
}

private fun checkOk(resp: Response, name: String) {
    if (!resp.isSuccessful) {
        val hint = when (resp.code) {
            401, 403 -> "キー/トークンが無効です"
            429 -> "回数制限を超えました"
            else -> "HTTP ${resp.code}"
        }
        throw IllegalStateException("$name: $hint")
    }
}

private fun sleepQuiet(ms: Long) {
    try { Thread.sleep(ms) } catch (_: InterruptedException) { }
}
