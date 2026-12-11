package com.example.usdjpyvoice

import android.content.Context

enum class Provider(val label: String, val help: String) {
    OANDA(
        "OANDA デモ口座（ストリーミング・推奨）",
        "OANDAのデモ(Practice)口座でAPIアクセストークンを発行して入力。価格が随時配信されます。"
    ),
    FINNHUB(
        "Finnhub（WebSocket）",
        "finnhub.io で無料APIキーを取得して入力。無料プランで為替が配信されるかは未確認です。"
    ),
    TWELVE_DATA(
        "Twelve Data（定期取得）",
        "twelvedata.com で無料APIキーを取得して入力。無料枠の回数制限があるため、取得は読み上げ間隔ごと（最短8秒）。1日の上限を超えると止まります。"
    )
}

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var provider: Provider
        get() = runCatching { Provider.valueOf(sp.getString("provider", null) ?: "") }
            .getOrDefault(Provider.OANDA)
        set(v) = sp.edit().putString("provider", v.name).apply()

    fun apiKey(p: Provider): String = sp.getString("key_${p.name}", "") ?: ""
    fun setApiKey(p: Provider, v: String) = sp.edit().putString("key_${p.name}", v.trim()).apply()

    var oandaAccountId: String
        get() = sp.getString("oanda_account", "") ?: ""
        set(v) = sp.edit().putString("oanda_account", v.trim()).apply()

    var intervalSec: Int
        get() = sp.getInt("interval", 10)
        set(v) = sp.edit().putInt("interval", v.coerceIn(3, 3600)).apply()

    var speakChange: Boolean
        get() = sp.getBoolean("speak_change", true)
        set(v) = sp.edit().putBoolean("speak_change", v).apply()

    var weekendPause: Boolean
        get() = sp.getBoolean("weekend_pause", true)
        set(v) = sp.edit().putBoolean("weekend_pause", v).apply()
}
