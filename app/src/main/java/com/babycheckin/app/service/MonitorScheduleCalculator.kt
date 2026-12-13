package com.babycheckin.app.service

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.domain.TimeUtil
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

data class ActiveWindow(
    val kind: String,
    val startAtMillis: Long,
    val endAtMillis: Long,
)

data class NextWindowStart(
    val kind: String,
    val startAtMillis: Long,
    val endAtMillis: Long,
)

data class SchedulePlan(
    val activeWindow: ActiveWindow?,
    val nextStart: NextWindowStart?,
)

object MonitorScheduleCalculator {

    private data class WindowSpec(
        val kind: String,
        val startHm: String,
        val endHm: String,
    )

    private data class WindowOccurrence(
        val kind: String,
        val startAtMillis: Long,
        val endAtMillis: Long,
    )

    fun calculate(
        nowMillis: Long,
        settings: AppSettingsEntity,
        zoneId: ZoneId = TimeUtil.DEFAULT_ZONE,
    ): SchedulePlan {
        val nowZdt = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        return calculate(nowZdt, settings)
    }

    fun calculate(
        now: ZonedDateTime,
        settings: AppSettingsEntity,
    ): SchedulePlan {
        val enabledSpecs = buildList {
            if (settings.autoArriveEnabled) {
                add(WindowSpec(CheckinEntity.KIND_ARRIVE, settings.arriveStart, settings.arriveEnd))
            }
            if (settings.autoLeaveEnabled) {
                add(WindowSpec(CheckinEntity.KIND_LEAVE, settings.leaveStart, settings.leaveEnd))
            }
        }

        if (enabledSpecs.isEmpty()) {
            return SchedulePlan(activeWindow = null, nextStart = null)
        }

        val nowMillis = now.toInstant().toEpochMilli()
        val zone = now.zone
        val today = now.toLocalDate()

        val occurrences = mutableListOf<WindowOccurrence>()
        for (dayOffset in -1L..1L) {
            val date = today.plusDays(dayOffset)
            for (spec in enabledSpecs) {
                occurrences.add(buildOccurrence(date, spec, zone))
            }
        }

        val sorted = occurrences.sortedBy { it.startAtMillis }

        val active = sorted.firstOrNull { occ ->
            nowMillis >= occ.startAtMillis && nowMillis < occ.endAtMillis
        }?.let { occ ->
            ActiveWindow(
                kind = occ.kind,
                startAtMillis = occ.startAtMillis,
                endAtMillis = occ.endAtMillis,
            )
        }

        val next = sorted.firstOrNull { occ ->
            occ.startAtMillis > nowMillis
        }?.let { occ ->
            NextWindowStart(
                kind = occ.kind,
                startAtMillis = occ.startAtMillis,
                endAtMillis = occ.endAtMillis,
            )
        }

        return SchedulePlan(
            activeWindow = active,
            nextStart = next,
        )
    }

    private fun buildOccurrence(
        baseDate: LocalDate,
        spec: WindowSpec,
        zone: ZoneId,
    ): WindowOccurrence {
        val startTime = parseLocalTime(spec.startHm)
        val endTime = parseLocalTime(spec.endHm)

        val startZdt = baseDate.atTime(startTime).atZone(zone)
        val endDate = if (endTime.isBefore(startTime)) baseDate.plusDays(1) else baseDate
        val endZdt = endDate.atTime(endTime).atZone(zone)

        return WindowOccurrence(
            kind = spec.kind,
            startAtMillis = startZdt.toInstant().toEpochMilli(),
            endAtMillis = endZdt.toInstant().toEpochMilli(),
        )
    }

    private fun parseLocalTime(hm: String): LocalTime {
        val totalMinutes = TimeUtil.hmToMinutes(hm)
        return LocalTime.of(totalMinutes / 60, totalMinutes % 60)
    }
}
