package com.babycheckin.app.ui.debug

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.CheckinEngine
import com.babycheckin.app.domain.CheckinRequest
import com.babycheckin.app.domain.CheckinResult
import com.babycheckin.app.location.CoordSystem
import com.babycheckin.app.location.CoordTransform
import com.babycheckin.app.location.GeofenceEvaluator
import com.babycheckin.app.location.GeofenceSnapshot
import com.babycheckin.app.location.GeofenceState
import com.babycheckin.app.location.NativeLocationTracker
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.SectionHeader
import com.babycheckin.app.ui.theme.StatusPill
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class DiagnosticLogEntry(
    val timeText: String,
    val provider: String,
    val accuracyM: Float,
    val distanceM: Double?,
    val state: GeofenceState,
    val reason: String,
)

@Composable
fun LocationDebugScreen(
    repository: CheckinRepository,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val tracker = remember(context) { NativeLocationTracker(context) }
    val evaluator = remember { GeofenceEvaluator() }
    val checkinEngine = remember(repository) { CheckinEngine(repository) }

    val settings by repository.observeSettings().collectAsState(initial = AppSettingsEntity())
    val isTracking by tracker.isTracking.collectAsState()
    val currentSample by tracker.currentSample.collectAsState()
    val availability by tracker.providerAvailability.collectAsState()

    var hasFinePermission by remember { mutableStateOf(tracker.hasFineLocationPermission()) }
    var hasAnyPermission by remember { mutableStateOf(tracker.hasAnyLocationPermission()) }
    var snapshot by remember {
        mutableStateOf(
            GeofenceSnapshot(
                state = GeofenceState.IDLE,
                distanceM = null,
                accuracyM = null,
                elapsedDwellSeconds = 0,
                targetDwellSeconds = settings.dwellSeconds,
                matchedWindowKind = null,
                triggeredKind = null,
                reason = "点击「开始实时诊断」采集 GPS/网络定位",
                sample = null,
            ),
        )
    }

    val logs = remember { mutableStateListOf<DiagnosticLogEntry>() }

    var selectedCoordSystem by remember { mutableStateOf(CoordSystem.WGS84) }
    var latInput by remember { mutableStateOf("") }
    var lngInput by remember { mutableStateOf("") }
    var radiusInput by remember { mutableStateOf(settings.fenceRadiusM.toString()) }
    var dwellInput by remember { mutableStateOf(settings.dwellSeconds.toString()) }
    var accuracyInput by remember { mutableStateOf(settings.minAccuracyM.toString()) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var writeTestCheckinEnabled by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repository.getOrCreateSettings()
    }

    LaunchedEffect(settings) {
        radiusInput = settings.fenceRadiusM.toString()
        dwellInput = settings.dwellSeconds.toString()
        accuracyInput = settings.minAccuracyM.toString()
        if (latInput.isBlank() && settings.schoolLat != null) {
            latInput = formatCoord(settings.schoolLat!!)
        }
        if (lngInput.isBlank() && settings.schoolLng != null) {
            lngInput = formatCoord(settings.schoolLng!!)
        }
        currentSample?.let { latest ->
            snapshot = evaluator.evaluate(latest, settings)
        }
    }

    val currentSettings by rememberUpdatedState(settings)
    val currentWriteTestEnabled by rememberUpdatedState(writeTestCheckinEnabled)

    LaunchedEffect(tracker) {
        tracker.rawSamples.collect { sample ->
            val activeSettings = currentSettings
            val evaluated = evaluator.evaluate(sample, activeSettings)
            snapshot = evaluated
            val timeStr = Instant.ofEpochMilli(sample.timestampMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalTime()
                .format(DateTimeFormatter.ofPattern("HH:mm:ss"))
            logs.add(
                0,
                DiagnosticLogEntry(
                    timeText = timeStr,
                    provider = sample.provider,
                    accuracyM = sample.accuracyM,
                    distanceM = evaluated.distanceM,
                    state = evaluated.state,
                    reason = evaluated.reason,
                ),
            )
            if (logs.size > 15) {
                logs.removeAt(logs.lastIndex)
            }

            if (currentWriteTestEnabled &&
                evaluated.state == GeofenceState.TRIGGERED &&
                evaluated.triggeredKind != null
            ) {
                when (
                    val res = checkinEngine.recordCheckin(
                        CheckinRequest(
                            kind = evaluated.triggeredKind,
                            occurredAtMillis = sample.timestampMillis,
                            lat = sample.lat,
                            lng = sample.lng,
                            accuracy = sample.accuracyM,
                            source = CheckinEntity.SOURCE_AUTO,
                            note = "W2 诊断联动触发",
                        ),
                        activeSettings,
                    )
                ) {
                    is CheckinResult.Success -> {
                        feedbackMessage = if (res.created) {
                            "联动写入成功：${res.checkin.kind} @ ${res.checkin.localTime}"
                        } else {
                            "今日已有 ${res.checkin.kind} 记录（幂等保持原记录 ${res.checkin.localTime}）"
                        }
                    }
                    is CheckinResult.OutsideWindow -> {
                        feedbackMessage = "未落入时段：${res.localTime} (${res.windowStart}-${res.windowEnd})"
                    }
                    is CheckinResult.InvalidInput -> {
                        feedbackMessage = "联动输入异常：${res.reason}"
                    }
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        hasFinePermission = tracker.hasFineLocationPermission()
        hasAnyPermission = tracker.hasAnyLocationPermission()
        if (hasAnyPermission && !isTracking) {
            tracker.start()
        }
    }

    DisposableEffect(tracker) {
        onDispose {
            tracker.stop()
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
        // 1. 权限与监测开关区
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("权限与监测")
            CleanCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = when {
                            hasFinePermission -> "权限状态：已授予精确定位 (FINE)"
                            hasAnyPermission -> "权限状态：仅授予粗略定位，请升级为精确定位"
                            else -> "权限状态：未授予位置权限"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (hasFinePermission) BabyColors.Primary else BabyColors.Danger,
                    )
                    Text(
                        text = "Provider：GPS=${onOff(availability.gpsEnabled)}  网络=${onOff(availability.networkEnabled)}  Fused=${onOff(availability.fusedEnabled)}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!hasFinePermission) {
                            Button(
                                onClick = {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        ),
                                    )
                                },
                                shape = RoundedCornerShape(AppDimens.ButtonCorner),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("申请精确定位")
                            }
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null),
                                    )
                                    context.startActivity(intent)
                                },
                                shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            ) {
                                Text("系统设置")
                            }
                        }

                        Button(
                            onClick = {
                                if (isTracking) {
                                    tracker.stop()
                                } else {
                                    hasFinePermission = tracker.hasFineLocationPermission()
                                    hasAnyPermission = tracker.hasAnyLocationPermission()
                                    if (!hasAnyPermission) {
                                        permissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                            ),
                                        )
                                    } else {
                                        evaluator.reset()
                                        tracker.start()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (isTracking) "停止实时诊断" else "开始实时诊断")
                        }
                    }
                }
            }
        }

        // 2. 实时遥测卡片
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("实时遥测")
            CleanCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DebugStatePill(snapshot.state)
                        Text(
                            text = snapshot.sample?.provider?.uppercase(Locale.US) ?: "--",
                            style = MaterialTheme.typography.labelMedium,
                            color = BabyColors.TextSecondary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MetricBlock(
                            title = "距学校距离",
                            value = snapshot.distanceM?.let { "${it.toInt()} m" } ?: "--",
                        )
                        MetricBlock(
                            title = "当前精度",
                            value = snapshot.accuracyM?.let { "${it.toInt()} m" } ?: "--",
                        )
                        MetricBlock(
                            title = "停留进度",
                            value = "${snapshot.elapsedDwellSeconds}s / ${snapshot.targetDwellSeconds}s",
                        )
                    }

                    val target = snapshot.targetDwellSeconds.coerceAtLeast(1)
                    val progress = (snapshot.elapsedDwellSeconds.toFloat() / target).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        color = BabyColors.Primary,
                        trackColor = BabyColors.PrimarySoft,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = "原始 WGS-84：" + (
                            currentSample?.let {
                                "${formatCoord(it.lat)}, ${formatCoord(it.lng)} (${it.provider}, ±${it.accuracyM.toInt()}m)"
                            } ?: "尚未收到定位点"
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        text = "判定说明：${snapshot.reason}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (snapshot.triggeredKind != null) {
                        Text(
                            text = "触发动作：${snapshot.triggeredKind}（当前处于诊断模式${if (writeTestCheckinEnabled) "，已开启测试落库" else "，未自动写库"}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = BabyColors.Primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    HairlineDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "写入测试打卡（触发时经 CheckinEngine 落库）",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = writeTestCheckinEnabled,
                            onCheckedChange = { writeTestCheckinEnabled = it },
                        )
                    }
                }
            }
        }

        // 3. 学校位置与围栏调参区
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader("学校位置与围栏参数（存为 WGS-84）")
            CleanCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (settings.schoolLat != null && settings.schoolLng != null) {
                            "当前库内学校坐标 (WGS-84)：${formatCoord(settings.schoolLat!!)}, ${formatCoord(settings.schoolLng!!)}"
                        } else {
                            "当前库内学校坐标：未设置"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                    )

                    Button(
                        onClick = {
                            val sample = currentSample
                            if (sample == null) {
                                feedbackMessage = "暂无可用定位点，请先开启实时诊断并等待定位成功"
                            } else {
                                scope.launch {
                                    val updated = settings.copy(
                                        schoolLat = sample.lat,
                                        schoolLng = sample.lng,
                                    )
                                    repository.saveSettings(updated)
                                    selectedCoordSystem = CoordSystem.WGS84
                                    latInput = formatCoord(sample.lat)
                                    lngInput = formatCoord(sample.lng)
                                    evaluator.reset()
                                    feedbackMessage = "已设为学校坐标 (WGS-84 零偏移)：${formatCoord(sample.lat)}, ${formatCoord(sample.lng)}"
                                }
                            }
                        },
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("一键将当前定位设为学校位置（WGS-84 零偏移）")
                    }

                    HairlineDivider()

                    Text(
                        text = "备选手动输入（保存时自动转 WGS-84）",
                        style = MaterialTheme.typography.labelMedium,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CoordSystem.entries.forEach { system ->
                            FilterChip(
                                selected = selectedCoordSystem == system,
                                onClick = { selectedCoordSystem = system },
                                label = { Text(system.label, maxLines = 1) },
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
                            label = { Text("纬度 Lat") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = lngInput,
                            onValueChange = { lngInput = it },
                            label = { Text("经度 Lng") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            modifier = Modifier.weight(1f),
                        )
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
                            value = accuracyInput,
                            onValueChange = { accuracyInput = it },
                            label = { Text("精度上限") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(AppDimens.ButtonCorner),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            val parsedLat = latInput.trim().toDoubleOrNull()
                            val parsedLng = lngInput.trim().toDoubleOrNull()
                            val parsedRadius = radiusInput.trim().toIntOrNull()
                            val parsedDwell = dwellInput.trim().toIntOrNull()
                            val parsedAcc = accuracyInput.trim().toIntOrNull()

                            if (parsedRadius == null || parsedRadius <= 0 ||
                                parsedDwell == null || parsedDwell < 0 ||
                                parsedAcc == null || parsedAcc <= 0
                            ) {
                                feedbackMessage = "围栏参数无效：请填写正整数"
                                return@OutlinedButton
                            }

                            val convertedWgs = if (parsedLat != null && parsedLng != null) {
                                if (parsedLat !in -90.0..90.0 || parsedLng !in -180.0..180.0) {
                                    feedbackMessage = "经纬度超出合法范围"
                                    return@OutlinedButton
                                }
                                CoordTransform.toWgs84(parsedLat, parsedLng, selectedCoordSystem)
                            } else {
                                null
                            }

                            scope.launch {
                                val updated = settings.copy(
                                    schoolLat = convertedWgs?.lat ?: settings.schoolLat,
                                    schoolLng = convertedWgs?.lng ?: settings.schoolLng,
                                    fenceRadiusM = parsedRadius,
                                    dwellSeconds = parsedDwell,
                                    minAccuracyM = parsedAcc,
                                )
                                repository.saveSettings(updated)
                                evaluator.reset()
                                feedbackMessage = if (convertedWgs != null) {
                                    "已保存（${selectedCoordSystem.label} -> WGS-84: ${formatCoord(convertedWgs.lat)}, ${formatCoord(convertedWgs.lng)}）"
                                } else {
                                    "已更新围栏参数（半径 ${parsedRadius}m / 停留 ${parsedDwell}s / 精度 ${parsedAcc}m）"
                                }
                            }
                        },
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("保存坐标与围栏参数")
                    }

                    if (feedbackMessage != null) {
                        Text(
                            text = feedbackMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = BabyColors.Primary,
                        )
                    }
                }
            }
        }

        // 4. 最近 15 条采样日志区
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionHeader("定位采样日志（最近 ${logs.size}/15 条）")
                OutlinedButton(
                    onClick = { logs.clear() },
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                ) {
                    Text("清空")
                }
            }
            CleanCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (logs.isEmpty()) {
                        Text(
                            text = "暂无采样记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = BabyColors.TextSecondary,
                        )
                    } else {
                        logs.forEachIndexed { idx, entry ->
                            if (idx > 0) HairlineDivider()
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Text(
                                    text = "${entry.timeText} | ${entry.provider} | ±${entry.accuracyM.toInt()}m | " +
                                        "${entry.distanceM?.let { "${it.toInt()}m" } ?: "--"} | ${entry.state.label}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFeatureSettings = "tnum",
                                    ),
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    text = entry.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BabyColors.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun DebugStatePill(state: GeofenceState) {
    val (textColor, bgColor) = when (state) {
        GeofenceState.TRIGGERED -> BabyColors.Primary to BabyColors.PrimarySoft
        GeofenceState.IN_FENCE_DWELLING -> BabyColors.Primary to BabyColors.PrimarySoft
        GeofenceState.IN_FENCE_OUTSIDE_WINDOW -> BabyColors.TextSecondary to BabyColors.NeutralPillBg
        GeofenceState.LOW_ACCURACY -> BabyColors.Warning to BabyColors.WarningSoft
        GeofenceState.OUTSIDE -> BabyColors.TextSecondary to BabyColors.NeutralPillBg
        GeofenceState.UNCONFIGURED -> BabyColors.Danger to BabyColors.DangerSoft
        GeofenceState.IDLE -> BabyColors.TextSecondary to BabyColors.NeutralPillBg
    }
    StatusPill(
        text = state.label,
        textColor = textColor,
        bgColor = bgColor,
    )
}

@Composable
private fun MetricBlock(title: String, value: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = BabyColors.TextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun onOff(enabled: Boolean): String = if (enabled) "开" else "关"

private fun formatCoord(value: Double): String = String.format(Locale.US, "%.6f", value)
