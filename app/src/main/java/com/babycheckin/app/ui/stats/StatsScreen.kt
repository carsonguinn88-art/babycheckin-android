package com.babycheckin.app.ui.stats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.data.repository.CheckinRepository
import com.babycheckin.app.domain.CheckinEngine
import com.babycheckin.app.domain.CheckinRequest
import com.babycheckin.app.domain.CheckinResult
import com.babycheckin.app.domain.StatsEngine
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.service.MonitorScheduler
import com.babycheckin.app.ui.today.CheckinBackfillDialog
import com.babycheckin.app.ui.today.CheckinEditDialog
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun StatsScreen(
    repository: CheckinRepository,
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

    var showBackfillDialog by remember { mutableStateOf(false) }
    var editingRecord by remember { mutableStateOf<CheckinEntity?>(null) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部标题与补录按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "月度统计与补录",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Button(onClick = { showBackfillDialog = true }) {
                Text("+ 补录打卡")
            }
        }

        // 月份切换器
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = { currentMonth = currentMonth.minusMonths(1) }) {
                Text("<")
            }
            Text(
                text = "${currentMonth.year}年${currentMonth.monthValue}月",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            OutlinedButton(onClick = { currentMonth = currentMonth.plusMonths(1) }) {
                Text(">")
            }
        }

        // 汇总卡片
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    StatCell("完整打卡", "${stats.completeDays} 天", Modifier.weight(1f))
                    StatCell("迟到次数", "${stats.lateCount} 次", Modifier.weight(1f))
                    StatCell("缺卡天数", "${stats.missingDates.size} 天", Modifier.weight(1f))
                }
                HorizontalDivider()
                Row(modifier = Modifier.fillMaxWidth()) {
                    StatCell("平均到校", stats.avgArriveHm ?: "--", Modifier.weight(1f))
                    StatCell("平均离校", stats.avgLeaveHm ?: "--", Modifier.weight(1f))
                    StatCell("平均在园", formatDuration(stats.avgSchoolMinutes), Modifier.weight(1f))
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

        Text(
            text = "每日明细（共 ${groupedByDate.size} 天有记录）",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )

        if (groupedByDate.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "本月暂无打卡记录，点击右上角「+ 补录打卡」可补填历史记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            val thresholdMins = TimeUtil.hmToMinutes(settings.lateThreshold)
            groupedByDate.forEach { (dateStr, dayList) ->
                val arrive = dayList.firstOrNull { it.kind == CheckinEntity.KIND_ARRIVE }
                val leave = dayList.firstOrNull { it.kind == CheckinEntity.KIND_LEAVE }
                val arriveLate = arrive != null && TimeUtil.hmToMinutes(arrive.localTime) > thresholdMins
                val durationMin = if (arrive != null && leave != null) {
                    val gap = TimeUtil.hmToMinutes(leave.localTime) - TimeUtil.hmToMinutes(arrive.localTime)
                    gap.takeIf { it > 0 }
                } else {
                    null
                }
                val isIncomplete = (arrive == null) xor (leave == null)

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "$dateStr ${weekdayLabel(dateStr)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = when {
                                    isIncomplete -> "缺卡"
                                    durationMin != null -> "在园 ${formatDuration(durationMin)}"
                                    else -> "完整"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isIncomplete) Color(0xFFEF6C00) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .let { m -> if (arrive != null) m.clickable { editingRecord = arrive } else m },
                            ) {
                                Text(
                                    text = "上学到校",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = when {
                                        arrive == null -> "缺上学卡"
                                        arriveLate -> "${arrive.localTime} (迟到)"
                                        else -> arrive.localTime
                                    },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        arrive == null -> Color(0xFFEF6C00)
                                        arriveLate -> Color(0xFFD84315)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .let { m -> if (leave != null) m.clickable { editingRecord = leave } else m },
                            ) {
                                Text(
                                    text = "放学离校",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = leave?.localTime ?: "缺放学卡",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (leave == null) Color(0xFFEF6C00) else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        val notes = listOfNotNull(
                            arrive?.note?.let { "上学: $it" },
                            leave?.note?.let { "放学: $it" },
                        )
                        if (notes.isNotEmpty()) {
                            Text(
                                text = notes.joinToString(" | "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }

    if (showBackfillDialog) {
        val defaultDate = TimeUtil.localDateOf(System.currentTimeMillis())
        CheckinBackfillDialog(
            initialDate = defaultDate,
            onDismiss = { showBackfillDialog = false },
            onSubmit = { occurredMillis, kind, note ->
                showBackfillDialog = false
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
                            feedbackMessage = if (res.created) {
                                "补录成功：${res.checkin.localDate} ${res.checkin.localTime}"
                            } else {
                                "${res.checkin.localDate} 已有同类型记录（${res.checkin.localTime}，未覆盖）"
                            }
                            MonitorScheduler.syncSchedule(context, settings, repository)
                        }
                        is CheckinResult.OutsideWindow -> {
                            feedbackMessage = "未预期的时段拦截"
                        }
                        is CheckinResult.InvalidInput -> {
                            feedbackMessage = res.reason
                        }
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
                    feedbackMessage = "已更新 ${updated.localDate} 记录为 ${updated.localTime}"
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
}

@Composable
private fun StatCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun formatDuration(minutes: Int): String {
    if (minutes <= 0) return "0m"
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "${h}h ${m}m" else "${m}m"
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
