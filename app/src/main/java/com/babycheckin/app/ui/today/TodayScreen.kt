package com.babycheckin.app.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.StatusPill
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate

@Composable
fun TodayScreen(
    repository: CheckinRepository,
    onNavigateToPermissionGuide: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onShowMessage: (String) -> Unit,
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

    val todayStatus = remember(todayDate, todayRecords, settings) {
        checkinEngine.evaluateTodayStatus(todayDate, todayRecords, settings)
    }

    var editingRecord by remember { mutableStateOf<CheckinEntity?>(null) }
    var outsideWindowConfirm by remember { mutableStateOf<CheckinResult.OutsideWindow?>(null) }

    fun triggerManualCheckin(kind: String) {
        scope.launch {
            val now = System.currentTimeMillis()
            val res = checkinEngine.recordCheckin(
                CheckinRequest(
                    kind = kind,
                    occurredAtMillis = now,
                    source = CheckinEntity.SOURCE_MANUAL,
                    bypassWindow = false,
                ),
                settings,
            )
            val label = if (kind == CheckinEntity.KIND_ARRIVE) "上学" else "放学"
            when (res) {
                is CheckinResult.Success -> {
                    onShowMessage(
                        if (res.created) {
                            "${label}打卡成功 ${res.checkin.localTime}"
                        } else {
                            "今日已打过${label}卡（${res.checkin.localTime}）"
                        },
                    )
                    MonitorScheduler.syncSchedule(context, settings, repository, now)
                }
                is CheckinResult.OutsideWindow -> outsideWindowConfirm = res
                is CheckinResult.InvalidInput -> onShowMessage(res.reason)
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
        // 1. 顶部区：左侧大标题+日期，右侧紧凑状态小胶囊
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${settings.childEmoji} ${settings.childName}",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 24.sp),
                )
                Text(
                    text = formatChineseMonthDay(todayDate),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = BabyColors.TextSecondary,
                )
            }

            StatusPill(
                text = if (serviceStatus.isRunning) "监测中" else "待机中",
                textColor = if (serviceStatus.isRunning) BabyColors.Primary else BabyColors.TextSecondary,
                bgColor = if (serviceStatus.isRunning) BabyColors.PrimarySoft else BabyColors.NeutralPillBg,
                dotColor = if (serviceStatus.isRunning) BabyColors.Primary else BabyColors.TextSecondary,
                onClick = onNavigateToPermissionGuide,
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // 2. 核心双卡：上学到校 & 放学离校
        TodayCheckinCard(
            title = "上学到校",
            windowText = "${settings.arriveStart}–${settings.arriveEnd}",
            record = todayStatus.arrive,
            isLate = todayStatus.isLate,
            onCheckinClick = { triggerManualCheckin(CheckinEntity.KIND_ARRIVE) },
            onCardClick = { rec -> editingRecord = rec },
        )

        TodayCheckinCard(
            title = "放学离校",
            windowText = "${settings.leaveStart}–${settings.leaveEnd}",
            record = todayStatus.leave,
            isLate = false,
            onCheckinClick = { triggerManualCheckin(CheckinEntity.KIND_LEAVE) },
            onCardClick = { rec -> editingRecord = rec },
        )

        // 3. 底部轻提示：仅未设学校坐标时展示
        if (settings.schoolLat == null || settings.schoolLng == null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(AppDimens.ButtonCorner))
                    .background(BabyColors.WarningSoft)
                    .clickable(onClick = onNavigateToSettings)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "尚未设置学校位置，去设置 →",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    color = BabyColors.Warning,
                )
            }
        }
    }

    editingRecord?.let { rec ->
        CheckinEditDialog(
            record = rec,
            onDismiss = { editingRecord = null },
            onSave = { updated ->
                scope.launch {
                    repository.updateCheckin(updated)
                    editingRecord = null
                    onShowMessage("已更新为 ${updated.localTime}")
                }
            },
            onDelete = { id ->
                scope.launch {
                    repository.deleteCheckin(id)
                    editingRecord = null
                    onShowMessage("已删除该条记录")
                    MonitorScheduler.syncSchedule(context, settings, repository)
                }
            },
        )
    }

    outsideWindowConfirm?.let { outside ->
        val kindName = if (outside.kind == CheckinEntity.KIND_ARRIVE) "上学" else "放学"
        AlertDialog(
            onDismissRequest = { outsideWindowConfirm = null },
            containerColor = BabyColors.CardBg,
            shape = RoundedCornerShape(AppDimens.CardCorner),
            title = { Text("当前不在${kindName}时段") },
            text = {
                Text(
                    text = "当前时间 ${outside.localTime} 不在${kindName}打卡时段（${outside.windowStart}–${outside.windowEnd}）内，是否立即补录？",
                    color = BabyColors.TextSecondary,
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
                                onShowMessage(
                                    if (res.created) {
                                        "已补录${kindName}打卡 ${res.checkin.localTime}"
                                    } else {
                                        "今日已有${kindName}记录（${res.checkin.localTime}）"
                                    },
                                )
                                MonitorScheduler.syncSchedule(context, settings, repository, now)
                            }
                        }
                    },
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                ) {
                    Text("确认补录")
                }
            },
            dismissButton = {
                TextButton(onClick = { outsideWindowConfirm = null }) {
                    Text("取消", color = BabyColors.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun TodayCheckinCard(
    title: String,
    windowText: String,
    record: CheckinEntity?,
    isLate: Boolean,
    onCheckinClick: () -> Unit,
    onCardClick: (CheckinEntity) -> Unit,
) {
    CleanCard(
        onClick = if (record != null) {
            { onCardClick(record) }
        } else {
            null
        },
    ) {
        if (record == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = windowText,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFeatureSettings = "tnum",
                        ),
                    )
                }

                Button(
                    onClick = onCheckinClick,
                    shape = RoundedCornerShape(AppDimens.PillCorner),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BabyColors.Primary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = "打卡",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = BabyColors.TextSecondary,
                )
                Text(
                    text = if (record.source == CheckinEntity.SOURCE_AUTO) "自动" else "手动",
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.TextSecondary,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = record.localTime,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 32.sp,
                        lineHeight = 38.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = BabyColors.TextPrimary,
                )

                if (record.kind == CheckinEntity.KIND_ARRIVE) {
                    StatusPill(
                        text = if (isLate) "迟到" else "准时",
                        textColor = if (isLate) BabyColors.Warning else BabyColors.Primary,
                        bgColor = if (isLate) BabyColors.WarningSoft else BabyColors.PrimarySoft,
                    )
                } else {
                    StatusPill(
                        text = "已离校",
                        textColor = BabyColors.Primary,
                        bgColor = BabyColors.PrimarySoft,
                    )
                }
            }

            if (!record.note.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = record.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun formatChineseMonthDay(localDateStr: String): String {
    val date = runCatching { LocalDate.parse(localDateStr) }.getOrNull() ?: return localDateStr
    val weekday = when (date.dayOfWeek) {
        DayOfWeek.MONDAY -> "周一"
        DayOfWeek.TUESDAY -> "周二"
        DayOfWeek.WEDNESDAY -> "周三"
        DayOfWeek.THURSDAY -> "周四"
        DayOfWeek.FRIDAY -> "周五"
        DayOfWeek.SATURDAY -> "周六"
        DayOfWeek.SUNDAY -> "周日"
    }
    return "${date.monthValue}月${date.dayOfMonth}日 $weekday"
}
