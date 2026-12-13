package com.babycheckin.app.service

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MonitorScheduleCalculatorTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    private fun zdt(year: Int, month: Int, day: Int, hour: Int, minute: Int): ZonedDateTime {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, shanghai)
    }

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return zdt(year, month, day, hour, minute).toInstant().toEpochMilli()
    }

    @Test
    fun insideArriveWindow_returnsActiveArriveAndTodayLeaveNext() {
        val settings = AppSettingsEntity()
        val plan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 8, 15), settings)

        assertNotNull(plan.activeWindow)
        assertEquals(CheckinEntity.KIND_ARRIVE, plan.activeWindow!!.kind)
        assertEquals(millis(2026, 12, 14, 7, 0), plan.activeWindow!!.startAtMillis)
        assertEquals(millis(2026, 12, 14, 9, 45), plan.activeWindow!!.endAtMillis)

        assertNotNull(plan.nextStart)
        assertEquals(CheckinEntity.KIND_LEAVE, plan.nextStart!!.kind)
        assertEquals(millis(2026, 12, 14, 16, 0), plan.nextStart!!.startAtMillis)
    }

    @Test
    fun insideLeaveWindow_returnsActiveLeaveAndNextDayArrive() {
        val settings = AppSettingsEntity()
        val plan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 17, 30), settings)

        assertNotNull(plan.activeWindow)
        assertEquals(CheckinEntity.KIND_LEAVE, plan.activeWindow!!.kind)
        assertEquals(millis(2026, 12, 14, 16, 0), plan.activeWindow!!.startAtMillis)
        assertEquals(millis(2026, 12, 14, 20, 0), plan.activeWindow!!.endAtMillis)

        assertNotNull(plan.nextStart)
        assertEquals(CheckinEntity.KIND_ARRIVE, plan.nextStart!!.kind)
        assertEquals(millis(2026, 12, 15, 7, 0), plan.nextStart!!.startAtMillis)
    }

    @Test
    fun betweenWindowsAtNoon_returnsNoActiveAndTodayLeaveNext() {
        val settings = AppSettingsEntity()
        val plan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 12, 0), settings)

        assertNull(plan.activeWindow)
        assertNotNull(plan.nextStart)
        assertEquals(CheckinEntity.KIND_LEAVE, plan.nextStart!!.kind)
        assertEquals(millis(2026, 12, 14, 16, 0), plan.nextStart!!.startAtMillis)
    }

    @Test
    fun afterLeaveWindowAtNight_returnsNoActiveAndNextDayArrive() {
        val settings = AppSettingsEntity()
        val plan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 21, 0), settings)

        assertNull(plan.activeWindow)
        assertNotNull(plan.nextStart)
        assertEquals(CheckinEntity.KIND_ARRIVE, plan.nextStart!!.kind)
        assertEquals(millis(2026, 12, 15, 7, 0), plan.nextStart!!.startAtMillis)
    }

    @Test
    fun toggleCombinationsAndCustomWindows_areEvaluatedDynamically() {
        // 仅开启上学
        val onlyArrive = AppSettingsEntity(
            arriveStart = "07:30",
            arriveEnd = "08:45",
            autoArriveEnabled = true,
            autoLeaveEnabled = false,
        )
        val noonPlan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 12, 0), onlyArrive)
        assertNull(noonPlan.activeWindow)
        assertEquals(CheckinEntity.KIND_ARRIVE, noonPlan.nextStart!!.kind)
        assertEquals(millis(2026, 12, 15, 7, 30), noonPlan.nextStart!!.startAtMillis)

        // 仅开启放学（自定义时段）
        val onlyLeave = AppSettingsEntity(
            leaveStart = "15:10",
            leaveEnd = "18:20",
            autoArriveEnabled = false,
            autoLeaveEnabled = true,
        )
        val morningPlan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 8, 0), onlyLeave)
        assertNull(morningPlan.activeWindow)
        assertEquals(CheckinEntity.KIND_LEAVE, morningPlan.nextStart!!.kind)
        assertEquals(millis(2026, 12, 14, 15, 10), morningPlan.nextStart!!.startAtMillis)

        // 两个开关全部关闭
        val allDisabled = AppSettingsEntity(
            autoArriveEnabled = false,
            autoLeaveEnabled = false,
        )
        val disabledPlan = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 8, 0), allDisabled)
        assertNull(disabledPlan.activeWindow)
        assertNull(disabledPlan.nextStart)
    }

    @Test
    fun exactBoundaryStartAndEnd_usesHalfOpenInterval() {
        val settings = AppSettingsEntity()

        // 07:00:00 恰好进入上学窗口
        val atStart = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 7, 0), settings)
        assertEquals(CheckinEntity.KIND_ARRIVE, atStart.activeWindow?.kind)

        // 09:45:00 窗口已结束，不再死循环拉起服务
        val atEnd = MonitorScheduleCalculator.calculate(zdt(2026, 12, 14, 9, 45), settings)
        assertNull(atEnd.activeWindow)
        assertEquals(CheckinEntity.KIND_LEAVE, atEnd.nextStart?.kind)
    }
}
