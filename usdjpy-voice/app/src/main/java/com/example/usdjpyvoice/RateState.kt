package com.example.usdjpyvoice

import android.os.Handler
import android.os.Looper

/** サービスと画面で共有する最新状態。 */
object RateState {
    @Volatile var price: Double? = null
    @Volatile var priceTimeMs: Long = 0
    @Volatile var status: String = "停止中"
    @Volatile var running: Boolean = false

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()

    fun addListener(l: () -> Unit) { main.post { listeners.add(l) } }
    fun removeListener(l: () -> Unit) { main.post { listeners.remove(l) } }

    fun updatePrice(p: Double) {
        price = p
        priceTimeMs = System.currentTimeMillis()
        notifyChanged()
    }

    fun updateStatus(s: String) {
        status = s
        notifyChanged()
    }

    fun notifyChanged() {
        main.post { listeners.toList().forEach { it() } }
    }
}
