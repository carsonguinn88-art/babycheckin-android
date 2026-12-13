package com.babycheckin.app.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.CheckinEngine
import com.babycheckin.app.domain.CheckinRequest
import com.babycheckin.app.domain.CheckinResult
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.service.CheckinMonitorService
import com.babycheckin.app.service.MonitorScheduler
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun TodayScreen(
    repository: CheckinRepository,
    onNavigateToPermissionGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val checkinEngine = remember(repository) { CheckinEngine(repository) }

    var todayDate by remember { mutableStateOf(TimeUtil.localDateOf(System.currentTimeMillis())) }
    val lifecycleOwner = context as? LifecycleOwner
    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner != null) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    todayDate = TimeUtil.localDateOf(System.currentTimeMillis())
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        } else {
            onDispose { }
        }
    }

    val settings by repository.observeSettings().collectAsState(initial = AppSettingsEntity())
    val todayRecords by repository.observeByDate(todayDate).collectAsState(initial = emptyList())
    val serviceStatus by CheckinMonitorService.status.collectAsState()
    val wakeInfo by MonitorScheduler.wakeInfo.collectAsState()

    val todayStatus = remember(todayDate, todayRecords, settings) {
        checkinEngine.evaluateTodayStatus(todayDate, todayRecords, settings)
    }

    var editingRecord by remember { mutableStateOf<CheckinEntity?>(null) }
    var outsideWindowConfirm by remember { mutableStateOf<CheckinResult.OutsideWindow?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. 宝宝与日期头部卡片
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${settings.childEmoji} ${settings.childName}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "$todayDate ${weekdayLabel(todayDate)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Text(
                    text = "学校：${settings.schoolName} · 迟到线 ${settings.lateThreshold}",
                    style = MaterialTheme.typography.bodySmall,
                )

                // 后台监测状态小条（可点击跳转后台与权限页）
                val monitorSummary = if (serviceStatus.isRunning) {
                    val snap = serviceStatus.latestSnapshot
                    val dist = snap?.distanceM?.let { "距学校 ${it.toInt()}m" } ?: "定位中"
                    val dwell = snap?.let { "停留 ${it.elapsedDwellSeconds}/${it.targetDwellSeconds}s" } ?: ""
                    "● 正在后台监测 · $dist $dwell".trim()
                } else {
                    val wakeText = wakeInfo.triggerAtMillis?.let { millis ->
                        val fmt = Instant.ofEpochMilli(millis)
                            .atZone(TimeUtil.DEFAULT_ZONE)
                            .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                        val kindLabel = if (wakeInfo.kind == CheckinEntity.KIND_ARRIVE) "上学" else "放学"
                        "下次唤醒 $fmt ($kindLabel)"
                    } ?: wakeInfo.note
                    "○ 后台监测空闲 · $wakeText"
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(8.dp),
                        )
                        .clickable { onNavigateToPermissionGuide() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "$monitorSummary  ›",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        // 2. 上学 / 放学双状态卡片
        CheckinKindCard(
            title = "上学到校",
            windowText = "${settings.arriveStart}–${settings.arriveEnd}",
            record = todayStatus.arrive,
            isLate = todayStatus.isLate,
            onClickRecord = { editingRecord = it },
        )

        CheckinKindCard(
            title = "放学离校",
            windowText = "${settings.leaveStart}–${settings.leaveEnd}",
            record = todayStatus.leave,
            isLate = false,
            onClickRecord = { editingRecord = it },
        )

        // 3. 手动打卡操作区
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val res = checkinEngine.recordCheckin(
                            CheckinRequest(
                                kind = CheckinEntity.KIND_ARRIVE,
                                occurredAtMillis = now,
                                source = CheckinEntity.SOURCE_MANUAL,
                                bypassWindow = false,
                            ),
                            settings,
                        )
                        when (res) {
                            is CheckinResult.Success -> {
                                feedbackMessage = if (res.created) {
                                    "上学打卡成功：${res.checkin.localTime}"
                                } else {
                                    "今日已打过上学卡（${res.checkin.localTime}）"
                                }
                                MonitorScheduler.syncSchedule(context, settings, repository, now)
                            }
                            is CheckinResult.OutsideWindow -> outsideWindowConfirm = res
                            is CheckinResult.InvalidInput -> feedbackMessage = res.reason
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(if (todayStatus.arrive == null) "手动上学打卡" else "已打上学卡")
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val now = System.currentTimeMillis()
                        val res = checkinEngine.recordCheckin(
                            CheckinRequest(
                                kind = CheckinEntity.KIND_LEAVE,
                                occurredAtMillis = now,
                                source = CheckinEntity.SOURCE_MANUAL,
                                bypassWindow = false,
                            ),
                            settings,
                        )
                        when (res) {
                            is CheckinResult.Success -> {
                                feedbackMessage = if (res.created) {
                                    "放学打卡成功：${res.checkin.localTime}"
                                } else {
                                    "今日已打过放学卡（${res.checkin.localTime}）"
                                }
                                MonitorScheduler.syncSchedule(context, settings, repository, now)
                            }
                            is CheckinResult.OutsideWindow -> outsideWindowConfirm = res
                            is CheckinResult.InvalidInput -> feedbackMessage = res.reason
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(if (todayStatus.leave == null) "手动放学打卡" else "已打放学卡")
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

    editingRecord?.let { rec ->
        CheckinEditDialog(
            record = rec,
            onDismiss = { editingRecord = null },
            onSave = { updated ->
                scope.launch {
                    repository.updateCheckin(updated)
                    editingRecord = null
                    feedbackMessage = "已更新记录：${updated.localTime}"
                }
            },
            onDelete = { id ->
                scope.launch {
                    repository.deleteCheckin(id)
                    editingRecord = null
                    feedbackMessage = "已删除记录"
                    MonitorScheduler.syncSchedule(context, settings, repository)
                }
            },
        )
    }

    outsideWindowConfirm?.let { outside ->
        val kindName = if (outside.kind == CheckinEntity.KIND_ARRIVE) "上学" else "放学"
        AlertDialog(
            onDismissRequest = { outsideWindowConfirm = null },
            title = { Text("当前不在${kindName}时段") },
            text = {
                Text(
                    "当前时间 ${outside.localTime} 不在${kindName}打卡时段（${outside.windowStart}–${outside.windowEnd}）内。是否仍要立即补录今日${kindName}打卡？",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        outsideWindowConfirm = null
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val res = checkinEngine.recordCheckin(
                                CheckinRequest(
                                    kind = outside.kind,
                                    occurredAtMillis = now,
                                    source = CheckinEntity.SOURCE_MANUAL,
                                    note = "时段外手动补录",
                                    bypassWindow = true,
                                ),
                                settings,
                            )
                            if (res is CheckinResult.Success) {
                                feedbackMessage = if (res.created) {
                                    "已补录${kindName}打卡：${res.checkin.localTime}"
                                } else {
                                    "今日已有${kindName}记录（${res.checkin.localTime}）"
                                }
                                MonitorScheduler.syncSchedule(context, settings, repository, now)
                            }
                        }
                    },
                ) {
                    Text("确认补录")
                }
            },
            dismissButton = {
                TextButton(onClick = { outsideWindowConfirm = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun CheckinKindCard(
    title: String,
    windowText: String,
    record: CheckinEntity?,
    isLate: Boolean,
    onClickRecord: (CheckinEntity) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .let { base ->
                if (record != null) base.clickable { onClickRecord(record) } else base
            },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "时段 $windowText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (record == null) {
                Text(
                    text = "尚未打卡",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = record.localTime,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (record.kind == CheckinEntity.KIND_ARRIVE) {
                            BadgeTag(
                                text = if (isLate) "迟到" else "准时",
                                bg = if (isLate) Color(0xFFD84315) else Color(0xFF2E7D32),
                            )
                        }
                        BadgeTag(
                            text = if (record.source == CheckinEntity.SOURCE_AUTO) "自动围栏" else "手动",
                            bg = Color(0xFF546E7A),
                        )
                    }
                }
                if (!record.note.isNullOrBlank()) {
                    Text(
                        text = "备注：${record.note}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "点击卡片可修改时间、备注或删除",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun BadgeTag(text: String, bg: Color) {
    Box(
        modifier = Modifier
            .background(color = bg, shape = RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun weekdayLabel(localDateStr: String): String {
    val dow = runCatching { LocalDate.parse(localDateStr).dayOfWeek }.getOrNull() ?: return ""
    return when (dow) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
}
