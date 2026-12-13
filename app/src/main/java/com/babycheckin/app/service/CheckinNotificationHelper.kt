package com.babycheckin.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.babycheckin.app.MainActivity
import com.babycheckin.app.data.db.CheckinEntity

object CheckinNotificationHelper {
    const val CHANNEL_MONITOR_ONGOING = "monitor_ongoing"
    const val CHANNEL_CHECKIN_RESULT = "checkin_result"
    const val ONGOING_NOTIFICATION_ID = 1001
    private const val RESULT_NOTIFICATION_BASE_ID = 2000

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val ongoingChannel = NotificationChannel(
            CHANNEL_MONITOR_ONGOING,
            "围栏监测进行中",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "上学/放学时段后台监测围栏状态的低打扰通知"
            setShowBadge(false)
        }

        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        val resultChannel = NotificationChannel(
            CHANNEL_CHECKIN_RESULT,
            "自动打卡结果通知",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "自动打卡成功时的结果提醒"
            enableVibration(true)
            setSound(soundUri, audioAttrs)
        }

        manager.createNotificationChannel(ongoingChannel)
        manager.createNotificationChannel(resultChannel)
    }

    fun buildOngoingNotification(
        context: Context,
        kindLabel: String,
        distanceM: Double?,
        elapsedSeconds: Int,
        targetSeconds: Int,
        detailText: String? = null,
    ): Notification {
        ensureChannels(context)
        val distText = distanceM?.let { "${it.toInt()}m" } ?: "--"
        val contentText = detailText
            ?: "正在监测${kindLabel}围栏 · 距学校 $distText · 停留 ${elapsedSeconds}/${targetSeconds}s"

        val stopIntent = Intent(context, CheckinMonitorService::class.java).apply {
            action = CheckinMonitorService.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            101,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            102,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(context, CHANNEL_MONITOR_ONGOING)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("宝宝上学打卡 · 围栏监测中")
            .setContentText(contentText)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(
                android.R.drawable.ic_media_pause,
                "停止本次监测",
                stopPendingIntent,
            )
            .build()
    }

    fun notifyOngoingUpdate(
        context: Context,
        notification: Notification,
    ) {
        if (!hasNotificationPermission(context)) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(ONGOING_NOTIFICATION_ID, notification)
    }

    fun showCheckinSuccessNotification(
        context: Context,
        checkin: CheckinEntity,
        isLate: Boolean,
        distanceM: Double?,
    ) {
        ensureChannels(context)
        if (!hasNotificationPermission(context)) return

        val kindLabel = if (checkin.kind == CheckinEntity.KIND_ARRIVE) "上学" else "放学"
        val statusLabel = if (checkin.kind == CheckinEntity.KIND_ARRIVE) {
            if (isLate) "迟到" else "准时"
        } else {
            "已离校"
        }
        val distText = distanceM?.let { "${it.toInt()}m" } ?: "--"
        val body = "${kindLabel}打卡成功 ${checkin.localTime} · $statusLabel · 距学校 $distText"

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            201,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_CHECKIN_RESULT)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("自动打卡成功")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openPendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifyId = RESULT_NOTIFICATION_BASE_ID + if (checkin.kind == CheckinEntity.KIND_ARRIVE) 1 else 2
        manager.notify(notifyId, notification)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
