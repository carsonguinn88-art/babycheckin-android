package com.babycheckin.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

object TimeUtil {
    val DEFAULT_ZONE: ZoneId = ZoneId.of("Asia/Shanghai")

    private val HM_REGEX = Regex("^(\\d{2}):(\\d{2})$")
    private val TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm")

    fun hmToMinutes(hm: String): Int {
        val match = HM_REGEX.matchEntire(hm.trim())
            ?: throw IllegalArgumentException("时间格式应为 HH:mm，收到：$hm")
        val hour = match.groupValues[1].toInt()
        val minute = match.groupValues[2].toInt()
        if (hour !in 0..23 || minute !in 0..59) {
            throw IllegalArgumentException("时间超出合法范围：$hm")
        }
        return hour * 60 + minute
    }

    fun minutesToHm(minutes: Int): String {
        val clamped = minutes.coerceIn(0, 23 * 60 + 59)
        return "%02d:%02d".format(clamped / 60, clamped % 60)
    }

    fun minutesToHm(minutes: Double): String {
        return minutesToHm(minutes.roundToInt())
    }

    fun localDateOf(epochMillis: Long, zoneId: ZoneId = DEFAULT_ZONE): String {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    fun localTimeOf(epochMillis: Long, zoneId: ZoneId = DEFAULT_ZONE): String {
        return Instant.ofEpochMilli(epochMillis)
            .atZone(zoneId)
            .toLocalTime()
            .format(TIME_FORMATTER)
    }

    fun validateLocalDate(dateStr: String): String {
        return LocalDate.parse(dateStr.trim(), DateTimeFormatter.ISO_LOCAL_DATE)
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    fun validateMonth(monthStr: String): String {
        return YearMonth.parse(monthStr.trim()).toString()
    }
}
