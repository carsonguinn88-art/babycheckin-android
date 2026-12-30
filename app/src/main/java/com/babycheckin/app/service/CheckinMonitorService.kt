package com.babycheckin.app.service

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.CheckinEngine
import com.babycheckin.app.domain.CheckinRequest
import com.babycheckin.app.domain.CheckinResult
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.location.GeofenceEvaluator
import com.babycheckin.app.location.GeofenceSnapshot
import com.babycheckin.app.location.GeofenceState
import com.babycheckin.app.location.NativeLocationTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class MonitorServiceStatus(
    val isRunning: Boolean = false,
    val activeKind: String? = null,
    val isManualTest: Boolean = false,
    val latestSnapshot: GeofenceSnapshot? = null,
    val lastMessage: String = "服务空闲",
)

class CheckinMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitorJob: Job? = null
    private lateinit var tracker: NativeLocationTracker
    private val evaluator = GeofenceEvaluator()

    override fun onCreate() {
        super.onCreate()
        tracker = NativeLocationTracker(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            tracker.stop()
            _status.value = _status.value.copy(
                isRunning = false,
                lastMessage = "用户已停止本次监测",
            )
            stopSelf()
            return START_NOT_STICKY
        }

        // Android 14 启动前安全校验：未授予任何位置权限则直接退出，严禁启动 location 前台服务崩溃
        if (!hasLocationPermission(applicationContext)) {
            _status.value = MonitorServiceStatus(
                isRunning = false,
                lastMessage = "未授予位置权限，前台监测服务已安全退出",
            )
            stopSelf()
            return START_NOT_STICKY
        }

        val targetKind = intent?.getStringExtra(MonitorScheduler.EXTRA_WINDOW_KIND)
        val isManualTest = intent?.getBooleanExtra(EXTRA_MANUAL_TEST, false) ?: false
        val targetSeconds = intent?.getIntExtra(EXTRA_TARGET_SECONDS, 120)?.takeIf { it > 0 } ?: 120
        val kindLabel = kindDisplay(targetKind)

        val initialNotification = CheckinNotificationHelper.buildOngoingNotification(
            context = this,
            kindLabel = kindLabel,
            distanceM = null,
            elapsedSeconds = 0,
            targetSeconds = targetSeconds,
            detailText = "正在初始化${kindLabel}围栏监测...",
        )

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            CheckinNotificationHelper.ONGOING_NOTIFICATION_ID,
            initialNotification,
            serviceType,
        )

        startMonitoringLoop(targetKind = targetKind, isManualTest = isManualTest)
        return START_NOT_STICKY
    }

    private fun startMonitoringLoop(
        targetKind: String?,
        isManualTest: Boolean,
    ) {
        monitorJob?.cancel()
        evaluator.reset()

        val db = AppDatabase.getInstance(applicationContext)
        val repository = CheckinRepository(db.appSettingsDao(), db.checkinDao())
        val checkinEngine = CheckinEngine(repository)

        monitorJob = serviceScope.launch {
            val settings = repository.getOrCreateSettings()
            if (settings.schoolLat == null || settings.schoolLng == null) {
                _status.value = MonitorServiceStatus(
                    isRunning = false,
                    activeKind = targetKind,
                    isManualTest = isManualTest,
                    lastMessage = "未设置学校坐标，监测服务自动停止",
                )
                stopSelf()
                return@launch
            }

            val nowMillis = System.currentTimeMillis()
            val todayDate = TimeUtil.localDateOf(nowMillis)
            val todayRecords = repository.getByDate(todayDate)

            // 自动唤醒场景：若对应类型今日已打卡，直接休眠并预约下一窗口
            if (!isManualTest && targetKind != null && todayRecords.any { it.kind == targetKind }) {
                _status.value = MonitorServiceStatus(
                    isRunning = false,
                    activeKind = targetKind,
                    isManualTest = false,
                    lastMessage = "今日${kindDisplay(targetKind)}已打卡，服务自动休眠",
                )
                MonitorScheduler.syncSchedule(applicationContext, settings, repository, nowMillis)
                stopSelf()
                return@launch
            }

            val kindLabel = kindDisplay(targetKind)
            _status.value = MonitorServiceStatus(
                isRunning = true,
                activeKind = targetKind,
                isManualTest = isManualTest,
                lastMessage = "正在监测${kindLabel}围栏",
            )

            val started = tracker.start()
            if (!started) {
                _status.value = MonitorServiceStatus(
                    isRunning = false,
                    activeKind = targetKind,
                    isManualTest = isManualTest,
                    lastMessage = "无法启动任何定位 Provider，监测停止",
                )
                stopSelf()
                return@launch
            }

            tracker.rawSamples.collect { sample ->
                val latestSettings = repository.getOrCreateSettings()
                val snapshot = evaluator.evaluate(sample, latestSettings)

                val effectiveKindLabel = kindDisplay(snapshot.triggeredKind ?: targetKind)
                val ongoing = CheckinNotificationHelper.buildOngoingNotification(
                    context = applicationContext,
                    kindLabel = effectiveKindLabel,
                    distanceM = snapshot.distanceM,
                    elapsedSeconds = snapshot.elapsedDwellSeconds,
                    targetSeconds = snapshot.targetDwellSeconds,
                )
                CheckinNotificationHelper.notifyOngoingUpdate(applicationContext, ongoing)

                _status.value = MonitorServiceStatus(
                    isRunning = true,
                    activeKind = snapshot.triggeredKind ?: targetKind,
                    isManualTest = isManualTest,
                    latestSnapshot = snapshot,
                    lastMessage = snapshot.reason,
                )

                if (snapshot.state == GeofenceState.TRIGGERED && snapshot.triggeredKind != null) {
                    val result = checkinEngine.recordCheckin(
                        CheckinRequest(
                            kind = snapshot.triggeredKind,
                            occurredAtMillis = sample.timestampMillis,
                            lat = sample.lat,
                            lng = sample.lng,
                            accuracy = sample.accuracyM,
                            source = CheckinEntity.SOURCE_AUTO,
                            note = if (isManualTest) "手动测试围栏自动打卡" else "后台时段自动打卡",
                        ),
                        latestSettings,
                    )
                    when (result) {
                        is CheckinResult.Success -> {
                            val isLate = result.checkin.kind == CheckinEntity.KIND_ARRIVE &&
                                TimeUtil.hmToMinutes(result.checkin.localTime) >
                                TimeUtil.hmToMinutes(latestSettings.lateThreshold)

                            if (result.created) {
                                CheckinNotificationHelper.showCheckinSuccessNotification(
                                    context = applicationContext,
                                    checkin = result.checkin,
                                    isLate = isLate,
                                    distanceM = snapshot.distanceM,
                                )
                            }

                            val statusText = if (result.created) {
                                "${kindDisplay(result.checkin.kind)}打卡成功 ${result.checkin.localTime}"
                            } else {
                                "今日${kindDisplay(result.checkin.kind)}已有记录(${result.checkin.localTime})，幂等结束"
                            }
                            _status.value = MonitorServiceStatus(
                                isRunning = false,
                                activeKind = result.checkin.kind,
                                isManualTest = isManualTest,
                                latestSnapshot = snapshot,
                                lastMessage = "$statusText，服务自动休眠",
                            )

                            tracker.stop()
                            MonitorScheduler.syncSchedule(
                                applicationContext,
                                latestSettings,
                                repository,
                                sample.timestampMillis,
                            )
                            stopSelf()
                        }

                        is CheckinResult.OutsideWindow -> {
                            _status.value = _status.value.copy(
                                lastMessage = "未落入 ${result.windowStart}-${result.windowEnd} 时段",
                            )
                        }

                        is CheckinResult.InvalidInput -> {
                            _status.value = _status.value.copy(
                                lastMessage = "输入无效：${result.reason}",
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        monitorJob?.cancel()
        serviceScope.cancel()
        if (::tracker.isInitialized) {
            tracker.stop()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        _status.value = _status.value.copy(isRunning = false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.babycheckin.app.service.START"
        const val ACTION_STOP = "com.babycheckin.app.service.STOP"
        const val EXTRA_MANUAL_TEST = "extra_manual_test"
        const val EXTRA_TARGET_SECONDS = "extra_target_seconds"

        private val _status = MutableStateFlow(MonitorServiceStatus())
        val status: StateFlow<MonitorServiceStatus> = _status.asStateFlow()

        fun updateIdleStatus(message: String) {
            _status.value = _status.value.copy(
                isRunning = false,
                lastMessage = message,
            )
        }

        fun hasLocationPermission(context: Context): Boolean {
            val fine = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
            return fine || coarse
        }

        private fun kindDisplay(kind: String?): String {
            return when (kind) {
                CheckinEntity.KIND_ARRIVE -> "上学"
                CheckinEntity.KIND_LEAVE -> "放学"
                else -> "上下学"
            }
        }
    }
}
