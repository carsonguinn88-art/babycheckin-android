package com.babycheckin.app.domain

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import java.time.ZoneId

class CheckinEngine(
    private val store: CheckinStore,
    private val zoneId: ZoneId = TimeUtil.DEFAULT_ZONE,
) {
    fun windowFor(kind: String, settings: AppSettingsEntity): Pair<String, String> {
        return when (kind) {
            CheckinEntity.KIND_ARRIVE -> settings.arriveStart to settings.arriveEnd
            CheckinEntity.KIND_LEAVE -> settings.leaveStart to settings.leaveEnd
            else -> throw IllegalArgumentException("不支持的打卡类型：$kind")
        }
    }

    fun isWithinWindow(
        kind: String,
        localTime: String,
        settings: AppSettingsEntity,
    ): Boolean {
        val (start, end) = windowFor(kind, settings)
        val nowMin = TimeUtil.hmToMinutes(localTime)
        val startMin = TimeUtil.hmToMinutes(start)
        val endMin = TimeUtil.hmToMinutes(end)
        return if (startMin <= endMin) {
            nowMin in startMin..endMin
        } else {
            // 跨午夜时段支持
            nowMin >= startMin || nowMin <= endMin
        }
    }

    suspend fun recordCheckin(
        request: CheckinRequest,
        settings: AppSettingsEntity,
    ): CheckinResult {
        if (request.kind != CheckinEntity.KIND_ARRIVE && request.kind != CheckinEntity.KIND_LEAVE) {
            return CheckinResult.InvalidInput("不支持的打卡类型：${request.kind}")
        }
        if (request.source != CheckinEntity.SOURCE_AUTO && request.source != CheckinEntity.SOURCE_MANUAL) {
            return CheckinResult.InvalidInput("不支持的打卡来源：${request.source}")
        }

        val localDate = TimeUtil.localDateOf(request.occurredAtMillis, zoneId)
        val localTime = TimeUtil.localTimeOf(request.occurredAtMillis, zoneId)

        if (!request.bypassWindow && !isWithinWindow(request.kind, localTime, settings)) {
            val (start, end) = windowFor(request.kind, settings)
            return CheckinResult.OutsideWindow(
                kind = request.kind,
                localTime = localTime,
                windowStart = start,
                windowEnd = end,
            )
        }

        val entity = CheckinEntity(
            kind = request.kind,
            localDate = localDate,
            occurredAtMillis = request.occurredAtMillis,
            localTime = localTime,
            lat = request.lat,
            lng = request.lng,
            accuracy = request.accuracy,
            source = request.source,
            note = request.note,
            createdAtMillis = request.createdAtMillis,
        )

        val (saved, created) = store.insertIdempotent(entity)
        return CheckinResult.Success(checkin = saved, created = created)
    }

    fun evaluateTodayStatus(
        localDate: String,
        records: List<CheckinEntity>,
        settings: AppSettingsEntity,
    ): TodayStatus {
        val sameDay = records.filter { it.localDate == localDate }
        val arrive = sameDay.firstOrNull { it.kind == CheckinEntity.KIND_ARRIVE }
        val leave = sameDay.firstOrNull { it.kind == CheckinEntity.KIND_LEAVE }

        val nextAction = when {
            arrive == null -> CheckinEntity.KIND_ARRIVE
            leave == null -> CheckinEntity.KIND_LEAVE
            else -> null
        }

        val isLate = arrive != null &&
            TimeUtil.hmToMinutes(arrive.localTime) > TimeUtil.hmToMinutes(settings.lateThreshold)

        return TodayStatus(
            localDate = localDate,
            arrive = arrive,
            leave = leave,
            nextAction = nextAction,
            isLate = isLate,
            lateThreshold = settings.lateThreshold,
        )
    }

    suspend fun getTodayStatus(
        localDate: String,
        settings: AppSettingsEntity,
    ): TodayStatus {
        val records = store.getByDate(localDate)
        return evaluateTodayStatus(localDate, records, settings)
    }
}
