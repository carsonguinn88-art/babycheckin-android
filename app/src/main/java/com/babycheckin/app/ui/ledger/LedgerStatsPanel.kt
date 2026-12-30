package com.babycheckin.app.ui.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.db.TxnEntity
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private data class YearMonthKey(
    val year: Int,
    val month: Int, // 1..12
) {
    fun label(): String = String.format(Locale.US, "%04d-%02d", year, month)

    fun shortLabel(): String = String.format(Locale.US, "%02d月", month)

    fun plusMonths(delta: Int): YearMonthKey {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, delta)
        }
        return YearMonthKey(
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
        )
    }

    fun startMillis(): Long = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month - 1)
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun endMillis(): Long = plusMonths(1).startMillis()

    companion object {
        fun current(): YearMonthKey {
            val cal = Calendar.getInstance()
            return YearMonthKey(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
            )
        }

        fun fromMillis(millis: Long): YearMonthKey {
            val cal = Calendar.getInstance().apply { timeInMillis = millis }
            return YearMonthKey(
                year = cal.get(Calendar.YEAR),
                month = cal.get(Calendar.MONTH) + 1,
            )
        }
    }
}

private data class BreakdownItem(
    val label: String,
    val amountCents: Long,
    val count: Int,
)

private data class MonthTrendItem(
    val ym: YearMonthKey,
    val expenseCents: Long,
    val incomeCents: Long,
)

@Composable
fun LedgerStatsPanel(db: AppDatabase) {
    val settings by db.appSettingsDao().observe().collectAsState(initial = null)
    val spaces by db.spaceDao().observeAll().collectAsState(initial = emptyList())

    val defaultSpaceId = settings?.activeSpaceId?.ifBlank { "family" } ?: "family"
    var selectedSpaceId by remember(defaultSpaceId) { mutableStateOf(defaultSpaceId) }
    var selectedMonth by remember { mutableStateOf(YearMonthKey.current()) }
    var categoryType by remember { mutableStateOf("expense") }

    val personalSpace = remember(spaces) {
        spaces.firstOrNull { it.kind != "family" && it.id != "family" }
    }
    val personalSpaceId = personalSpace?.id ?: "personal"
    val isFamilySpace = selectedSpaceId == "family"

    val sixMonthsAgo = remember(selectedMonth) { selectedMonth.plusMonths(-5) }
    val rangeStartMillis = remember(sixMonthsAgo) { sixMonthsAgo.startMillis() }
    val rangeEndMillis = remember(selectedMonth) { selectedMonth.endMillis() }

    val rawTxns by remember(selectedSpaceId, rangeStartMillis, rangeEndMillis) {
        db.txnDao().observeBySpaceAndRange(
            spaceId = selectedSpaceId,
            startMillis = rangeStartMillis,
            endMillis = rangeEndMillis,
        )
    }.collectAsState(initial = emptyList())

    // ADR-14: 严格按 channelInStats == true && deletedAtMillis == null 口径统计
    val validTxns = remember(rawTxns) {
        rawTxns.filter { it.channelInStats && it.deletedAtMillis == null }
    }

    val monthStartMillis = remember(selectedMonth) { selectedMonth.startMillis() }
    val monthTxns = remember(validTxns, monthStartMillis, rangeEndMillis) {
        validTxns.filter { it.occurredAtMillis in monthStartMillis until rangeEndMillis }
    }

    val monthExpenseCents = remember(monthTxns) {
        monthTxns.filter { it.type == "expense" }.sumOf { it.amountCents }
    }
    val monthIncomeCents = remember(monthTxns) {
        monthTxns.filter { it.type == "income" }.sumOf { it.amountCents }
    }
    val monthBalanceCents = monthIncomeCents - monthExpenseCents

    val categoryBreakdown = remember(monthTxns, categoryType) {
        monthTxns
            .filter { it.type == categoryType }
            .groupBy { it.categoryName.ifBlank { "未分类" } }
            .map { (name, list) ->
                BreakdownItem(
                    label = name,
                    amountCents = list.sumOf { it.amountCents },
                    count = list.size,
                )
            }
            .sortedByDescending { it.amountCents }
    }

    val trendMonths = remember(validTxns, sixMonthsAgo) {
        val grouped = validTxns.groupBy { YearMonthKey.fromMillis(it.occurredAtMillis) }
        (0..5).map { offset ->
            val ym = sixMonthsAgo.plusMonths(offset)
            val list = grouped[ym].orEmpty()
            MonthTrendItem(
                ym = ym,
                expenseCents = list.filter { it.type == "expense" }.sumOf { it.amountCents },
                incomeCents = list.filter { it.type == "income" }.sumOf { it.amountCents },
            )
        }
    }

    val memberBreakdown = remember(monthTxns) {
        monthTxns
            .filter { it.type == "expense" }
            .groupBy { it.memberName.ifBlank { "成员" } }
            .map { (name, list) ->
                BreakdownItem(
                    label = name,
                    amountCents = list.sumOf { it.amountCents },
                    count = list.size,
                )
            }
            .sortedByDescending { it.amountCents }
    }

    val channelBreakdown = remember(monthTxns) {
        monthTxns
            .filter { it.type == "expense" }
            .groupBy { it.channelName.ifBlank { it.channelCode.ifBlank { "其他" } } }
            .map { (name, list) ->
                BreakdownItem(
                    label = name,
                    amountCents = list.sumOf { it.amountCents },
                    count = list.size,
                )
            }
            .sortedByDescending { it.amountCents }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppDimens.ScreenHorizontalPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
    ) {
        // 空间与月份切换栏
        CleanCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(AppDimens.PillCorner))
                        .background(BabyColors.NeutralPillBg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SpacePill(
                        label = "家庭共享",
                        selected = isFamilySpace,
                        onClick = { selectedSpaceId = "family" },
                    )
                    SpacePill(
                        label = "个人私有",
                        selected = !isFamilySpace,
                        onClick = { selectedSpaceId = personalSpaceId },
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MonthNavButton(
                        text = "‹",
                        onClick = { selectedMonth = selectedMonth.plusMonths(-1) },
                    )
                    Text(
                        text = selectedMonth.label(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    MonthNavButton(
                        text = "›",
                        onClick = { selectedMonth = selectedMonth.plusMonths(1) },
                    )
                }
            }
        }

        // 1. 月度总览卡
        CleanCard {
            Text(
                text = "月度总览",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (monthTxns.isEmpty()) {
                Text(
                    text = "本月暂无计入统计的有效流水",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BabyColors.TextSecondary,
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    OverviewMetric(
                        label = "支出",
                        value = "¥${formatCents(monthExpenseCents)}",
                        valueColor = BabyColors.TextPrimary,
                    )
                    OverviewMetric(
                        label = "收入",
                        value = "¥${formatCents(monthIncomeCents)}",
                        valueColor = BabyColors.Primary,
                    )
                    OverviewMetric(
                        label = "结余",
                        value = "${if (monthBalanceCents < 0) "-" else ""}¥${formatCents(kotlin.math.abs(monthBalanceCents))}",
                        valueColor = if (monthBalanceCents < 0) BabyColors.Danger else BabyColors.Primary,
                    )
                    OverviewMetric(
                        label = "有效笔数",
                        value = "${monthTxns.size} 笔",
                        valueColor = BabyColors.TextPrimary,
                    )
                }
            }
        }

        // 2. 类别占比卡
        CleanCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "类别占比",
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(AppDimens.PillCorner))
                        .background(BabyColors.NeutralPillBg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SpacePill(
                        label = "支出",
                        selected = categoryType == "expense",
                        onClick = { categoryType = "expense" },
                    )
                    SpacePill(
                        label = "收入",
                        selected = categoryType == "income",
                        onClick = { categoryType = "income" },
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            if (categoryBreakdown.isEmpty()) {
                Text(
                    text = if (categoryType == "expense") "本月暂无支出记录" else "本月暂无收入记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BabyColors.TextSecondary,
                )
            } else {
                val totalCents = categoryBreakdown.sumOf { it.amountCents }.coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    categoryBreakdown.forEach { item ->
                        val ratio = (item.amountCents.toFloat() / totalCents.toFloat()).coerceIn(0f, 1f)
                        val percent = (ratio * 100f).roundToInt()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "¥${formatCents(item.amountCents)} · $percent%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BabyColors.TextPrimary,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(AppDimens.PillCorner))
                                    .background(BabyColors.NeutralPillBg),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(AppDimens.PillCorner))
                                        .background(BabyColors.Primary),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. 近 6 个月趋势卡
        CleanCard {
            Text(
                text = "近 6 个月趋势",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LegendDot(color = BabyColors.Primary, label = "支出")
                LegendDot(color = BabyColors.Warning, label = "收入")
            }
            Spacer(modifier = Modifier.height(12.dp))

            val maxCents = remember(trendMonths) {
                trendMonths.maxOfOrNull { max(it.expenseCents, it.incomeCents) }?.coerceAtLeast(1L) ?: 1L
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                trendMonths.forEach { item ->
                    val expenseRatio = (item.expenseCents.toFloat() / maxCents.toFloat()).coerceIn(0f, 1f)
                    val incomeRatio = (item.incomeCents.toFloat() / maxCents.toFloat()).coerceIn(0f, 1f)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = item.ym.shortLabel(),
                                style = MaterialTheme.typography.bodySmall,
                                color = BabyColors.TextPrimary,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "支 ¥${formatCents(item.expenseCents)} / 收 ¥${formatCents(item.incomeCents)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = BabyColors.TextSecondary,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(AppDimens.PillCorner))
                                    .background(BabyColors.NeutralPillBg),
                            ) {
                                if (item.expenseCents > 0L) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(expenseRatio.coerceAtLeast(0.03f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(AppDimens.PillCorner))
                                            .background(BabyColors.Primary),
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(AppDimens.PillCorner))
                                    .background(BabyColors.NeutralPillBg),
                            ) {
                                if (item.incomeCents > 0L) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(incomeRatio.coerceAtLeast(0.03f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(AppDimens.PillCorner))
                                            .background(BabyColors.Warning),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. 成员与渠道拆分卡
        CleanCard {
            Text(
                text = "成员与渠道拆分",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(modifier = Modifier.height(10.dp))
            if (monthTxns.isEmpty()) {
                Text(
                    text = "本月暂无支出拆分数据",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BabyColors.TextSecondary,
                )
            } else {
                if (isFamilySpace) {
                    Text(
                        text = "按成员（支出）",
                        style = MaterialTheme.typography.bodySmall,
                        color = BabyColors.TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    BreakdownList(items = memberBreakdown)
                    Spacer(modifier = Modifier.height(12.dp))
                    HairlineDivider()
                    Spacer(modifier = Modifier.height(12.dp))
                }
                Text(
                    text = "按渠道（仅计入统计渠道）",
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.TextSecondary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                BreakdownList(items = channelBreakdown)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun SpacePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(AppDimens.PillCorner))
            .background(if (selected) BabyColors.CardBg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) BabyColors.Primary else BabyColors.TextSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
        )
    }
}

@Composable
private fun MonthNavButton(
    text: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(AppDimens.PillCorner))
            .background(BabyColors.NeutralPillBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = BabyColors.TextPrimary,
        )
    }
}

@Composable
private fun OverviewMetric(
    label: String,
    value: String,
    valueColor: Color,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = BabyColors.TextSecondary,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = valueColor,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun LegendDot(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .width(8.dp)
                .height(8.dp)
                .clip(RoundedCornerShape(AppDimens.PillCorner))
                .background(color),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = BabyColors.TextSecondary,
        )
    }
}

@Composable
private fun BreakdownList(items: List<BreakdownItem>) {
    if (items.isEmpty()) {
        Text(
            text = "暂无支出记录",
            style = MaterialTheme.typography.bodySmall,
            color = BabyColors.TextSecondary,
        )
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${item.label}（${item.count}笔）",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BabyColors.TextPrimary,
                )
                Text(
                    text = "¥${formatCents(item.amountCents)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BabyColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

private fun formatCents(cents: Long): String =
    String.format(Locale.US, "%.2f", cents / 100.0)
