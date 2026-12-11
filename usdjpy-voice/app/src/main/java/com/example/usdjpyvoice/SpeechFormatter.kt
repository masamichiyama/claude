package com.example.usdjpyvoice

import kotlin.math.abs
import kotlin.math.roundToLong

/** レートを日本語の読み上げ文に変換する（Android非依存なので単体テスト可能）。 */
object SpeechFormatter {

    /** 価格を銭単位の整数に丸める（例: 156.234 -> 15623）。 */
    fun toSen(price: Double): Long = (price * 100).roundToLong()

    /** 例: 15623 -> "156円23銭"、15600 -> "156円ちょうど" */
    fun senToJapanese(totalSen: Long): String {
        val yen = totalSen / 100
        val sen = totalSen % 100
        return if (sen == 0L) "${yen}円ちょうど" else "${yen}円${sen}銭"
    }

    /** 差分（銭）を "プラス2銭" "マイナス1円5銭" "変わらず" に変換する。 */
    fun diffToJapanese(diffSen: Long): String {
        if (diffSen == 0L) return "変わらず"
        val sign = if (diffSen > 0) "プラス" else "マイナス"
        val a = abs(diffSen)
        val yen = a / 100
        val sen = a % 100
        val body = when {
            yen == 0L -> "${sen}銭"
            sen == 0L -> "${yen}円"
            else -> "${yen}円${sen}銭"
        }
        return sign + body
    }

    /**
     * 読み上げ文を作る。
     * @param previousSen 前回読み上げた価格（銭）。初回は null。
     */
    fun build(price: Double, previousSen: Long?, speakChange: Boolean): String {
        val cur = toSen(price)
        val head = senToJapanese(cur)
        if (!speakChange || previousSen == null) return head
        return "$head、前回比${diffToJapanese(cur - previousSen)}"
    }
}
