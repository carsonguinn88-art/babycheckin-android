package com.babycheckin.app.ui.stats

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.CheckinEngine
import com.babycheckin.app.domain.CheckinRequest
import com.babycheckin.app.domain.CheckinResult
import com.babycheckin.app.domain.StatsEngine
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.StatusPill
import com.babycheckin.app.ui.today.CheckinBackfillDialog
import com.babycheckin.app.ui.today.CheckinEditDialog
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun StatsScreen(
    repository: CheckinRepository,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val checkinEngine = remember(repository) { CheckinEngine(repository) }

    var currentMonth by remember { mutableStateOf(YearMonth.now(TimeUtil.DEFAULT_ZONE)) }
    val monthKey = currentMonth.toString()

    val settings by repository.observeSettings().collectAsState(initial = AppSettingsEntity())
    val monthRecords by repository.observeByMonth(monthKey).collectAsState(initial = emptyList())

    val stats = remember(monthRecords, settings.lateThreshold) {
        StatsEngine.computeMonthlyStats(monthRecords, settings.lateThreshold)
    }

    val groupedByDate = remember(monthRecords) {
        monthRecords
            .groupBy { it.localDate }
            .entries
            .sortedByDescending { it.key }
    }

    var backfillTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var editingRecord by remember { mutableStateOf<CheckinEntity?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(BabyColors.SurfaceBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
    ) {
        // 1. 顶部栏：居中极简月份切换 + 右侧轻量 + 补录胶囊
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "‹",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BabyColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { currentMonth = currentMonth.minusMonths(1) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Text(
                    text = "${currentMonth.year}年${currentMonth.monthValue}月",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontFeatureSettings = "tnum",
                    ),
                )
                Text(
                    text = "›",
                    style = MaterialTheme.typography.headlineSmall,
                    color = BabyColors.TextSecondary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { currentMonth = currentMonth.plusMonths(1) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }

            StatusPill(
                text = "+ 补录",
                textColor = BabyColors.Primary,
                bgColor = BabyColors.PrimarySoft,
                modifier = Modifier.align(Alignment.CenterEnd),
                onClick = {
                    val today = TimeUtil.localDateOf(System.currentTimeMillis())
                    val initialDate = if (today.startsWith(monthKey)) today else "$monthKey-01"
                    backfillTarget = initialDate to CheckinEntity.KIND_ARRIVE
                },
            )
        }

        // 2. 月度汇总卡（单卡收敛）
        CleanCard {
            Row(modifier = Modifier.fillMaxWidth()) {
                PrimaryMetricCell(
                    value = "${stats.completeDays} 天",
                    label = "完整天数",
                    valueColor = BabyColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                PrimaryMetricCell(
                    value = "${stats.lateCount} 次",
                    label = "迟到次数",
                    valueColor = if (stats.lateCount > 0) BabyColors.Warning else BabyColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                PrimaryMetricCell(
                    value = stats.avgArriveHm ?: "--",
                    label = "平均到校",
                    valueColor = BabyColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HairlineDivider()
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "平均离校 ${stats.avgLeaveHm ?: "--"}  ·  平均在园 ${formatDuration(stats.avgSchoolMinutes)}  ·  缺卡 ${stats.missingDates.size} 天",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = BabyColors.TextSecondary,
            )
        }

        // 3. 每日明细（紧凑时间轴列表合并单卡）
        if (groupedByDate.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "本月暂无打卡记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BabyColors.TextSecondary,
                )
            }
        } else {
            val thresholdMins = TimeUtil.hmToMinutes(settings.lateThreshold)
            CleanCard(paddingHorizontal = false) {
                groupedByDate.forEachIndexed { idx, (dateStr, dayList) ->
                    if (idx > 0) {
                        HairlineDivider(
                            modifier = Modifier.padding(horizontal = AppDimens.CardPadding),
                        )
                    }
                    val arrive = dayList.firstOrNull { it.kind == CheckinEntity.KIND_ARRIVE }
                    val leave = dayList.firstOrNull { it.kind == CheckinEntity.KIND_LEAVE }
                    val arriveLate = arrive != null &&
                        TimeUtil.hmToMinutes(arrive.localTime) > thresholdMins
                    val notes = listOfNotNull(arrive?.note, leave?.note)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when {
                                    arrive != null -> editingRecord = arrive
                                    leave != null -> editingRecord = leave
                                }
                            }
                            .padding(horizontal = AppDimens.CardPadding, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = formatMonthDay(dateStr),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.Medium,
                                        fontFeatureSettings = "tnum",
                                    ),
                                )
                                Text(
                                    text = weekdayLabel(dateStr),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BabyColors.TextSecondary,
                                )
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = arrive?.localTime ?: "--:--",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = when {
                                        arrive == null -> BabyColors.TextSecondary.copy(alpha = 0.45f)
                                        arriveLate -> BabyColors.Warning
                                        else -> BabyColors.TextPrimary
                                    },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (arrive != null) {
                                                editingRecord = arrive
                                            } else {
                                                backfillTarget = dateStr to CheckinEntity.KIND_ARRIVE
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )

                                Text(
                                    text = "→",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BabyColors.TextSecondary,
                                )

                                Text(
                                    text = leave?.localTime ?: "--:--",
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (leave == null) {
                                        BabyColors.TextSecondary.copy(alpha = 0.45f)
                                    } else {
                                        BabyColors.TextPrimary
                                    },
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            if (leave != null) {
                                                editingRecord = leave
                                            } else {
                                                backfillTarget = dateStr to CheckinEntity.KIND_LEAVE
                                            }
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }

                        if (notes.isNotEmpty()) {
                            Text(
                                text = notes.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall,
                                color = BabyColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    backfillTarget?.let { (dateStr, defaultKind) ->
        CheckinBackfillDialog(
            initialDate = dateStr,
            initialKind = defaultKind,
            onDismiss = { backfillTarget = null },
            onSubmit = { occurredMillis, kind, note ->
                backfillTarget = null
                scope.launch {
                    val res = checkinEngine.recordCheckin(
                        CheckinRequest(
                            kind = kind,
                            occurredAtMillis = occurredMillis,
                            source = CheckinEntity.SOURCE_MANUAL,
                            note = note,
                            bypassWindow = true,
                        ),
                        settings,
                    )
                    when (res) {
                        is CheckinResult.Success -> {
                            onShowMessage(
                                if (res.created) {
                                    "已补录 ${res.checkin.localDate} ${res.checkin.localTime}"
                                } else {
                                    "${res.checkin.localDate} 已有同类型记录（${res.checkin.localTime}）"
                                },
                            )
                            MonitorScheduler.syncSchedule(context, settings, repository)
                        }
                        is CheckinResult.OutsideWindow -> onShowMessage("时段校验异常")
                        is CheckinResult.InvalidInput -> onShowMessage(res.reason)
                    }
                }
            },
        )
    }

    editingRecord?.let { rec ->
        CheckinEditDialog(
            record = rec,
            onDismiss = { editingRecord = null },
            onSave = { updated ->
                scope.launch {
                    repository.updateCheckin(updated)
                    editingRecord = null
                    onShowMessage("已更新 ${updated.localDate} 为 ${updated.localTime}")
                }
            },
            onDelete = { id ->
                scope.launch {
                    repository.deleteCheckin(id)
                    editingRecord = null
                    onShowMessage("已删除记录")
                    MonitorScheduler.syncSchedule(context, settings, repository)
                }
            },
        )
    }
}

@Composable
private fun PrimaryMetricCell(
    value: String,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = BabyColors.TextSecondary,
        )
    }
}

private fun formatDuration(minutes: Int): String {
    if (minutes <= 0) return "--"
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h${m}m" else "${m}m"
}

private fun formatMonthDay(localDateStr: String): String {
    return if (localDateStr.length >= 10) localDateStr.substring(5, 10) else localDateStr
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
