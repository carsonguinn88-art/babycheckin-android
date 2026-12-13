package com.babycheckin.app.domain

import com.babycheckin.app.data.db.CheckinEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsEngineTest {

    private fun record(
        id: Long,
        date: String,
        kind: String,
        localTime: String,
    ): CheckinEntity {
        return CheckinEntity(
            id = id,
            kind = kind,
            localDate = date,
            occurredAtMillis = id * 1000L,
            localTime = localTime,
            createdAtMillis = id * 1000L,
        )
    }

    @Test
    fun computeMonthlyStats_matchesCompleteMissingAndLateCounts() {
        val records = listOf(
            // 12-01: 07:50 -> 16:50 (完整, 准时, 540 分钟)
            record(1, "2026-12-01", CheckinEntity.KIND_ARRIVE, "07:50"),
            record(2, "2026-12-01", CheckinEntity.KIND_LEAVE, "16:50"),
            // 12-02: 08:00 -> 17:00 (完整, 恰好等于阈值不算迟到, 540 分钟)
            record(3, "2026-12-02", CheckinEntity.KIND_ARRIVE, "08:00"),
            record(4, "2026-12-02", CheckinEntity.KIND_LEAVE, "17:00"),
            // 12-03: 08:10 (仅上学, 迟到, 缺放学卡)
            record(5, "2026-12-03", CheckinEntity.KIND_ARRIVE, "08:10"),
            // 12-04: 17:10 (仅放学, 缺上学卡)
            record(6, "2026-12-04", CheckinEntity.KIND_LEAVE, "17:10"),
        )

        val stats = StatsEngine.computeMonthlyStats(records, lateThreshold = "08:00")

        assertEquals(3, stats.schoolDays)
        assertEquals(2, stats.completeDays)
        assertEquals(listOf("2026-12-03", "2026-12-04"), stats.missingDates)
        assertEquals(1, stats.lateCount)
        assertEquals(480.0, stats.avgArriveMinutes!!, 0.001) // (470 + 480 + 490) / 3 = 480.0
        assertEquals("08:00", stats.avgArriveHm)
        assertEquals("07:50", stats.earliestArriveHm)
        assertEquals("08:10", stats.latestArriveHm)
        assertEquals(1020.0, stats.avgLeaveMinutes!!, 0.001) // (1010 + 1020 + 1030) / 3 = 1020.0
        assertEquals("17:00", stats.avgLeaveHm)
        assertEquals(listOf(540, 540), stats.durationMinutesList)
        assertEquals(540, stats.avgSchoolMinutes)
    }

    @Test
    fun computeMonthlyStats_handlesCrossDayAndNonPositiveDuration() {
        val records = listOf(
            // 跨天场景：12-10 只有 arrive，12-11 只有 leave
            record(1, "2026-12-10", CheckinEntity.KIND_ARRIVE, "23:30"),
            record(2, "2026-12-11", CheckinEntity.KIND_LEAVE, "00:15"),
            // 同一天异常逆序时间（leave <= arrive），计入 completeDays 但不计入正的在园时长
            record(3, "2026-12-12", CheckinEntity.KIND_ARRIVE, "09:00"),
            record(4, "2026-12-12", CheckinEntity.KIND_LEAVE, "08:30"),
        )

        val stats = StatsEngine.computeMonthlyStats(records, lateThreshold = "08:00")

        assertEquals(2, stats.schoolDays)
        assertEquals(1, stats.completeDays)
        assertEquals(listOf("2026-12-10", "2026-12-11"), stats.missingDates)
        assertEquals(2, stats.lateCount)
        assertTrue(stats.durationMinutesList.isEmpty())
        assertEquals(0, stats.avgSchoolMinutes)
    }

    @Test
    fun computeMonthlyStats_handlesEmptyRecords() {
        val stats = StatsEngine.computeMonthlyStats(emptyList(), lateThreshold = "08:00")

        assertEquals(0, stats.schoolDays)
        assertEquals(0, stats.completeDays)
        assertTrue(stats.missingDates.isEmpty())
        assertEquals(0, stats.lateCount)
        assertNull(stats.avgArriveMinutes)
        assertNull(stats.avgArriveHm)
        assertNull(stats.earliestArriveHm)
        assertNull(stats.latestArriveHm)
        assertNull(stats.avgLeaveMinutes)
        assertNull(stats.avgLeaveHm)
        assertTrue(stats.durationMinutesList.isEmpty())
        assertEquals(0, stats.avgSchoolMinutes)
    }
}
