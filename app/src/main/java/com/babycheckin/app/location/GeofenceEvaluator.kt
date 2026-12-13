package com.babycheckin.app.location

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.domain.TimeUtil
import java.time.ZoneId

data class LocationSample(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float,
    val timestampMillis: Long,
    val provider: String,
)

enum class GeofenceState(val label: String) {
    IDLE("待定位"),
    UNCONFIGURED("未设学校坐标"),
    LOW_ACCURACY("精度不足"),
    OUTSIDE("围栏外"),
    IN_FENCE_DWELLING("围栏内停留中"),
    IN_FENCE_OUTSIDE_WINDOW("围栏内(非打卡时段)"),
    TRIGGERED("已触发打卡条件"),
}

data class GeofenceSnapshot(
    val state: GeofenceState,
    val distanceM: Double?,
    val accuracyM: Float?,
    val elapsedDwellSeconds: Int,
    val targetDwellSeconds: Int,
    val matchedWindowKind: String?,
    val triggeredKind: String?,
    val reason: String,
    val sample: LocationSample?,
)

class GeofenceEvaluator(
    private val zoneId: ZoneId = TimeUtil.DEFAULT_ZONE,
) {
    private var dwellStartMillis: Long? = null
    private var lastValidSampleMillis: Long? = null
    private var consecutiveOutsideCount: Int = 0

    fun reset() {
        dwellStartMillis = null
        lastValidSampleMillis = null
        consecutiveOutsideCount = 0
    }

    fun evaluate(
        sample: LocationSample,
        settings: AppSettingsEntity,
    ): GeofenceSnapshot {
        val schoolLat = settings.schoolLat
        val schoolLng = settings.schoolLng
        if (schoolLat == null || schoolLng == null) {
            reset()
            return GeofenceSnapshot(
                state = GeofenceState.UNCONFIGURED,
                distanceM = null,
                accuracyM = sample.accuracyM,
                elapsedDwellSeconds = 0,
                targetDwellSeconds = settings.dwellSeconds,
                matchedWindowKind = null,
                triggeredKind = null,
                reason = "未设置学校坐标",
                sample = sample,
            )
        }

        val distanceM = CoordTransform.haversineDistanceMeters(
            sample.lat,
            sample.lng,
            schoolLat,
            schoolLng,
        )

        if (sample.accuracyM > settings.minAccuracyM) {
            var resetByTimeout = false
            val lastValid = lastValidSampleMillis
            if (dwellStartMillis != null &&
                lastValid != null &&
                (sample.timestampMillis - lastValid) > LOW_ACCURACY_TIMEOUT_MS
            ) {
                dwellStartMillis = null
                consecutiveOutsideCount = 0
                resetByTimeout = true
            }
            val elapsed = currentElapsedSeconds(sample.timestampMillis)
            val reason = if (resetByTimeout) {
                "精度(${sample.accuracyM}m)超阈值(${settings.minAccuracyM}m)，且距上次有效点已超过60秒，重置停留"
            } else {
                "忽略低精度噪点(${sample.accuracyM}m > ${settings.minAccuracyM}m)，保留原停留(${elapsed}s)"
            }
            return GeofenceSnapshot(
                state = GeofenceState.LOW_ACCURACY,
                distanceM = distanceM,
                accuracyM = sample.accuracyM,
                elapsedDwellSeconds = elapsed,
                targetDwellSeconds = settings.dwellSeconds,
                matchedWindowKind = null,
                triggeredKind = null,
                reason = reason,
                sample = sample,
            )
        }

        lastValidSampleMillis = sample.timestampMillis

        if (distanceM <= settings.fenceRadiusM) {
            consecutiveOutsideCount = 0
            if (dwellStartMillis == null) {
                dwellStartMillis = sample.timestampMillis
            }
            val elapsed = currentElapsedSeconds(sample.timestampMillis)
            if (elapsed >= settings.dwellSeconds) {
                val localTime = TimeUtil.localTimeOf(sample.timestampMillis, zoneId)
                val resolution = resolveWindow(localTime, settings)
                return if (resolution.triggeredKind != null) {
                    GeofenceSnapshot(
                        state = GeofenceState.TRIGGERED,
                        distanceM = distanceM,
                        accuracyM = sample.accuracyM,
                        elapsedDwellSeconds = elapsed,
                        targetDwellSeconds = settings.dwellSeconds,
                        matchedWindowKind = resolution.triggeredKind,
                        triggeredKind = resolution.triggeredKind,
                        reason = "停留 ${elapsed}s >= ${settings.dwellSeconds}s，命中 ${resolution.triggeredKind} 时段($localTime)",
                        sample = sample,
                    )
                } else {
                    GeofenceSnapshot(
                        state = GeofenceState.IN_FENCE_OUTSIDE_WINDOW,
                        distanceM = distanceM,
                        accuracyM = sample.accuracyM,
                        elapsedDwellSeconds = elapsed,
                        targetDwellSeconds = settings.dwellSeconds,
                        matchedWindowKind = resolution.matchedDisabledKind,
                        triggeredKind = null,
                        reason = resolution.reason,
                        sample = sample,
                    )
                }
            }

            return GeofenceSnapshot(
                state = GeofenceState.IN_FENCE_DWELLING,
                distanceM = distanceM,
                accuracyM = sample.accuracyM,
                elapsedDwellSeconds = elapsed,
                targetDwellSeconds = settings.dwellSeconds,
                matchedWindowKind = null,
                triggeredKind = null,
                reason = "围栏内(${distanceM.toInt()}m <= ${settings.fenceRadiusM}m)，停留累计 ${elapsed}s / ${settings.dwellSeconds}s",
                sample = sample,
            )
        }

        // 在围栏外 (distanceM > fenceRadiusM)
        consecutiveOutsideCount += 1
        val isMajorOvershoot = distanceM > settings.fenceRadiusM + MAJOR_OVERSHOOT_M
        val shouldReset = isMajorOvershoot || consecutiveOutsideCount >= CONSECUTIVE_OUTSIDE_RESET

        if (shouldReset || dwellStartMillis == null) {
            dwellStartMillis = null
            val reason = when {
                isMajorOvershoot ->
                    "大幅越界(${distanceM.toInt()}m > ${settings.fenceRadiusM + MAJOR_OVERSHOOT_M.toInt()}m)，重置停留"
                consecutiveOutsideCount >= CONSECUTIVE_OUTSIDE_RESET ->
                    "连续 $consecutiveOutsideCount 次有效采样在围栏外，重置停留"
                else ->
                    "处于围栏外(${distanceM.toInt()}m > ${settings.fenceRadiusM}m)"
            }
            return GeofenceSnapshot(
                state = GeofenceState.OUTSIDE,
                distanceM = distanceM,
                accuracyM = sample.accuracyM,
                elapsedDwellSeconds = 0,
                targetDwellSeconds = settings.dwellSeconds,
                matchedWindowKind = null,
                triggeredKind = null,
                reason = reason,
                sample = sample,
            )
        }

        // 仅单次轻微越界，保留原 dwellStartMillis 防瞬时漂移误重置
        val preservedElapsed = currentElapsedSeconds(sample.timestampMillis)
        return GeofenceSnapshot(
            state = GeofenceState.IN_FENCE_DWELLING,
            distanceM = distanceM,
            accuracyM = sample.accuracyM,
            elapsedDwellSeconds = preservedElapsed,
            targetDwellSeconds = settings.dwellSeconds,
            matchedWindowKind = null,
            triggeredKind = null,
            reason = "单次轻微越界(${distanceM.toInt()}m)，保留停留(${preservedElapsed}s)防瞬时漂移",
            sample = sample,
        )
    }

    private fun currentElapsedSeconds(timestampMillis: Long): Int {
        val start = dwellStartMillis ?: return 0
        return ((timestampMillis - start) / 1000L).toInt().coerceAtLeast(0)
    }

    private data class WindowResolution(
        val triggeredKind: String?,
        val matchedDisabledKind: String?,
        val reason: String,
    )

    private fun resolveWindow(localTime: String, settings: AppSettingsEntity): WindowResolution {
        val inArrive = isWithinRange(localTime, settings.arriveStart, settings.arriveEnd)
        val inLeave = isWithinRange(localTime, settings.leaveStart, settings.leaveEnd)

        if (inArrive && settings.autoArriveEnabled) {
            return WindowResolution(
                triggeredKind = CheckinEntity.KIND_ARRIVE,
                matchedDisabledKind = null,
                reason = "命中上学时段",
            )
        }
        if (inLeave && settings.autoLeaveEnabled) {
            return WindowResolution(
                triggeredKind = CheckinEntity.KIND_LEAVE,
                matchedDisabledKind = null,
                reason = "命中放学时段",
            )
        }

        return when {
            inArrive && !settings.autoArriveEnabled -> WindowResolution(
                triggeredKind = null,
                matchedDisabledKind = CheckinEntity.KIND_ARRIVE,
                reason = "停留已达标，上学自动打卡开关已关闭($localTime)",
            )
            inLeave && !settings.autoLeaveEnabled -> WindowResolution(
                triggeredKind = null,
                matchedDisabledKind = CheckinEntity.KIND_LEAVE,
                reason = "停留已达标，放学自动打卡开关已关闭($localTime)",
            )
            else -> WindowResolution(
                triggeredKind = null,
                matchedDisabledKind = null,
                reason = "停留已达标，但当前时间 $localTime 不在上下学打卡时段内",
            )
        }
    }

    private fun isWithinRange(localTime: String, start: String, end: String): Boolean {
        val nowMin = TimeUtil.hmToMinutes(localTime)
        val startMin = TimeUtil.hmToMinutes(start)
        val endMin = TimeUtil.hmToMinutes(end)
        return if (startMin <= endMin) {
            nowMin in startMin..endMin
        } else {
            nowMin >= startMin || nowMin <= endMin
        }
    }

    companion object {
        const val LOW_ACCURACY_TIMEOUT_MS = 60_000L
        const val MAJOR_OVERSHOOT_M = 30.0
        const val CONSECUTIVE_OUTSIDE_RESET = 2
    }
}
