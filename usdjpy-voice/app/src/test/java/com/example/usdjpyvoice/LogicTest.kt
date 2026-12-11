package com.example.usdjpyvoice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime
import java.time.ZoneId

class LogicTest {
    @Test fun formatsPrice() {
        assertEquals("156円23銭", SpeechFormatter.build(156.234, null, true))
        assertEquals("156円24銭", SpeechFormatter.build(156.236, null, true))
        assertEquals("157円ちょうど", SpeechFormatter.build(156.998, null, true))
        assertEquals("156円5銭", SpeechFormatter.build(156.05, null, false))
    }

    @Test fun formatsDiff() {
        assertEquals("156円23銭、前回比プラス2銭", SpeechFormatter.build(156.23, 15621, true))
        assertEquals("156円23銭、前回比マイナス1円5銭", SpeechFormatter.build(156.23, 15728, true))
        assertEquals("156円23銭、前回比変わらず", SpeechFormatter.build(156.231, 15623, true))
        assertEquals("156円23銭、前回比プラス1円", SpeechFormatter.build(156.23, 15523, true))
        assertEquals("156円23銭", SpeechFormatter.build(156.23, 15621, false))
    }

    private fun tokyo(s: String) = ZonedDateTime.parse("${s}+09:00[Asia/Tokyo]").toInstant()

    @Test fun weekendWinter() {
        // 2026-12-12 は土曜。冬時間: 土曜7:00 JST に休場開始
        assertFalse(MarketHours.isWeekendClosed(tokyo("2026-12-12T06:59")))
        assertTrue(MarketHours.isWeekendClosed(tokyo("2026-12-12T07:00")))
        assertTrue(MarketHours.isWeekendClosed(tokyo("2026-12-14T06:59")))
        assertFalse(MarketHours.isWeekendClosed(tokyo("2026-12-14T07:00")))
    }

    @Test fun weekendSummer() {
        // 2026-07-11 は土曜。夏時間: 土曜6:00 JST に休場開始
        assertFalse(MarketHours.isWeekendClosed(tokyo("2026-07-11T05:59")))
        assertTrue(MarketHours.isWeekendClosed(tokyo("2026-07-11T06:00")))
        assertFalse(MarketHours.isWeekendClosed(tokyo("2026-07-13T06:00")))
    }
}
