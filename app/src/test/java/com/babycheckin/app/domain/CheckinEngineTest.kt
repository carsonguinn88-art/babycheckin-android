package com.babycheckin.app.domain

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class CheckinEngineTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private class InMemoryCheckinStore : CheckinStore {
        private val items = linkedMapOf<Pair<String, String>, CheckinEntity>()
        private var nextId = 1L

        override suspend fun insertIdempotent(entity: CheckinEntity): Pair<CheckinEntity, Boolean> {
            val key = entity.localDate to entity.kind
            val existing = items[key]
            if (existing != null) {
                return existing to false
            }
            val saved = entity.copy(id = nextId++)
            items[key] = saved
            return saved to true
        }

        override suspend fun getByDate(localDate: String): List<CheckinEntity> {
            return items.values.filter { it.localDate == localDate }
        }
    }

    private fun millisAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return LocalDateTime.of(year, month, day, hour, minute)
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()
    }

    @Test
    fun windowCheck_respectsDynamicSettingsAndBoundaries() = runTest {
        val store = InMemoryCheckinStore()
        val engine = CheckinEngine(store, shanghai)
        val customSettings = AppSettingsEntity(
            arriveStart = "08:30",
            arriveEnd = "09:15",
            leaveStart = "15:00",
            leaveEnd = "17:30",
        )

        val beforeWindow = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_ARRIVE,
                occurredAtMillis = millisAt(2026, 12, 14, 8, 29),
            ),
            customSettings,
        )
        assertTrue(beforeWindow is CheckinResult.OutsideWindow)

        val atStart = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_ARRIVE,
                occurredAtMillis = millisAt(2026, 12, 14, 8, 30),
            ),
            customSettings,
        )
        assertTrue(atStart is CheckinResult.Success)
        assertTrue((atStart as CheckinResult.Success).created)

        val afterEnd = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_LEAVE,
                occurredAtMillis = millisAt(2026, 12, 14, 17, 31),
            ),
            customSettings,
        )
        assertTrue(afterEnd is CheckinResult.OutsideWindow)

        val atLeaveEnd = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_LEAVE,
                occurredAtMillis = millisAt(2026, 12, 14, 17, 30),
            ),
            customSettings,
        )
        assertTrue(atLeaveEnd is CheckinResult.Success)
        assertTrue((atLeaveEnd as CheckinResult.Success).created)
    }

    @Test
    fun bypassWindow_allowsManualBackfillOutsideWindow() = runTest {
        val store = InMemoryCheckinStore()
        val engine = CheckinEngine(store, shanghai)
        val settings = AppSettingsEntity()

        val result = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_ARRIVE,
                occurredAtMillis = millisAt(2026, 12, 14, 6, 15),
                source = CheckinEntity.SOURCE_MANUAL,
                note = "补录早到",
                bypassWindow = true,
            ),
            settings,
        )

        assertTrue(result is CheckinResult.Success)
        val success = result as CheckinResult.Success
        assertTrue(success.created)
        assertEquals("06:15", success.checkin.localTime)
        assertEquals(CheckinEntity.SOURCE_MANUAL, success.checkin.source)
        assertEquals("补录早到", success.checkin.note)
    }

    @Test
    fun idempotentWrite_returnsOriginalRecordWithoutOverwriting() = runTest {
        val store = InMemoryCheckinStore()
        val engine = CheckinEngine(store, shanghai)
        val settings = AppSettingsEntity()

        val firstMillis = millisAt(2026, 12, 14, 7, 50)
        val secondMillis = millisAt(2026, 12, 14, 8, 25)

        val first = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_ARRIVE,
                occurredAtMillis = firstMillis,
                note = "首次自动打卡",
            ),
            settings,
        ) as CheckinResult.Success

        val duplicate = engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_ARRIVE,
                occurredAtMillis = secondMillis,
                note = "重复触发",
            ),
            settings,
        ) as CheckinResult.Success

        assertTrue(first.created)
        assertFalse(duplicate.created)
        assertEquals(first.checkin.id, duplicate.checkin.id)
        assertEquals(firstMillis, duplicate.checkin.occurredAtMillis)
        assertEquals("07:50", duplicate.checkin.localTime)
        assertEquals("首次自动打卡", duplicate.checkin.note)
    }

    @Test
    fun todayStatus_evaluatesNextActionAndLateBoundary() = runTest {
        val store = InMemoryCheckinStore()
        val engine = CheckinEngine(store, shanghai)
        val settings = AppSettingsEntity(lateThreshold = "08:00")

        val emptyStatus = engine.getTodayStatus("2026-12-14", settings)
        assertEquals(CheckinEntity.KIND_ARRIVE, emptyStatus.nextAction)
        assertFalse(emptyStatus.isLate)

        // 恰好等于 lateThreshold 不算迟到
        engine.recordCheckin(
            CheckinRequest(
                kind = CheckinEntity.KIND_ARRIVE,
                occurredAtMillis = millisAt(2026, 12, 14, 8, 0),
            ),
            settings,
        )
        val onTimeStatus = engine.getTodayStatus("2026-12-14", settings)
        assertEquals(CheckinEntity.KIND_LEAVE, onTimeStatus.nextAction)
        assertFalse(onTimeStatus.isLate)

        // 严格大于 lateThreshold 判定迟到
        val lateStatus = engine.evaluateTodayStatus(
            localDate = "2026-12-15",
            records = listOf(
                CheckinEntity(
                    id = 10L,
                    kind = CheckinEntity.KIND_ARRIVE,
                    localDate = "2026-12-15",
                    occurredAtMillis = millisAt(2026, 12, 15, 8, 1),
                    localTime = "08:01",
                    createdAtMillis = 0L,
                ),
                CheckinEntity(
                    id = 11L,
                    kind = CheckinEntity.KIND_LEAVE,
                    localDate = "2026-12-15",
                    occurredAtMillis = millisAt(2026, 12, 15, 16, 40),
                    localTime = "16:40",
                    createdAtMillis = 0L,
                ),
            ),
            settings = settings,
        )
        assertNull(lateStatus.nextAction)
        assertTrue(lateStatus.isLate)
    }

    @Test
    fun crossMidnightWindow_allowsWrappedHours() {
        val store = InMemoryCheckinStore()
        val engine = CheckinEngine(store, shanghai)
        val overnightSettings = AppSettingsEntity(
            leaveStart = "22:00",
            leaveEnd = "02:00",
        )

        assertTrue(engine.isWithinWindow(CheckinEntity.KIND_LEAVE, "23:15", overnightSettings))
        assertTrue(engine.isWithinWindow(CheckinEntity.KIND_LEAVE, "01:30", overnightSettings))
        assertFalse(engine.isWithinWindow(CheckinEntity.KIND_LEAVE, "18:00", overnightSettings))
    }
}
