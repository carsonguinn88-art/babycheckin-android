package com.babycheckin.app.domain

import com.babycheckin.app.data.db.CheckinEntity
import kotlin.math.roundToInt

object StatsEngine {
    fun computeMonthlyStats(
        records: List<CheckinEntity>,
        lateThreshold: String,
    ): MonthlyStats {
        val thresholdMinutes = TimeUtil.hmToMinutes(lateThreshold)
        val byDate = records
            .sortedWith(compareBy<CheckinEntity> { it.localDate }.thenBy { it.occurredAtMillis })
            .groupBy { it.localDate }

        val arriveMinutes = mutableListOf<Int>()
        val leaveMinutes = mutableListOf<Int>()
        var lateCount = 0
        val durations = mutableListOf<Int>()
        var completeDays = 0
        val missingDates = mutableListOf<String>()

        for (dateStr in byDate.keys.sorted()) {
            val dayRecords = byDate[dateStr].orEmpty()
            val arrive = dayRecords.firstOrNull { it.kind == CheckinEntity.KIND_ARRIVE }
            val leave = dayRecords.firstOrNull { it.kind == CheckinEntity.KIND_LEAVE }

            if (arrive != null) {
                val mins = TimeUtil.hmToMinutes(arrive.localTime)
                arriveMinutes.add(mins)
                if (mins > thresholdMinutes) {
                    lateCount++
                }
            }
            if (leave != null) {
                leaveMinutes.add(TimeUtil.hmToMinutes(leave.localTime))
            }

            if (arrive != null && leave != null) {
                completeDays++
                val gap = TimeUtil.hmToMinutes(leave.localTime) - TimeUtil.hmToMinutes(arrive.localTime)
                if (gap > 0) {
                    durations.add(gap)
                }
            } else if (arrive != null || leave != null) {
                missingDates.add(dateStr)
            }
        }

        val avgArrive = arriveMinutes.takeIf { it.isNotEmpty() }?.average()
        val avgLeave = leaveMinutes.takeIf { it.isNotEmpty() }?.average()
        val avgSchoolMinutes = if (durations.isNotEmpty()) {
            durations.average().roundToInt()
        } else {
            0
        }

        return MonthlyStats(
            schoolDays = arriveMinutes.size,
            completeDays = completeDays,
            missingDates = missingDates,
            lateCount = lateCount,
            avgArriveMinutes = avgArrive,
            avgArriveHm = avgArrive?.let { TimeUtil.minutesToHm(it) },
            earliestArriveHm = arriveMinutes.minOrNull()?.let { TimeUtil.minutesToHm(it) },
            latestArriveHm = arriveMinutes.maxOrNull()?.let { TimeUtil.minutesToHm(it) },
            avgLeaveMinutes = avgLeave,
            avgLeaveHm = avgLeave?.let { TimeUtil.minutesToHm(it) },
            durationMinutesList = durations,
            avgSchoolMinutes = avgSchoolMinutes,
        )
    }
}
