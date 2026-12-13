package com.babycheckin.app.domain

import com.babycheckin.app.data.db.CheckinEntity

data class CheckinRequest(
    val kind: String,
    val occurredAtMillis: Long,
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracy: Float? = null,
    val source: String = CheckinEntity.SOURCE_AUTO,
    val note: String? = null,
    val bypassWindow: Boolean = false,
    val createdAtMillis: Long = occurredAtMillis,
)

sealed class CheckinResult {
    data class Success(
        val checkin: CheckinEntity,
        val created: Boolean,
    ) : CheckinResult()

    data class OutsideWindow(
        val kind: String,
        val localTime: String,
        val windowStart: String,
        val windowEnd: String,
    ) : CheckinResult()

    data class InvalidInput(
        val reason: String,
    ) : CheckinResult()
}

data class TodayStatus(
    val localDate: String,
    val arrive: CheckinEntity?,
    val leave: CheckinEntity?,
    val nextAction: String?,
    val isLate: Boolean,
    val lateThreshold: String,
)

data class MonthlyStats(
    val schoolDays: Int,
    val completeDays: Int,
    val missingDates: List<String>,
    val lateCount: Int,
    val avgArriveMinutes: Double?,
    val avgArriveHm: String?,
    val earliestArriveHm: String?,
    val latestArriveHm: String?,
    val avgLeaveMinutes: Double?,
    val avgLeaveHm: String?,
    val durationMinutesList: List<Int>,
    val avgSchoolMinutes: Int,
)

interface CheckinStore {
    suspend fun insertIdempotent(entity: CheckinEntity): Pair<CheckinEntity, Boolean>
    suspend fun getByDate(localDate: String): List<CheckinEntity>
}
