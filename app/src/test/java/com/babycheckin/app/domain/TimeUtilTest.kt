package com.babycheckin.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TimeUtilTest {

    @Test
    fun hmToMinutes_validAndBoundaryValues() {
        assertEquals(0, TimeUtil.hmToMinutes("00:00"))
        assertEquals(480, TimeUtil.hmToMinutes("08:00"))
        assertEquals(1439, TimeUtil.hmToMinutes("23:59"))
    }

    @Test
    fun hmToMinutes_invalidValuesThrow() {
        assertThrows(IllegalArgumentException::class.java) { TimeUtil.hmToMinutes("24:00") }
        assertThrows(IllegalArgumentException::class.java) { TimeUtil.hmToMinutes("08:60") }
        assertThrows(IllegalArgumentException::class.java) { TimeUtil.hmToMinutes("8:00") }
    }

    @Test
    fun minutesToHm_roundsAndFormats() {
        assertEquals("00:00", TimeUtil.minutesToHm(0))
        assertEquals("08:01", TimeUtil.minutesToHm(480.6))
        assertEquals("23:59", TimeUtil.minutesToHm(1439))
    }

    @Test
    fun localDateAndTime_handlesUtcMidnightCrossOver() {
        // 2026-12-12T16:30:00Z -> Asia/Shanghai 2026-12-13 00:30
        val millis = Instant.parse("2026-12-12T16:30:00Z").toEpochMilli()
        val shanghai = ZoneId.of("Asia/Shanghai")
        assertEquals("2026-12-13", TimeUtil.localDateOf(millis, shanghai))
        assertEquals("00:30", TimeUtil.localTimeOf(millis, shanghai))
    }
}
