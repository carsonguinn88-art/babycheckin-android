package com.babycheckin.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.export.BackupParseResult
import com.babycheckin.app.export.DataPortability
import com.babycheckin.app.export.RestoreOutcome
import com.babycheckin.app.location.CoordSystem
import com.babycheckin.app.location.CoordTransform
import com.babycheckin.app.location.NativeLocationTracker
import com.babycheckin.app.service.CheckinNotificationHelper
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.SectionHeader
import com.babycheckin.app.ui.theme.SettingsListRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class SettingsDialog {
    NONE,
    PROFILE,
    ARRIVE_RULE,
    LEAVE_RULE,
    GEOFENCE,
}

@Composable
fun SettingsScreen(
    repository: CheckinRepository,
    onOpenLocationDebug: () -> Unit,
    onOpenPermissionGuide: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.observeSettings().collectAsState(initial = AppSettingsEntity())

    var activeDialog by remember { mutableStateOf(SettingsDialog.NONE) }
    var pendingRestoreJson by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var overwriteSettingsOnRestore by remember { mutableStateOf(true) }
    var restoreResultDialog by remember { mutableStateOf<String?>(null) }
    var missingPermCount by remember { mutableStateOf(countMissingPermissions(context)) }

    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner != null) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    missingPermCount = countMissingPermissions(context)
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        } else {
            onDispose { }
        }
    }

    fun persistAndSync(updated: AppSettingsEntity) {
        scope.launch {
            repository.saveSettings(updated)
            MonitorScheduler.syncSchedule(context, updated, repository)
            onShowMessage("已保存并同步调度")
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val current = repository.getOrCreateSettings()
                    val all = repository.getAllCheckins()
                    val csv = DataPortability.exportCsv(all, current.lateThreshold)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                    "已导出 ${all.size} 条记录到 CSV"
                }.getOrElse { "CSV 导出失败：${it.message}" }
            }
            onShowMessage(message)
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val current = repository.getOrCreateSettings()
                    val all = repository.getAllCheckins()
                    val json = DataPortability.exportJson(current, all)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("无法写入目标文件")
                    "已备份 ${all.size} 条打卡记录与配置"
                }.getOrElse { "JSON 备份失败：${it.message}" }
            }
            onShowMessage(message)
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("无法读取备份文件")
                }.getOrNull()
            }
            if (text == null) {
                restoreResultDialog = "读取备份文件失败"
                return@launch
            }
            when (val parsed = DataPortability.parseBackupJson(text)) {
                is BackupParseResult.Error -> restoreResultDialog = "备份校验失败：${parsed.message}"
                is BackupParseResult.Success -> {
                    overwriteSettingsOnRestore = true
                    pendingRestoreJson = text to parsed.payload.checkins.size
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BabyColors.SurfaceBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
    ) {
        Text(
            text = "设置",
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
        )

        // 分组 1：日常与规则
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("日常与规则")
            CleanCard(paddingHorizontal = false) {
                SettingsListRow(
                    title = "宝宝与学校",
                    valueText = "${settings.childEmoji} ${settings.childName} · ${settings.schoolName}",
                    onClick = { activeDialog = SettingsDialog.PROFILE },
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
                SettingsListRow(
                    title = "上学监测",
                    subtitle = "${settings.arriveStart}–${settings.arriveEnd} · 迟到 ${settings.lateThreshold}",
                    showChevron = false,
                    onClick = { activeDialog = SettingsDialog.ARRIVE_RULE },
                    trailing = {
                        Switch(
                            checked = settings.autoArriveEnabled,
                            onCheckedChange = { enabled ->
                                persistAndSync(settings.copy(autoArriveEnabled = enabled))
                            },
                        )
                    },
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
                SettingsListRow(
                    title = "放学监测",
                    subtitle = "${settings.leaveStart}–${settings.leaveEnd}",
                    showChevron = false,
                    onClick = { activeDialog = SettingsDialog.LEAVE_RULE },
                    trailing = {
                        Switch(
                            checked = settings.autoLeaveEnabled,
                            onCheckedChange = { enabled ->
                                persistAndSync(settings.copy(autoLeaveEnabled = enabled))
                            },
                        )
                    },
                )
            }
        }

        // 分组 2：学校地理围栏
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("学校地理围栏")
            CleanCard(paddingHorizontal = false) {
                val configured = settings.schoolLat != null && settings.schoolLng != null
                SettingsListRow(
                    title = "学校位置与参数",
                    valueText = if (configured) {
                        "已设置 · ${settings.fenceRadiusM}m · ${settings.dwellSeconds}s"
                    } else {
                        "未设置"
                    },
                    valueColor = if (configured) BabyColors.TextSecondary else BabyColors.Warning,
                    onClick = { activeDialog = SettingsDialog.GEOFENCE },
                )
            }
        }

        // 分组 3：后台与诊断
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("后台与诊断")
            CleanCard(paddingHorizontal = false) {
                SettingsListRow(
                    title = "后台运行与权限自检",
                    valueText = if (missingPermCount == 0) "已就绪" else "待配置 $missingPermCount 项",
                    valueColor = if (missingPermCount == 0) BabyColors.Primary else BabyColors.Warning,
                    onClick = onOpenPermissionGuide,
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
                SettingsListRow(
                    title = "实时定位诊断",
                    onClick = onOpenLocationDebug,
                )
            }
        }

        // 分组 4：数据管理
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("数据管理")
            CleanCard(paddingHorizontal = false) {
                SettingsListRow(
                    title = "导出 CSV（Excel 可读）",
                    onClick = {
                        val dateTag = LocalDate.now(TimeUtil.DEFAULT_ZONE)
                            .format(DateTimeFormatter.BASIC_ISO_DATE)
                        exportCsvLauncher.launch("babycheckin_$dateTag.csv")
                    },
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
                SettingsListRow(
                    title = "导出 JSON 备份",
                    onClick = {
                        val dateTag = LocalDate.now(TimeUtil.DEFAULT_ZONE)
                            .format(DateTimeFormatter.BASIC_ISO_DATE)
                        exportJsonLauncher.launch("babycheckin_backup_$dateTag.json")
                    },
                )
                HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
                SettingsListRow(
                    title = "从 JSON 备份恢复",
                    onClick = {
                        importJsonLauncher.launch(
                            arrayOf("application/json", "text/plain", "*/*"),
                        )
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }

    when (activeDialog) {
        SettingsDialog.PROFILE -> ProfileEditDialog(
            settings = settings,
            onDismiss = { activeDialog = SettingsDialog.NONE },
            onSave = { updated ->
                activeDialog = SettingsDialog.NONE
                persistAndSync(updated)
            },
        )
        SettingsDialog.ARRIVE_RULE -> ArriveRuleDialog(
            settings = settings,
            onDismiss = { activeDialog = SettingsDialog.NONE },
            onSave = { updated ->
                activeDialog = SettingsDialog.NONE
                persistAndSync(updated)
            },
        )
        SettingsDialog.LEAVE_RULE -> LeaveRuleDialog(
            settings = settings,
            onDismiss = { activeDialog = SettingsDialog.NONE },
            onSave = { updated ->
                activeDialog = SettingsDialog.NONE
                persistAndSync(updated)
            },
        )
        SettingsDialog.GEOFENCE -> GeofenceConfigDialog(
            settings = settings,
            onDismiss = { activeDialog = SettingsDialog.NONE },
            onSave = { updated ->
                activeDialog = SettingsDialog.NONE
                persistAndSync(updated)
            },
        )
        SettingsDialog.NONE -> Unit
    }

    pendingRestoreJson?.let { (jsonText, recordCount) ->
        AlertDialog(
            onDismissRequest = { pendingRestoreJson = null },
            containerColor = BabyColors.CardBg,
            shape = RoundedCornerShape(AppDimens.CardCorner),
            title = { Text("恢复备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "检测到 $recordCount 条打卡记录，将按日期与类型幂等合并（不覆写既有打卡）。",
                        color = BabyColors.TextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("同时恢复系统设置", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = overwriteSettingsOnRestore,
                            onCheckedChange = { overwriteSettingsOnRestore = it },
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRestoreJson = null
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                DataPortability.restoreBackup(
                                    jsonText = jsonText,
                                    target = repository,
                                    overwriteSettings = overwriteSettingsOnRestore,
                                )
                            }
                            when (outcome) {
                                is RestoreOutcome.Success -> {
                                    val res = outcome.result
                                    val latest = repository.getOrCreateSettings()
                                    MonitorScheduler.syncSchedule(context, latest, repository)
                                    restoreResultDialog =
                                        "恢复完成：新增 ${res.insertedCount} 条，跳过重复 ${res.skippedCount} 条，设置${if (res.settingsRestored) "已覆盖" else "保持不变"}，调度已同步。"
                                }
                                is RestoreOutcome.Failure -> {
                                    restoreResultDialog = "恢复失败：${outcome.message}"
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                ) {
                    Text("开始恢复")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestoreJson = null }) {
                    Text("取消", color = BabyColors.TextSecondary)
                }
            },
        )
    }

    restoreResultDialog?.let { msg ->
        AlertDialog(
            onDismissRequest = { restoreResultDialog = null },
            containerColor = BabyColors.CardBg,
            shape = RoundedCornerShape(AppDimens.CardCorner),
            title = { Text("恢复结果") },
            text = { Text(msg) },
            confirmButton = {
                Button(
                    onClick = { restoreResultDialog = null },
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                ) {
                    Text("知道了")
                }
            },
        )
    }
}

@Composable
private fun ProfileEditDialog(
    settings: AppSettingsEntity,
    onDismiss: () -> Unit,
    onSave: (AppSettingsEntity) -> Unit,
) {
    var emoji by remember { mutableStateOf(settings.childEmoji) }
    var name by remember { mutableStateOf(settings.childName) }
    var school by remember { mutableStateOf(settings.schoolName) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BabyColors.CardBg,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        title = { Text("宝宝与学校") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = emoji,
                    onValueChange = { emoji = it },
                    label = { Text("头像 Emoji") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("宝宝昵称") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = school,
                    onValueChange = { school = it },
                    label = { Text("学校名称") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, color = BabyColors.Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (emoji.isBlank() || name.isBlank() || school.isBlank()) {
                        error = "三项均不能为空"
                        return@Button
                    }
                    onSave(
                        settings.copy(
                            childEmoji = emoji.trim(),
                            childName = name.trim(),
                            schoolName = school.trim(),
                        ),
                    )
                },
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = BabyColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun ArriveRuleDialog(
    settings: AppSettingsEntity,
    onDismiss: () -> Unit,
    onSave: (AppSettingsEntity) -> Unit,
) {
    var start by remember { mutableStateOf(settings.arriveStart) }
    var end by remember { mutableStateOf(settings.arriveEnd) }
    var late by remember { mutableStateOf(settings.lateThreshold) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BabyColors.CardBg,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        title = { Text("上学时段与迟到线") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = start,
                    onValueChange = { start = it },
                    label = { Text("开始时间 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = end,
                    onValueChange = { end = it },
                    label = { Text("结束时间 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = late,
                    onValueChange = { late = it },
                    label = { Text("迟到阈值 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, color = BabyColors.Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = try {
                        listOf(start, end, late).map { TimeUtil.minutesToHm(TimeUtil.hmToMinutes(it)) }
                    } catch (e: IllegalArgumentException) {
                        error = e.message
                        return@Button
                    }
                    onSave(
                        settings.copy(
                            arriveStart = normalized[0],
                            arriveEnd = normalized[1],
                            lateThreshold = normalized[2],
                        ),
                    )
                },
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = BabyColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun LeaveRuleDialog(
    settings: AppSettingsEntity,
    onDismiss: () -> Unit,
    onSave: (AppSettingsEntity) -> Unit,
) {
    var start by remember { mutableStateOf(settings.leaveStart) }
    var end by remember { mutableStateOf(settings.leaveEnd) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BabyColors.CardBg,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        title = { Text("放学时段") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = start,
                    onValueChange = { start = it },
                    label = { Text("开始时间 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = end,
                    onValueChange = { end = it },
                    label = { Text("结束时间 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error!!, color = BabyColors.Danger, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = try {
                        listOf(start, end).map { TimeUtil.minutesToHm(TimeUtil.hmToMinutes(it)) }
                    } catch (e: IllegalArgumentException) {
                        error = e.message
                        return@Button
                    }
                    onSave(
                        settings.copy(
                            leaveStart = normalized[0],
                            leaveEnd = normalized[1],
                        ),
                    )
                },
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = BabyColors.TextSecondary)
            }
        },
    )
}

@Composable
private fun GeofenceConfigDialog(
    settings: AppSettingsEntity,
    onDismiss: () -> Unit,
    onSave: (AppSettingsEntity) -> Unit,
) {
    val context = LocalContext.current
    val tracker = remember(context) { NativeLocationTracker(context) }
    val currentSample by tracker.currentSample.collectAsState()
    val isTracking by tracker.isTracking.collectAsState()

    var showManualCoord by remember { mutableStateOf(false) }
    var coordSystem by remember { mutableStateOf(CoordSystem.WGS84) }
    var latInput by remember { mutableStateOf(settings.schoolLat?.let { formatCoord(it) } ?: "") }
    var lngInput by remember { mutableStateOf(settings.schoolLng?.let { formatCoord(it) } ?: "") }
    var radiusInput by remember { mutableStateOf(settings.fenceRadiusM.toString()) }
    var dwellInput by remember { mutableStateOf(settings.dwellSeconds.toString()) }
    var accInput by remember { mutableStateOf(settings.minAccuracyM.toString()) }
    var statusTip by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (tracker.hasAnyLocationPermission()) {
            tracker.start()
            statusTip = "定位已开启，等待首个有效定位点..."
        } else {
            statusTip = "未授予位置权限"
        }
    }

    DisposableEffect(tracker) {
        if (tracker.hasAnyLocationPermission()) {
            tracker.start()
        }
        onDispose { tracker.stop() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BabyColors.CardBg,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        title = { Text("学校位置与围栏参数") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (latInput.isNotBlank() && lngInput.isNotBlank()) {
                        "当前坐标 (WGS-84)：$latInput, $lngInput"
                    } else {
                        "尚未设置学校坐标"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = BabyColors.TextSecondary,
                )

                Button(
                    onClick = {
                        if (!tracker.hasAnyLocationPermission()) {
                            permLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                            return@Button
                        }
                        if (!isTracking) tracker.start()
                        val sample = currentSample
                        if (sample == null) {
                            statusTip = "正在定位中，请稍候几秒再试"
                        } else {
                            coordSystem = CoordSystem.WGS84
                            latInput = formatCoord(sample.lat)
                            lngInput = formatCoord(sample.lng)
                            statusTip = "已采集当前定位 (±${sample.accuracyM.toInt()}m)，点击下方保存生效"
                        }
                    },
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (currentSample != null) {
                            "一键将当前定位设为学校位置 (±${currentSample!!.accuracyM.toInt()}m)"
                        } else {
                            "一键将当前定位设为学校位置（WGS-84）"
                        },
                    )
                }

                TextButton(onClick = { showManualCoord = !showManualCoord }) {
                    Text(
                        text = if (showManualCoord) "收起手动坐标输入 ▴" else "手动输入坐标（WGS-84 / GCJ-02 / BD-09） ▾",
                        color = BabyColors.Primary,
                    )
                }

                if (showManualCoord) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CoordSystem.entries.forEach { sys ->
                            FilterChip(
                                selected = coordSystem == sys,
                                onClick = { coordSystem = sys },
                                label = { Text(sys.label, maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = BabyColors.PrimarySoft,
                                    selectedLabelColor = BabyColors.Primary,
                                ),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = latInput,
                            onValueChange = { latInput = it },
                            label = { Text("纬度") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = lngInput,
                            onValueChange = { lngInput = it },
                            label = { Text("经度") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = radiusInput,
                        onValueChange = { radiusInput = it },
                        label = { Text("半径(m)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = dwellInput,
                        onValueChange = { dwellInput = it },
                        label = { Text("停留(s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = accInput,
                        onValueChange = { accInput = it },
                        label = { Text("精度") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                        modifier = Modifier.weight(1f),
                    )
                }

                if (statusTip != null) {
                    Text(
                        text = statusTip!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = BabyColors.Primary,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val radius = radiusInput.trim().toIntOrNull()
                    val dwell = dwellInput.trim().toIntOrNull()
                    val acc = accInput.trim().toIntOrNull()
                    if (radius == null || radius <= 0 ||
                        dwell == null || dwell < 0 ||
                        acc == null || acc <= 0
                    ) {
                        statusTip = "围栏参数无效：请填正整数"
                        return@Button
                    }

                    val finalWgs = if (latInput.isNotBlank() || lngInput.isNotBlank()) {
                        val lat = latInput.trim().toDoubleOrNull()
                        val lng = lngInput.trim().toDoubleOrNull()
                        if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                            statusTip = "经纬度格式或范围不合法"
                            return@Button
                        }
                        CoordTransform.toWgs84(lat, lng, coordSystem)
                    } else {
                        null
                    }

                    onSave(
                        settings.copy(
                            schoolLat = finalWgs?.lat ?: settings.schoolLat,
                            schoolLng = finalWgs?.lng ?: settings.schoolLng,
                            fenceRadiusM = radius,
                            dwellSeconds = dwell,
                            minAccuracyM = acc,
                        ),
                    )
                },
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
            ) {
                Text("取消", color = BabyColors.TextSecondary)
            }
        },
    )
}

private fun countMissingPermissions(context: Context): Int {
    var missing = 0
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        missing++
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION) !=
        PackageManager.PERMISSION_GRANTED
    ) {
        missing++
    }
    if (!CheckinNotificationHelper.hasNotificationPermission(context)) {
        missing++
    }
    val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
        missing++
    }
    if (!MonitorScheduler.canScheduleExactAlarms(context)) {
        missing++
    }
    return missing
}

private fun formatCoord(value: Double): String = String.format(Locale.US, "%.6f", value)
