package com.example.usdjpyvoice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import java.util.Locale

/** 常駐してレートを受信し、一定間隔で読み上げるサービス。 */
class RateService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_START = "start"
        const val ACTION_STOP = "stop"
        private const val CHANNEL_ID = "rate"
        private const val NOTIF_ID = 1
        private const val STALE_MS = 60_000L

        fun start(ctx: Context) {
            val i = Intent(ctx, RateService::class.java).setAction(ACTION_START)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, RateService::class.java).setAction(ACTION_STOP))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var source: RateSource? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private lateinit var prefs: Prefs

    private var lastSpokenSen: Long? = null
    private var staleAnnounced = false
    private var closedAnnounced = false

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            main.postDelayed(this, prefs.intervalSec * 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            return START_NOT_STICKY
        }
        if (RateState.running) return START_STICKY

        prefs = Prefs(this)
        createChannel()
        val notif = buildNotification("開始しています…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UsdJpyVoice::rate")
            .apply { setReferenceCounted(false); acquire() }

        tts = TextToSpeech(this, this)
        RateState.running = true
        RateState.price = null
        lastSpokenSen = null
        main.post(tick)
        return START_STICKY
    }

    override fun onInit(status: Int) {
        val t = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            RateState.updateStatus("音声エンジンの初期化に失敗しました")
            return
        }
        val r = t.setLanguage(Locale.JAPAN)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            RateState.updateStatus("日本語音声が未インストールです（設定 > 音声出力 で追加）")
        }
        // ナビ音声扱い: 音楽などを一時的に小さくして読み上げる
        t.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        ttsReady = true
    }

    private fun onTick() {
        // 週末休場
        if (prefs.weekendPause && MarketHours.isWeekendClosed()) {
            if (source != null) {
                source?.stop(); source = null
            }
            if (!closedAnnounced) {
                speak("市場は休場中です。再開時に読み上げを再開します")
                closedAnnounced = true
            }
            RateState.updateStatus("休場中（週明けに自動再開）")
            updateNotification("休場中")
            return
        }
        closedAnnounced = false

        if (source == null) {
            source = createSource().also { src ->
                src.start(
                    onPrice = { p -> RateState.updatePrice(p) },
                    onStatus = { s -> RateState.updateStatus(s) }
                )
            }
            RateState.priceTimeMs = System.currentTimeMillis()
            return
        }

        val price = RateState.price ?: return
        val age = System.currentTimeMillis() - RateState.priceTimeMs
        if (age > STALE_MS) {
            if (!staleAnnounced) {
                speak("レートの更新が止まっています")
                staleAnnounced = true
            }
            updateNotification("更新停止中（最終 ${"%.3f".format(price)}）")
            return
        }
        staleAnnounced = false

        val text = SpeechFormatter.build(price, lastSpokenSen, prefs.speakChange)
        if (speak(text)) lastSpokenSen = SpeechFormatter.toSen(price)
        updateNotification("USD/JPY ${"%.3f".format(price)}")
    }

    /** 読み上げ中なら今回は飛ばす（音声が溜まって遅れるのを防ぐ）。 */
    private fun speak(text: String): Boolean {
        val t = tts ?: return false
        if (!ttsReady || t.isSpeaking) return false
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "rate")
        return true
    }

    private fun createSource(): RateSource {
        val p = prefs.provider
        val key = prefs.apiKey(p)
        return when (p) {
            Provider.OANDA -> OandaSource(key, prefs.oandaAccountId)
            Provider.FINNHUB -> FinnhubSource(key)
            Provider.TWELVE_DATA -> TwelveDataSource(key, prefs.intervalSec)
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "レート読み上げ", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RateService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle("ドル円読み上げ")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
    }

    private fun stopEverything() {
        main.removeCallbacks(tick)
        source?.stop(); source = null
        tts?.stop(); tts?.shutdown(); tts = null; ttsReady = false
        wakeLock?.let { if (it.isHeld) it.release() }; wakeLock = null
        RateState.running = false
        RateState.updateStatus("停止中")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (RateState.running) stopEverything()
        super.onDestroy()
    }
}
