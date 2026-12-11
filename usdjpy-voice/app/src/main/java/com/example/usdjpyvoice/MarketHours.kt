package com.example.usdjpyvoice

import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

/**
 * FX市場の週末休場判定。
 * 一般的な慣行（ニューヨーク時間 金曜17:00 〜 日曜17:00 が休場）に従う。
 * NY時間で判定するため、夏時間の切り替えも自動で反映される
 * （日本時間では 冬: 土曜7:00〜月曜7:00、夏: 土曜6:00〜月曜6:00）。
 */
object MarketHours {
    private val NY: ZoneId = ZoneId.of("America/New_York")

    fun isWeekendClosed(now: Instant = Instant.now()): Boolean {
        val t = now.atZone(NY)
        return when (t.dayOfWeek) {
            DayOfWeek.FRIDAY -> t.hour >= 17
            DayOfWeek.SATURDAY -> true
            DayOfWeek.SUNDAY -> t.hour < 17
            else -> false
        }
    }
}
