package com.babycheckin.app.ui.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.service.CheckinMonitorService
import com.babycheckin.app.service.CheckinNotificationHelper
import com.babycheckin.app.service.MonitorScheduler
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.format.DateTimeFormatter

private data class PermissionAuditState(
    val fineLocationGranted: Boolean,
    val backgroundLocationGranted: Boolean,
    val notificationGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val exactAlarmGranted: Boolean,
)

@Composable
fun PermissionGuideScreen(
    repository: CheckinRepository,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    val scope = rememberCoroutineScope()

    val settings by repository.observeSettings().collectAsState(initial = AppSettingsEntity())
    val serviceStatus by CheckinMonitorService.status.collectAsState()
    val wakeInfo by MonitorScheduler.wakeInfo.collectAsState()

    var audit by remember { mutableStateOf(auditPermissions(context)) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        MonitorScheduler.loadPersistedWakeInfo(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val owner = lifecycleOwner
        if (owner != null) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    audit = auditPermissions(context)
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose {
                owner.lifecycle.removeObserver(observer)
            }
        } else {
            onDispose { }
        }
    }

    val fineLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        audit = auditPermissions(context)
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        audit = auditPermissions(context)
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            actionFeedback = "若系统未弹出选项，请在应用详情 -> 权限 -> 位置信息中选择「始终允许」"
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        audit = auditPermissions(context)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "后台监测与权限自检",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // 1. 五项核心权限自检卡片
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "系统权限状态（建议全部为绿色已就绪）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                PermissionCheckRow(
                    title = "1. 精确定位权限",
                    subtitle = "用于准确判断距离学校围栏米数",
                    granted = audit.fineLocationGranted,
                    actionLabel = "去授权",
                    onAction = {
                        fineLocationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    },
                )
                HorizontalDivider()

                PermissionCheckRow(
                    title = "2. 后台定位权限",
                    subtitle = "请在系统定位权限中选择「始终允许」，否则息屏后台无法测距",
                    granted = audit.backgroundLocationGranted,
                    actionLabel = "去设置",
                    onAction = {
                        if (!audit.fineLocationGranted) {
                            actionFeedback = "请先授予精确定位权限，再设置后台「始终允许」"
                            fineLocationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        }
                    },
                    secondaryActionLabel = "详情页",
                    onSecondaryAction = { openAppDetailsSettings(context) },
                )
                HorizontalDivider()

                PermissionCheckRow(
                    title = "3. 通知权限",
                    subtitle = "用于显示监测常驻通知与打卡成功提醒",
                    granted = audit.notificationGranted,
                    actionLabel = "去开启",
                    onAction = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openAppDetailsSettings(context)
                        }
                    },
                )
                HorizontalDivider()

                PermissionCheckRow(
                    title = "4. 忽略电池优化",
                    subtitle = "防止系统 Doze 模式休眠中断定位服务与闹钟",
                    granted = audit.batteryOptimizationIgnored,
                    actionLabel = "一键关闭限制",
                    onAction = { requestIgnoreBatteryOptimization(context) },
                )
                HorizontalDivider()

                PermissionCheckRow(
                    title = "5. 精确闹钟权限",
                    subtitle = "用于到点（如 07:00 / 16:00）准时唤醒围栏监测",
                    granted = audit.exactAlarmGranted,
                    actionLabel = "去授权",
                    onAction = { requestExactAlarmPermission(context) },
                )
            }
        }

        // 2. vivo / OriginOS 保活引导卡片
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
            ),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "vivo / OriginOS 后台保活必查 3 步",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "① 应用耗电管理：设为「允许后台高耗电」",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "② 权限管理：开启「自启动」（保障重启或被清理后自动恢复调度）",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "③ 多任务界面：下拉本应用卡片并点击「锁定」",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(
                    onClick = { openAppDetailsSettings(context) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("打开应用详情页")
                }
            }
        }

        // 3. 后台监测控制台
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "后台监测控制台",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    StatusPill(
                        label = if (serviceStatus.isRunning) "运行中" else "空闲",
                        positive = serviceStatus.isRunning,
                    )
                }

                Text(
                    text = "当前监测时段：${serviceStatus.activeKind ?: "--"}${if (serviceStatus.isManualTest) "（手动测试）" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "服务状态说明：${serviceStatus.lastMessage}",
                    style = MaterialTheme.typography.bodySmall,
                )

                val snap = serviceStatus.latestSnapshot
                if (snap != null) {
                    Text(
                        text = "最近围栏快照：${snap.state.label} · 距离 ${snap.distanceM?.let { "${it.toInt()}m" } ?: "--"} · 停留 ${snap.elapsedDwellSeconds}/${snap.targetDwellSeconds}s",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                HorizontalDivider()

                val wakeText = wakeInfo.triggerAtMillis?.let { millis ->
                    val formatted = Instant.ofEpochMilli(millis)
                        .atZone(TimeUtil.DEFAULT_ZONE)
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    val kindName = when (wakeInfo.kind) {
                        "arrive" -> "上学"
                        "leave" -> "放学"
                        else -> wakeInfo.kind ?: "--"
                    }
                    "$formatted（$kindName）"
                } ?: "暂无自动唤醒计划"

                Text(
                    text = "下次自动唤醒：$wakeText",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "调度说明：${wakeInfo.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val current = repository.getOrCreateSettings()
                                MonitorScheduler.syncSchedule(context, current, repository)
                                actionFeedback = "已重新同步监测调度"
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("同步调度", maxLines = 1)
                    }

                    Button(
                        onClick = {
                            if (!CheckinMonitorService.hasLocationPermission(context)) {
                                actionFeedback = "请先授予位置权限后再启动监测"
                            } else if (settings.schoolLat == null || settings.schoolLng == null) {
                                actionFeedback = "请先在「定位诊断」页设置学校坐标"
                            } else {
                                val started = MonitorScheduler.startMonitorService(
                                    context = context,
                                    kind = null,
                                    windowEndMillis = null,
                                    isManualTest = true,
                                )
                                actionFeedback = if (started) "已手动拉起前台监测服务" else "启动前台监测失败"
                            }
                        },
                        modifier = Modifier.weight(1.3f),
                    ) {
                        Text("立即手动启动监测", maxLines = 1)
                    }
                }

                OutlinedButton(
                    onClick = {
                        MonitorScheduler.stopMonitorService(context)
                        actionFeedback = "已发送停止监测指令"
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("停止监测")
                }

                if (actionFeedback != null) {
                    Text(
                        text = actionFeedback!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun PermissionCheckRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill(
                label = if (granted) "已就绪" else "待处理",
                positive = granted,
            )
        }
        if (!granted) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAction) {
                    Text(actionLabel)
                }
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    OutlinedButton(onClick = onSecondaryAction) {
                        Text(secondaryActionLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, positive: Boolean) {
    val bg = if (positive) Color(0xFF2E7D32) else Color(0xFFEF6C00)
    Box(
        modifier = Modifier
            .background(color = bg, shape = RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun auditPermissions(context: Context): PermissionAuditState {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    val background = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }

    val notification = CheckinNotificationHelper.hasNotificationPermission(context)

    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val batteryIgnored = powerManager.isIgnoringBatteryOptimizations(context.packageName)

    val exactAlarm = MonitorScheduler.canScheduleExactAlarms(context)

    return PermissionAuditState(
        fineLocationGranted = fine,
        backgroundLocationGranted = background,
        notificationGranted = notification,
        batteryOptimizationIgnored = batteryIgnored,
        exactAlarmGranted = exactAlarm,
    )
}

private fun openAppDetailsSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )
    context.startActivity(intent)
}

private fun requestIgnoreBatteryOptimization(context: Context) {
    val directIntent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}"),
    )
    runCatching {
        context.startActivity(directIntent)
    }.onFailure {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure {
            openAppDetailsSettings(context)
        }
    }
}

private fun requestExactAlarmPermission(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val intent = Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:${context.packageName}"),
        )
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            openAppDetailsSettings(context)
        }
    } else {
        openAppDetailsSettings(context)
    }
}
