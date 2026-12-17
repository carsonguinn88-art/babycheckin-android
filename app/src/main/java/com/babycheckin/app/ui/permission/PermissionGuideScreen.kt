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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.babycheckin.app.service.CheckinNotificationHelper
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.SectionHeader
import com.babycheckin.app.ui.theme.StatusPill

data class PermissionAuditState(
    val fineLocationGranted: Boolean,
    val backgroundLocationGranted: Boolean,
    val notificationGranted: Boolean,
    val batteryOptimizationIgnored: Boolean,
    val exactAlarmGranted: Boolean,
) {
    val missingCount: Int
        get() = listOf(
            fineLocationGranted,
            backgroundLocationGranted,
            notificationGranted,
            batteryOptimizationIgnored,
            exactAlarmGranted,
        ).count { !it }

    val allGranted: Boolean
        get() = missingCount == 0
}

@Composable
fun PermissionGuideScreen(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = context as? LifecycleOwner
    var audit by remember { mutableStateOf(auditPermissions(context)) }
    var actionFeedback by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner, context) {
        val owner = lifecycleOwner
        if (owner != null) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    audit = auditPermissions(context)
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer) }
        } else {
            onDispose { }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BabyColors.SurfaceBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("系统权限自检")
            PermissionChecklistCard(
                audit = audit,
                onAuditChanged = { audit = it },
                feedbackMessage = actionFeedback,
                onFeedback = { actionFeedback = it },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("vivo / OriginOS 后台保活必查 3 步")
            OriginOsKeepAliveCard(compact = false)
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
fun PermissionChecklistCard(
    audit: PermissionAuditState,
    onAuditChanged: (PermissionAuditState) -> Unit,
    feedbackMessage: String?,
    onFeedback: (String?) -> Unit,
) {
    val context = LocalContext.current

    val fineLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        onAuditChanged(auditPermissions(context))
    }

    val backgroundLocationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        onAuditChanged(auditPermissions(context))
        if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            onFeedback("若系统未弹出选项，请在应用详情 -> 权限 -> 位置信息中选择「始终允许」")
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        onAuditChanged(auditPermissions(context))
    }

    CleanCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
            HairlineDivider()

            PermissionCheckRow(
                title = "2. 后台定位权限",
                subtitle = "请在系统定位权限中选择「始终允许」，否则息屏后台无法测距",
                granted = audit.backgroundLocationGranted,
                actionLabel = "去设置",
                onAction = {
                    if (!audit.fineLocationGranted) {
                        onFeedback("请先授予精确定位权限，再设置后台「始终允许」")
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
            HairlineDivider()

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
            HairlineDivider()

            PermissionCheckRow(
                title = "4. 忽略电池优化",
                subtitle = "防止系统 Doze 模式休眠中断定位服务与闹钟",
                granted = audit.batteryOptimizationIgnored,
                actionLabel = "一键关闭限制",
                onAction = { requestIgnoreBatteryOptimization(context) },
            )
            HairlineDivider()

            PermissionCheckRow(
                title = "5. 精确闹钟权限",
                subtitle = "用于到点（如 07:00 / 16:00）准时唤醒围栏监测",
                granted = audit.exactAlarmGranted,
                actionLabel = "去授权",
                onAction = { requestExactAlarmPermission(context) },
            )

            if (!feedbackMessage.isNullOrBlank()) {
                HairlineDivider()
                Text(
                    text = feedbackMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.Warning,
                )
            }
        }
    }
}

@Composable
fun OriginOsKeepAliveCard(compact: Boolean) {
    val context = LocalContext.current
    CleanCard {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (compact) {
                Text(
                    text = "vivo / OriginOS 保活 3 步",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Text(
                text = "① 应用耗电管理：设为「允许后台高耗电」",
                style = MaterialTheme.typography.bodySmall,
                color = BabyColors.TextPrimary,
            )
            Text(
                text = "② 权限管理：开启「自启动」（重启或被清理后自动恢复调度）",
                style = MaterialTheme.typography.bodySmall,
                color = BabyColors.TextPrimary,
            )
            Text(
                text = "③ 多任务界面：下拉本应用卡片并点击「锁定」",
                style = MaterialTheme.typography.bodySmall,
                color = BabyColors.TextPrimary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            OutlinedButton(
                onClick = { openAppDetailsSettings(context) },
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("打开应用详情页")
            }
        }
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.TextSecondary,
                )
            }
            StatusPill(
                text = if (granted) "已就绪" else "待处理",
                textColor = if (granted) BabyColors.Primary else BabyColors.Warning,
                bgColor = if (granted) BabyColors.PrimarySoft else BabyColors.WarningSoft,
            )
        }
        if (!granted) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                ) {
                    Text(actionLabel)
                }
                if (secondaryActionLabel != null && onSecondaryAction != null) {
                    OutlinedButton(
                        onClick = onSecondaryAction,
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    ) {
                        Text(secondaryActionLabel)
                    }
                }
            }
        }
    }
}

fun auditPermissions(context: Context): PermissionAuditState {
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

fun openAppDetailsSettings(context: Context) {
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
