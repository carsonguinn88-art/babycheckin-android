package com.babycheckin.app.ui.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.export.DataPortability
import com.babycheckin.app.export.RestoreOutcome
import com.babycheckin.app.location.CoordSystem
import com.babycheckin.app.location.CoordTransform
import com.babycheckin.app.location.NativeLocationTracker
import com.babycheckin.app.service.MonitorScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun SettingsScreen(
    repository: CheckinRepository,
    onOpenLocationDebug: () -> Unit,
    onOpenPermissionGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tracker = remember(context) { NativeLocationTracker(context) }

    val settings by repository.observeSettings().collectAsState(initial = AppSettingsEntity())
    val currentSample by tracker.currentSample.collectAsState()
    val isTracking by tracker.isTracking.collectAsState()

    // 表单状态
    var childName by remember { mutableStateOf(settings.childName) }
    var childEmoji by remember { mutableStateOf(settings.childEmoji) }
    var schoolName by remember { mutableStateOf(settings.schoolName) }
    var lateThreshold by remember { mutableStateOf(settings.lateThreshold) }
    var arriveStart by remember { mutableStateOf(settings.arriveStart) }
    var arriveEnd by remember { mutableStateOf(settings.arriveEnd) }
    var leaveStart by remember { mutableStateOf(settings.leaveStart) }
    var leaveEnd by remember { mutableStateOf(settings.leaveEnd) }
    var autoArriveEnabled by remember { mutableStateOf(settings.autoArriveEnabled) }
    var autoLeaveEnabled by remember { mutableStateOf(settings.autoLeaveEnabled) }
    var fenceRadius by remember { mutableStateOf(settings.fenceRadiusM.toString()) }
    var dwellSeconds by remember { mutableStateOf(settings.dwellSeconds.toString()) }
    var minAccuracy by remember { mutableStateOf(settings.minAccuracyM.toString()) }
    var latInput by remember { mutableStateOf(settings.schoolLat?.let { formatCoord(it) } ?: "") }
    var lngInput by remember { mutableStateOf(settings.schoolLng?.let { formatCoord(it) } ?: "") }
    var coordSystem by remember { mutableStateOf(CoordSystem.WGS84) }

    var overwriteSettingsOnRestore by remember { mutableStateOf(true) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var restoreDialogMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(settings) {
        childName = settings.childName
        childEmoji = settings.childEmoji
        schoolName = settings.schoolName
        lateThreshold = settings.lateThreshold
        arriveStart = settings.arriveStart
        arriveEnd = settings.arriveEnd
        leaveStart = settings.leaveStart
        leaveEnd = settings.leaveEnd
        autoArriveEnabled = settings.autoArriveEnabled
        autoLeaveEnabled = settings.autoLeaveEnabled
        fenceRadius = settings.fenceRadiusM.toString()
        dwellSeconds = settings.dwellSeconds.toString()
        minAccuracy = settings.minAccuracyM.toString()
        latInput = settings.schoolLat?.let { formatCoord(it) } ?: ""
        lngInput = settings.schoolLng?.let { formatCoord(it) } ?: ""
    }

    DisposableEffect(tracker) {
        onDispose { tracker.stop() }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (tracker.hasAnyLocationPermission()) {
            tracker.start()
            feedbackMessage = "定位已启动，请稍候再次点击「设为学校位置」"
        } else {
            feedbackMessage = "未授予位置权限，无法自动采点"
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
                    } ?: error("无法打开目标文件写入流")
                    "已导出 ${all.size} 条记录到 CSV"
                }.getOrElse { "CSV 导出失败：${it.message}" }
            }
            feedbackMessage = message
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
                    } ?: error("无法打开目标文件写入流")
                    "已备份 ${all.size} 条打卡记录与全部设置"
                }.getOrElse { "JSON 备份导出失败：${it.message}" }
            }
            feedbackMessage = message
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                val jsonText = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: error("无法读取备份文件")
                }.getOrElse {
                    return@withContext RestoreOutcome.Failure("读取文件失败：${it.message}")
                }
                DataPortability.restoreBackup(
                    jsonText = jsonText,
                    target = repository,
                    overwriteSettings = overwriteSettingsOnRestore,
                )
            }
            when (outcome) {
                is RestoreOutcome.Success -> {
                    val res = outcome.result
                    val latestSettings = repository.getOrCreateSettings()
                    MonitorScheduler.syncSchedule(context, latestSettings, repository)
                    restoreDialogMessage =
                        "恢复成功：\n• 新增打卡记录：${res.insertedCount} 条\n• 跳过重复记录：${res.skippedCount} 条\n• 恢复配置：${if (res.settingsRestored) "已覆盖" else "保持原配置"}\n• 系统闹钟调度已同步刷新"
                }
                is RestoreOutcome.Failure -> {
                    restoreDialogMessage = "恢复失败：${outcome.message}"
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "设置与数据管理",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // 1. 基础信息与打卡规则
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "基础信息与打卡规则",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = childEmoji,
                        onValueChange = { childEmoji = it },
                        label = { Text("头像") },
                        singleLine = true,
                        modifier = Modifier.weight(0.35f),
                    )
                    OutlinedTextField(
                        value = childName,
                        onValueChange = { childName = it },
                        label = { Text("宝宝昵称") },
                        singleLine = true,
                        modifier = Modifier.weight(0.65f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = schoolName,
                        onValueChange = { schoolName = it },
                        label = { Text("学校名称") },
                        singleLine = true,
                        modifier = Modifier.weight(0.6f),
                    )
                    OutlinedTextField(
                        value = lateThreshold,
                        onValueChange = { lateThreshold = it },
                        label = { Text("迟到线 (HH:mm)") },
                        singleLine = true,
                        modifier = Modifier.weight(0.4f),
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("自动上学监测", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoArriveEnabled, onCheckedChange = { autoArriveEnabled = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = arriveStart,
                        onValueChange = { arriveStart = it },
                        label = { Text("上学开始") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = arriveEnd,
                        onValueChange = { arriveEnd = it },
                        label = { Text("上学结束") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("自动放学监测", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = autoLeaveEnabled, onCheckedChange = { autoLeaveEnabled = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = leaveStart,
                        onValueChange = { leaveStart = it },
                        label = { Text("放学开始") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = leaveEnd,
                        onValueChange = { leaveEnd = it },
                        label = { Text("放学结束") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = fenceRadius,
                        onValueChange = { fenceRadius = it },
                        label = { Text("半径(m)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = dwellSeconds,
                        onValueChange = { dwellSeconds = it },
                        label = { Text("停留(s)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = minAccuracy,
                        onValueChange = { minAccuracy = it },
                        label = { Text("精度上限") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                Button(
                    onClick = {
                        val validRadius = fenceRadius.trim().toIntOrNull()
                        val validDwell = dwellSeconds.trim().toIntOrNull()
                        val validAcc = minAccuracy.trim().toIntOrNull()
                        if (childName.isBlank() || childEmoji.isBlank() || schoolName.isBlank()) {
                            feedbackMessage = "宝宝昵称、头像与学校名称不能为空"
                            return@Button
                        }
                        if (validRadius == null || validRadius <= 0 ||
                            validDwell == null || validDwell < 0 ||
                            validAcc == null || validAcc <= 0
                        ) {
                            feedbackMessage = "围栏半径与精度上限需为正整数，停留秒数不能为负"
                            return@Button
                        }
                        val normalizedTimes = try {
                            listOf(lateThreshold, arriveStart, arriveEnd, leaveStart, leaveEnd)
                                .map { TimeUtil.minutesToHm(TimeUtil.hmToMinutes(it)) }
                        } catch (e: IllegalArgumentException) {
                            feedbackMessage = e.message
                            return@Button
                        }

                        scope.launch {
                            val updated = settings.copy(
                                childName = childName.trim(),
                                childEmoji = childEmoji.trim(),
                                schoolName = schoolName.trim(),
                                lateThreshold = normalizedTimes[0],
                                arriveStart = normalizedTimes[1],
                                arriveEnd = normalizedTimes[2],
                                leaveStart = normalizedTimes[3],
                                leaveEnd = normalizedTimes[4],
                                autoArriveEnabled = autoArriveEnabled,
                                autoLeaveEnabled = autoLeaveEnabled,
                                fenceRadiusM = validRadius,
                                dwellSeconds = validDwell,
                                minAccuracyM = validAcc,
                            )
                            repository.saveSettings(updated)
                            MonitorScheduler.syncSchedule(context, updated, repository)
                            feedbackMessage = "已保存规则设置并同步系统闹钟调度"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("保存基础与监测规则")
                }
            }
        }

        // 2. 学校位置设置（复用 W2 采点与多坐标系转 WGS-84）
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "学校位置（WGS-84 存储）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (settings.schoolLat != null && settings.schoolLng != null) {
                        "当前已保存：${formatCoord(settings.schoolLat!!)}, ${formatCoord(settings.schoolLng!!)}"
                    } else {
                        "当前未设置学校坐标"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )

                Button(
                    onClick = {
                        if (!tracker.hasAnyLocationPermission()) {
                            locationPermissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ),
                            )
                            return@Button
                        }
                        if (!isTracking) {
                            tracker.start()
                        }
                        val sample = currentSample
                        if (sample == null) {
                            feedbackMessage = "正在获取当前定位，请几秒后再次点击保存"
                        } else {
                            scope.launch {
                                val updated = settings.copy(
                                    schoolLat = sample.lat,
                                    schoolLng = sample.lng,
                                )
                                repository.saveSettings(updated)
                                MonitorScheduler.syncSchedule(context, updated, repository)
                                tracker.stop()
                                coordSystem = CoordSystem.WGS84
                                feedbackMessage = "已设为当前定位（WGS-84 零偏移）并同步调度"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (currentSample != null) {
                            "一键将当前定位设为学校位置 (±${currentSample!!.accuracyM.toInt()}m)"
                        } else {
                            "获取当前定位并设为学校位置"
                        },
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CoordSystem.entries.forEach { sys ->
                        FilterChip(
                            selected = coordSystem == sys,
                            onClick = { coordSystem = sys },
                            label = { Text(sys.label, maxLines = 1) },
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
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lngInput,
                        onValueChange = { lngInput = it },
                        label = { Text("经度") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedButton(
                    onClick = {
                        val lat = latInput.trim().toDoubleOrNull()
                        val lng = lngInput.trim().toDoubleOrNull()
                        if (lat == null || lng == null || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
                            feedbackMessage = "请输入合法的经纬度数值"
                            return@OutlinedButton
                        }
                        val wgs = CoordTransform.toWgs84(lat, lng, coordSystem)
                        scope.launch {
                            val updated = settings.copy(schoolLat = wgs.lat, schoolLng = wgs.lng)
                            repository.saveSettings(updated)
                            MonitorScheduler.syncSchedule(context, updated, repository)
                            feedbackMessage = "已保存学校坐标（${coordSystem.label} -> WGS-84: ${formatCoord(wgs.lat)}, ${formatCoord(wgs.lng)}）"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("保存手动学校坐标")
                }
            }
        }

        // 3. 数据导出与备份恢复（SAF）
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "数据导出与全量备份",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Button(
                    onClick = {
                        val dateTag = LocalDate.now(TimeUtil.DEFAULT_ZONE)
                            .format(DateTimeFormatter.BASIC_ISO_DATE)
                        exportCsvLauncher.launch("babycheckin_$dateTag.csv")
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("导出 CSV（Excel 可直接打开）")
                }
                OutlinedButton(
                    onClick = {
                        val dateTag = LocalDate.now(TimeUtil.DEFAULT_ZONE)
                            .format(DateTimeFormatter.BASIC_ISO_DATE)
                        exportJsonLauncher.launch("babycheckin_backup_$dateTag.json")
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("导出 JSON 全量备份")
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("恢复时覆盖当前设置", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = overwriteSettingsOnRestore,
                        onCheckedChange = { overwriteSettingsOnRestore = it },
                    )
                }
                OutlinedButton(
                    onClick = {
                        importJsonLauncher.launch(
                            arrayOf("application/json", "text/plain", "*/*"),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("从 JSON 备份恢复（按天/类型幂等合并）")
                }
            }
        }

        // 4. 工具与诊断入口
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
                Text(
                    text = "工具与后台诊断",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenLocationDebug() }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("实时定位诊断与实地采点", style = MaterialTheme.typography.bodyMedium)
                    Text("进入 ›", color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenPermissionGuide() }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("后台监测与 OriginOS 权限自检", style = MaterialTheme.typography.bodyMedium)
                    Text("进入 ›", color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (feedbackMessage != null) {
            Text(
                text = feedbackMessage!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    restoreDialogMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { restoreDialogMessage = null },
            title = { Text("备份恢复结果") },
            text = { Text(msg) },
            confirmButton = {
                Button(onClick = { restoreDialogMessage = null }) {
                    Text("知道了")
                }
            },
        )
    }
}

private fun formatCoord(value: Double): String = String.format(Locale.US, "%.6f", value)
