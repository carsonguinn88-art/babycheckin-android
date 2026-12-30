package com.babycheckin.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.receiver.ScheduleAlarmReceiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScheduledWakeInfo(
    val action: String? = null,
    val kind: String? = null,
    val triggerAtMillis: Long? = null,
    val note: String = "尚未同步调度",
)

object MonitorScheduler {
    const val ACTION_START_MONITOR = "com.babycheckin.app.action.START_MONITOR"
    const val ACTION_STOP_MONITOR = "com.babycheckin.app.action.STOP_MONITOR"
    const val EXTRA_WINDOW_KIND = "extra_window_kind"
    const val EXTRA_WINDOW_END_MILLIS = "extra_window_end_millis"

    private const val PREF_NAME = "monitor_schedule_prefs"
    private const val KEY_ACTION = "wake_action"
    private const val KEY_KIND = "wake_kind"
    private const val KEY_TRIGGER_AT = "wake_trigger_at"
    private const val KEY_NOTE = "wake_note"
    private const val ALARM_REQUEST_CODE = 3001

    private val _wakeInfo = MutableStateFlow(ScheduledWakeInfo())
    val wakeInfo: StateFlow<ScheduledWakeInfo> = _wakeInfo.asStateFlow()

    fun loadPersistedWakeInfo(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val triggerAt = prefs.getLong(KEY_TRIGGER_AT, -1L).takeIf { it > 0L }
        _wakeInfo.value = ScheduledWakeInfo(
            action = prefs.getString(KEY_ACTION, null),
            kind = prefs.getString(KEY_KIND, null),
            triggerAtMillis = triggerAt,
            note = prefs.getString(KEY_NOTE, "尚未同步调度") ?: "尚未同步调度",
        )
    }

    suspend fun syncSchedule(
        context: Context,
        settings: AppSettingsEntity,
        repository: CheckinRepository,
        nowMillis: Long = System.currentTimeMillis(),
    ): SchedulePlan {
        val appContext = context.applicationContext
        val plan = MonitorScheduleCalculator.calculate(nowMillis, settings)
        val active = plan.activeWindow

        if (active != null) {
            val todayDate = TimeUtil.localDateOf(nowMillis)
            val alreadyChecked = repository.getByDate(todayDate).any { it.kind == active.kind }
            val schoolConfigured = settings.schoolLat != null && settings.schoolLng != null

            if (!alreadyChecked && schoolConfigured) {
                startMonitorService(
                    context = appContext,
                    kind = active.kind,
                    windowEndMillis = active.endAtMillis,
                    isManualTest = false,
                )
                scheduleAlarm(
                    context = appContext,
                    action = ACTION_STOP_MONITOR,
                    kind = active.kind,
                    triggerAtMillis = active.endAtMillis,
                    note = "本轮 ${kindDisplay(active.kind)} 监测将在窗口结束时自动停止",
                )
                return plan
            }
        }

        // 不在有效窗口、今日已打卡或未配置学校 -> 预约下一次开启闹钟
        val next = plan.nextStart
        if (next != null) {
            scheduleAlarm(
                context = appContext,
                action = ACTION_START_MONITOR,
                kind = next.kind,
                triggerAtMillis = next.startAtMillis,
                note = "已预约下次 ${kindDisplay(next.kind)} 监测开启",
            )
        } else {
            cancelAlarm(appContext, "自动上学与放学开关均已关闭，未预约闹钟")
        }
        return plan
    }

    fun startMonitorService(
        context: Context,
        kind: String?,
        windowEndMillis: Long?,
        isManualTest: Boolean,
    ): Boolean {
        val appContext = context.applicationContext
        if (!CheckinMonitorService.hasLocationPermission(appContext)) {
            CheckinMonitorService.updateIdleStatus("缺少定位权限，未拉起前台监测服务")
            return false
        }

        val intent = Intent(appContext, CheckinMonitorService::class.java).apply {
            action = CheckinMonitorService.ACTION_START
            if (kind != null) putExtra(EXTRA_WINDOW_KIND, kind)
            if (windowEndMillis != null) putExtra(EXTRA_WINDOW_END_MILLIS, windowEndMillis)
            putExtra(CheckinMonitorService.EXTRA_MANUAL_TEST, isManualTest)
        }
        return try {
            ContextCompat.startForegroundService(appContext, intent)
            true
        } catch (e: Exception) {
            CheckinMonitorService.updateIdleStatus("启动前台服务受限：${e.message ?: e.javaClass.simpleName}")
            false
        }
    }

    fun stopMonitorService(context: Context) {
        val appContext = context.applicationContext
        appContext.stopService(Intent(appContext, CheckinMonitorService::class.java))
        CheckinMonitorService.updateIdleStatus("已手动停止监测")
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun scheduleAlarm(
        context: Context,
        action: String,
        kind: String,
        triggerAtMillis: Long,
        note: String,
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val oppositeAction = if (action == ACTION_START_MONITOR) ACTION_STOP_MONITOR else ACTION_START_MONITOR
        alarmManager.cancel(buildAlarmPendingIntent(context, oppositeAction, null))
        val pendingIntent = buildAlarmPendingIntent(context, action, kind)
        alarmManager.cancel(pendingIntent)

        val exactAllowed = canScheduleExactAlarms(context)
        try {
            if (exactAllowed) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent,
                )
            }
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                triggerAtMillis,
                pendingIntent,
            )
        }

        val info = ScheduledWakeInfo(
            action = action,
            kind = kind,
            triggerAtMillis = triggerAtMillis,
            note = if (exactAllowed) note else "$note（未授精确闹钟，已降级普通唤醒）",
        )
        persistWakeInfo(context, info)
    }

    private fun cancelAlarm(context: Context, reason: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(buildAlarmPendingIntent(context, ACTION_START_MONITOR, null))
        alarmManager.cancel(buildAlarmPendingIntent(context, ACTION_STOP_MONITOR, null))
        persistWakeInfo(
            context,
            ScheduledWakeInfo(
                action = null,
                kind = null,
                triggerAtMillis = null,
                note = reason,
            ),
        )
    }

    private fun buildAlarmPendingIntent(
        context: Context,
        action: String,
        kind: String?,
    ): PendingIntent {
        val intent = Intent(context, ScheduleAlarmReceiver::class.java).apply {
            this.action = action
            if (kind != null) putExtra(EXTRA_WINDOW_KIND, kind)
        }
        return PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun persistWakeInfo(context: Context, info: ScheduledWakeInfo) {
        _wakeInfo.value = info
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ACTION, info.action)
            .putString(KEY_KIND, info.kind)
            .putLong(KEY_TRIGGER_AT, info.triggerAtMillis ?: -1L)
            .putString(KEY_NOTE, info.note)
            .apply()
    }

    private fun kindDisplay(kind: String): String {
        return when (kind) {
            "arrive" -> "上学"
            "leave" -> "放学"
            else -> kind
        }
    }
}
