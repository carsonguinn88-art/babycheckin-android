package com.babycheckin.app.location

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class GeofenceEvaluatorTest {

    private val shanghai = ZoneId.of("Asia/Shanghai")

    // 使用天安门公开坐标作为测试基准学校点
    private val schoolLat = 39.908722
    private val schoolLng = 116.397499

    private fun defaultSettings(
        fenceRadiusM: Int = 200,
        dwellSeconds: Int = 120,
        minAccuracyM: Int = 100,
        autoArriveEnabled: Boolean = true,
        autoLeaveEnabled: Boolean = true,
    ): AppSettingsEntity {
        return AppSettingsEntity(
            schoolLat = schoolLat,
            schoolLng = schoolLng,
            fenceRadiusM = fenceRadiusM,
            dwellSeconds = dwellSeconds,
            minAccuracyM = minAccuracyM,
            arriveStart = "07:00",
            arriveEnd = "09:45",
            leaveStart = "16:00",
            leaveEnd = "20:00",
            autoArriveEnabled = autoArriveEnabled,
            autoLeaveEnabled = autoLeaveEnabled,
        )
    }

    /**
     * 在学校正北方向偏移指定米数生成 WGS-84 测试坐标。
     */
    private fun pointNorthMeters(meters: Double): Pair<Double, Double> {
        val dLat = meters / 111_195.0
        return (schoolLat + dLat) to schoolLng
    }

    private fun ts(hour: Int, minute: Int, second: Int = 0): Long {
        return LocalDateTime.of(2026, 12, 14, hour, minute, second)
            .atZone(shanghai)
            .toInstant()
            .toEpochMilli()
    }

    @Test
    fun unconfiguredSchool_returnsUnconfiguredState() {
        val evaluator = GeofenceEvaluator(shanghai)
        val settings = AppSettingsEntity(schoolLat = null, schoolLng = null)
        val snap = evaluator.evaluate(
            LocationSample(schoolLat, schoolLng, 10f, ts(8, 0), "gps"),
            settings,
        )
        assertEquals(GeofenceState.UNCONFIGURED, snap.state)
        assertNull(snap.distanceM)
    }

    @Test
    fun lowAccuracyNoise_preservesDwellUntil60sTimeout() {
        val evaluator = GeofenceEvaluator(shanghai)
        val settings = defaultSettings(dwellSeconds = 120, minAccuracyM = 100)

        // 08:00:00 进入围栏开始累计
        val s1 = evaluator.evaluate(LocationSample(schoolLat, schoolLng, 15f, ts(8, 0, 0), "gps"), settings)
        assertEquals(GeofenceState.IN_FENCE_DWELLING, s1.state)
        assertEquals(0, s1.elapsedDwellSeconds)

        // 08:00:30 有效点：累计 30s
        val s2 = evaluator.evaluate(LocationSample(schoolLat, schoolLng, 20f, ts(8, 0, 30), "gps"), settings)
        assertEquals(30, s2.elapsedDwellSeconds)

        // 08:01:15 低精度噪点（45s 距上次有效点 <= 60s），不立即清零停留
        val (farLat, farLng) = pointNorthMeters(500.0)
        val noise1 = evaluator.evaluate(LocationSample(farLat, farLng, 250f, ts(8, 1, 15), "network"), settings)
        assertEquals(GeofenceState.LOW_ACCURACY, noise1.state)
        assertEquals(75, noise1.elapsedDwellSeconds)

        // 08:01:25 恢复有效点，从 08:00:00 起算累计 85s
        val s3 = evaluator.evaluate(LocationSample(schoolLat, schoolLng, 12f, ts(8, 1, 25), "gps"), settings)
        assertEquals(GeofenceState.IN_FENCE_DWELLING, s3.state)
        assertEquals(85, s3.elapsedDwellSeconds)

        // 08:02:26 距离上次有效点 (08:01:25) 超过 60 秒且仍为低精度点 -> 重置停留
        val noiseTimeout = evaluator.evaluate(LocationSample(farLat, farLng, 300f, ts(8, 2, 26), "network"), settings)
        assertEquals(GeofenceState.LOW_ACCURACY, noiseTimeout.state)
        assertEquals(0, noiseTimeout.elapsedDwellSeconds)
    }

    @Test
    fun minorSingleOvershoot_preservesDwell_consecutiveOrMajorOvershoot_resets() {
        val evaluator = GeofenceEvaluator(shanghai)
        val settings = defaultSettings(fenceRadiusM = 200, dwellSeconds = 120)

        // 08:00:00 进入围栏
        evaluator.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 0, 0), "gps"), settings)

        // 08:00:40 单次轻微越界（215m <= 200 + 30），保留停留
        val (minorLat, minorLng) = pointNorthMeters(215.0)
        val minor = evaluator.evaluate(LocationSample(minorLat, minorLng, 10f, ts(8, 0, 40), "gps"), settings)
        assertEquals(GeofenceState.IN_FENCE_DWELLING, minor.state)
        assertEquals(40, minor.elapsedDwellSeconds)

        // 08:01:00 回到围栏内，越界计数清零，停留继续累计到 60s
        val backIn = evaluator.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 1, 0), "gps"), settings)
        assertEquals(60, backIn.elapsedDwellSeconds)

        // 08:01:10 第一次轻微越界 -> 保留 70s
        val out1 = evaluator.evaluate(LocationSample(minorLat, minorLng, 10f, ts(8, 1, 10), "gps"), settings)
        assertEquals(GeofenceState.IN_FENCE_DWELLING, out1.state)
        assertEquals(70, out1.elapsedDwellSeconds)

        // 08:01:20 连续第二次越界 -> 重置停留并变为 OUTSIDE
        val out2 = evaluator.evaluate(LocationSample(minorLat, minorLng, 10f, ts(8, 1, 20), "gps"), settings)
        assertEquals(GeofenceState.OUTSIDE, out2.state)
        assertEquals(0, out2.elapsedDwellSeconds)

        // 重新进入围栏后再测试单次大幅越界 (> 200 + 30) 立即重置
        evaluator.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 2, 0), "gps"), settings)
        val (majorLat, majorLng) = pointNorthMeters(240.0)
        val majorOut = evaluator.evaluate(LocationSample(majorLat, majorLng, 10f, ts(8, 2, 30), "gps"), settings)
        assertEquals(GeofenceState.OUTSIDE, majorOut.state)
        assertEquals(0, majorOut.elapsedDwellSeconds)
    }

    @Test
    fun dwellReached_triggersInArriveAndLeaveWindows_andRespectsWindowAndToggles() {
        // 1. 上学时段触发
        val arriveEval = GeofenceEvaluator(shanghai)
        val settings = defaultSettings(dwellSeconds = 120)
        arriveEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 0, 0), "gps"), settings)
        val arriveSnap = arriveEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 2, 0), "gps"), settings)
        assertEquals(GeofenceState.TRIGGERED, arriveSnap.state)
        assertEquals(CheckinEntity.KIND_ARRIVE, arriveSnap.triggeredKind)

        // 2. 放学时段触发
        val leaveEval = GeofenceEvaluator(shanghai)
        leaveEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(16, 30, 0), "gps"), settings)
        val leaveSnap = leaveEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(16, 32, 0), "gps"), settings)
        assertEquals(GeofenceState.TRIGGERED, leaveSnap.state)
        assertEquals(CheckinEntity.KIND_LEAVE, leaveSnap.triggeredKind)

        // 3. 窗口外（12:30）不触发
        val noonEval = GeofenceEvaluator(shanghai)
        noonEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(12, 30, 0), "gps"), settings)
        val noonSnap = noonEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(12, 32, 0), "gps"), settings)
        assertEquals(GeofenceState.IN_FENCE_OUTSIDE_WINDOW, noonSnap.state)
        assertNull(noonSnap.triggeredKind)

        // 4. 开关关闭时不触发
        val disabledEval = GeofenceEvaluator(shanghai)
        val disabledSettings = defaultSettings(dwellSeconds = 120, autoArriveEnabled = false)
        disabledEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 0, 0), "gps"), disabledSettings)
        val disabledSnap = disabledEval.evaluate(LocationSample(schoolLat, schoolLng, 10f, ts(8, 2, 0), "gps"), disabledSettings)
        assertEquals(GeofenceState.IN_FENCE_OUTSIDE_WINDOW, disabledSnap.state)
        assertNull(disabledSnap.triggeredKind)
    }

    @Test
    fun minorOvershootWhenNotPreviouslyInFence_remainsOutside() {
        val evaluator = GeofenceEvaluator(shanghai)
        val settings = defaultSettings(fenceRadiusM = 200)
        val (minorLat, minorLng) = pointNorthMeters(210.0)
        val snap = evaluator.evaluate(LocationSample(minorLat, minorLng, 10f, ts(8, 0, 0), "gps"), settings)
        assertEquals(GeofenceState.OUTSIDE, snap.state)
        assertEquals(0, snap.elapsedDwellSeconds)
        assertTrue(snap.distanceM!! > 200.0)
    }
}
