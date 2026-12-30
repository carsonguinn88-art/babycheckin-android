package com.babycheckin.app.ui.ledger

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CategoryEntity
import com.babycheckin.app.data.db.ChannelEntity
import com.babycheckin.app.data.db.SpaceEntity
import com.babycheckin.app.data.db.TxnEntity
import com.babycheckin.app.data.sync.SyncEngine
import com.babycheckin.app.data.sync.SyncResult
import com.babycheckin.app.data.sync.UuidV7
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import com.babycheckin.app.ui.theme.CleanCard
import com.babycheckin.app.ui.theme.HairlineDivider
import com.babycheckin.app.ui.theme.StatusPill
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private data class DefaultCategorySeed(
    val name: String,
    val type: String,
    val sort: Int,
)

private val DEFAULT_CATEGORY_SEEDS = listOf(
    DefaultCategorySeed("餐饮", "expense", 1),
    DefaultCategorySeed("育儿", "expense", 2),
    DefaultCategorySeed("日用", "expense", 3),
    DefaultCategorySeed("交通", "expense", 4),
    DefaultCategorySeed("医疗", "expense", 5),
    DefaultCategorySeed("住房", "expense", 6),
    DefaultCategorySeed("工资", "income", 1),
    DefaultCategorySeed("奖金", "income", 2),
    DefaultCategorySeed("其他收入", "income", 3),
)

private val DEFAULT_CHANNELS = listOf(
    ChannelEntity(id = 1, code = "wechat", name = "微信", inStats = true, isDefault = true, sort = 1),
    ChannelEntity(id = 2, code = "alipay", name = "支付宝", inStats = true, isDefault = false, sort = 2),
    ChannelEntity(id = 3, code = "cash", name = "现金", inStats = false, isDefault = false, sort = 3),
)

private val FALLBACK_SPACES = listOf(
    SpaceEntity(id = "family", kind = "family", name = "家庭共享"),
    SpaceEntity(id = "personal", kind = "personal", name = "个人私有"),
)

@Composable
fun LedgerScreen(
    db: AppDatabase,
    syncEngine: SyncEngine,
    onShowMessage: (String) -> Unit,
    onOpenCloudSync: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by db.appSettingsDao().observe().collectAsState(initial = null)
    val dbSpaces by db.spaceDao().observeAll().collectAsState(initial = emptyList())
    val pendingCount by db.syncDao().observePendingCount().collectAsState(initial = 0)
    val dbChannels by db.channelDao().observeAll().collectAsState(initial = emptyList())

    val spaces = remember(dbSpaces) {
        if (dbSpaces.isNotEmpty()) dbSpaces else FALLBACK_SPACES
    }
    val activeSpaceId = remember(settings, spaces) {
        val current = settings?.activeSpaceId?.trim().orEmpty()
        if (current.isNotEmpty() && spaces.any { it.id == current }) current else spaces.first().id
    }
    val channels = remember(dbChannels) {
        if (dbChannels.isNotEmpty()) dbChannels else DEFAULT_CHANNELS
    }

    var monthOffset by remember { mutableIntStateOf(0) }
    val monthRange = remember(monthOffset) { computeMonthRange(monthOffset) }

    val txns by remember(activeSpaceId, monthRange.startMillis, monthRange.endMillis) {
        db.txnDao().observeBySpaceAndRange(
            spaceId = activeSpaceId,
            startMillis = monthRange.startMillis,
            endMillis = monthRange.endMillis,
        )
    }.collectAsState(initial = emptyList())

    val categories by remember(activeSpaceId) {
        db.categoryDao().observeBySpace(activeSpaceId)
    }.collectAsState(initial = emptyList())

    var isSyncing by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingTxn by remember { mutableStateOf<TxnEntity?>(null) }

    val statsSummary = remember(txns) {
        var expenseCents = 0L
        var incomeCents = 0L
        for (txn in txns) {
            if (!txn.channelInStats) continue
            if (txn.type == "income") {
                incomeCents += txn.amountCents
            } else {
                expenseCents += txn.amountCents
            }
        }
        MonthSummary(
            expenseCents = expenseCents,
            incomeCents = incomeCents,
            balanceCents = incomeCents - expenseCents,
        )
    }

    val groupedTxns = remember(txns) {
        txns.groupBy { formatDayHeader(it.occurredAtMillis) }
    }

    fun triggerSync(silentIfNotConfigured: Boolean) {
        if (isSyncing) return
        scope.launch {
            isSyncing = true
            when (val result = syncEngine.syncNow(activeSpaceId)) {
                SyncResult.NotConfigured -> {
                    if (!silentIfNotConfigured) {
                        onOpenCloudSync()
                    }
                }
                is SyncResult.Success -> {
                    if (!silentIfNotConfigured) {
                        onShowMessage("同步完成：上传 ${result.pushedCount} 条，拉取 ${result.pulledCount} 条")
                    }
                }
                is SyncResult.Failure -> {
                    onShowMessage("同步失败：${result.error}")
                }
            }
            isSyncing = false
        }
    }

    Scaffold(
        containerColor = BabyColors.SurfaceBg,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = BabyColors.Primary,
                contentColor = Color.White,
                shape = RoundedCornerShape(AppDimens.PillCorner),
            ) {
                Text(
                    text = "+ 记一笔",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                start = AppDimens.ScreenHorizontalPadding,
                end = AppDimens.ScreenHorizontalPadding,
                top = 12.dp,
                bottom = 88.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(AppDimens.SectionSpacing),
        ) {
            item(key = "top_bar") {
                SpaceAndSyncBar(
                    spaces = spaces,
                    activeSpaceId = activeSpaceId,
                    pendingCount = pendingCount,
                    isSyncing = isSyncing,
                    onSelectSpace = { spaceId ->
                        scope.launch {
                            val current = settings ?: AppSettingsEntity()
                            db.appSettingsDao().upsert(current.copy(activeSpaceId = spaceId))
                        }
                    },
                    onSyncClick = { triggerSync(silentIfNotConfigured = false) },
                )
            }

            item(key = "month_summary") {
                MonthSummaryCard(
                    monthLabel = monthRange.label,
                    summary = statsSummary,
                    onPrevMonth = { monthOffset -= 1 },
                    onNextMonth = { monthOffset += 1 },
                )
            }

            if (groupedTxns.isEmpty()) {
                item(key = "empty_state") {
                    CleanCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "本月暂无流水",
                                style = MaterialTheme.typography.titleMedium,
                                color = BabyColors.TextPrimary,
                            )
                            Text(
                                text = "点击右下角「记一笔」，离线也能 0 延迟记账",
                                style = MaterialTheme.typography.bodySmall,
                                color = BabyColors.TextSecondary,
                            )
                        }
                    }
                }
            } else {
                groupedTxns.forEach { (dayLabel, dayTxns) ->
                    item(key = "day_$dayLabel") {
                        DayTxnGroupCard(
                            dayLabel = dayLabel,
                            txns = dayTxns,
                            onTxnClick = { editingTxn = it },
                        )
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateTxnTwoStepDialog(
            spaceId = activeSpaceId,
            categories = categories,
            channels = channels,
            onDismiss = { showCreateDialog = false },
            onSave = { selectedType, categoryName, categoryUuid, categoryServerId, amountCents, channel, note ->
                scope.launch {
                    val now = System.currentTimeMillis()
                    var resolvedCategoryUuid = categoryUuid
                    if (categories.isEmpty()) {
                        val seeded = DEFAULT_CATEGORY_SEEDS.map { seed ->
                            CategoryEntity(
                                uuid = UuidV7.generate(now),
                                spaceId = activeSpaceId,
                                name = seed.name,
                                type = seed.type,
                                sort = seed.sort,
                                createdAtMillis = now,
                                updatedAtMillis = now,
                            )
                        }
                        db.categoryDao().upsertAll(seeded)
                        resolvedCategoryUuid = seeded
                            .firstOrNull { it.name == categoryName && it.type == selectedType }
                            ?.uuid
                            ?: resolvedCategoryUuid
                    }

                    val memberName = settings?.memberName?.takeIf { it.isNotBlank() } ?: "我"
                    val memberId = settings?.memberId ?: 0
                    val txn = TxnEntity(
                        uuid = UuidV7.generate(now),
                        spaceId = activeSpaceId,
                        memberId = memberId,
                        memberName = memberName,
                        type = selectedType,
                        amountCents = amountCents,
                        categoryUuid = resolvedCategoryUuid,
                        categoryServerId = categoryServerId,
                        categoryName = categoryName,
                        channelId = channel.id,
                        channelCode = channel.code,
                        channelName = channel.name,
                        channelInStats = channel.inStats,
                        occurredAtMillis = now,
                        note = note,
                        createdAtMillis = now,
                        updatedAtMillis = now,
                        version = 1,
                    )
                    syncEngine.enqueueLocalTxnUpsert(txn = txn, isNew = true)
                    showCreateDialog = false
                    onShowMessage("已记录：$categoryName ${formatCentsToYuan(amountCents)}")
                    triggerSync(silentIfNotConfigured = true)
                }
            },
        )
    }

    val targetEdit = editingTxn
    if (targetEdit != null) {
        EditTxnDialog(
            txn = targetEdit,
            channels = channels,
            onDismiss = { editingTxn = null },
            onSave = { amountCents, channel, note ->
                scope.launch {
                    val now = System.currentTimeMillis()
                    val updated = targetEdit.copy(
                        amountCents = amountCents,
                        channelId = channel.id,
                        channelCode = channel.code,
                        channelName = channel.name,
                        channelInStats = channel.inStats,
                        note = note,
                        updatedAtMillis = now,
                        version = targetEdit.version + 1,
                        hasConflict = false,
                        conflictNote = "",
                    )
                    syncEngine.enqueueLocalTxnUpsert(txn = updated, isNew = false)
                    editingTxn = null
                    onShowMessage("已更新流水")
                    triggerSync(silentIfNotConfigured = true)
                }
            },
            onDelete = {
                scope.launch {
                    syncEngine.enqueueLocalTxnDelete(targetEdit)
                    editingTxn = null
                    onShowMessage("已删除流水")
                    triggerSync(silentIfNotConfigured = true)
                }
            },
        )
    }
}

@Composable
private fun SpaceAndSyncBar(
    spaces: List<SpaceEntity>,
    activeSpaceId: String,
    pendingCount: Int,
    isSyncing: Boolean,
    onSelectSpace: (String) -> Unit,
    onSyncClick: () -> Unit,
) {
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
            for (space in spaces) {
                val selected = space.id == activeSpaceId
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(AppDimens.PillCorner))
                        .background(if (selected) BabyColors.CardBg else Color.Transparent)
                        .clickable { onSelectSpace(space.id) }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = space.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) BabyColors.Primary else BabyColors.TextSecondary,
                    )
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StatusPill(
                text = if (pendingCount > 0) "待同步 $pendingCount" else "已同步",
                textColor = if (pendingCount > 0) BabyColors.Warning else BabyColors.Primary,
                bgColor = if (pendingCount > 0) BabyColors.WarningSoft else BabyColors.PrimarySoft,
                dotColor = if (pendingCount > 0) BabyColors.Warning else BabyColors.Primary,
            )
            StatusPill(
                text = if (isSyncing) "同步中..." else "同步",
                textColor = Color.White,
                bgColor = BabyColors.Primary,
                onClick = onSyncClick,
            )
        }
    }
}

private data class MonthSummary(
    val expenseCents: Long,
    val incomeCents: Long,
    val balanceCents: Long,
)

@Composable
private fun MonthSummaryCard(
    monthLabel: String,
    summary: MonthSummary,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
) {
    CleanCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹",
                style = MaterialTheme.typography.titleLarge,
                color = BabyColors.TextPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onPrevMonth)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Text(
                text = monthLabel,
                style = MaterialTheme.typography.titleMedium,
                color = BabyColors.TextPrimary,
            )
            Text(
                text = "›",
                style = MaterialTheme.typography.titleLarge,
                color = BabyColors.TextPrimary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onNextMonth)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SummaryMetricColumn(
                label = "本月支出",
                value = "¥${formatCentsToYuan(summary.expenseCents)}",
                valueColor = BabyColors.TextPrimary,
            )
            SummaryMetricColumn(
                label = "本月收入",
                value = "¥${formatCentsToYuan(summary.incomeCents)}",
                valueColor = BabyColors.Primary,
            )
            SummaryMetricColumn(
                label = "月结余",
                value = "${if (summary.balanceCents < 0) "-" else ""}¥${formatCentsToYuan(abs(summary.balanceCents))}",
                valueColor = if (summary.balanceCents < 0) BabyColors.Danger else BabyColors.TextPrimary,
            )
        }
    }
}

@Composable
private fun SummaryMetricColumn(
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
            style = MaterialTheme.typography.titleMedium.copy(
                fontFeatureSettings = "tnum",
            ),
            color = valueColor,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun DayTxnGroupCard(
    dayLabel: String,
    txns: List<TxnEntity>,
    onTxnClick: (TxnEntity) -> Unit,
) {
    CleanCard(paddingHorizontal = false) {
        Text(
            text = dayLabel,
            style = MaterialTheme.typography.labelMedium,
            color = BabyColors.TextSecondary,
            modifier = Modifier.padding(
                start = AppDimens.CardPadding,
                end = AppDimens.CardPadding,
                top = 12.dp,
                bottom = 8.dp,
            ),
        )
        HairlineDivider()
        txns.forEachIndexed { index, txn ->
            TxnItemRow(
                txn = txn,
                onClick = { onTxnClick(txn) },
            )
            if (index < txns.lastIndex) {
                HairlineDivider(modifier = Modifier.padding(horizontal = AppDimens.CardPadding))
            }
        }
    }
}

@Composable
private fun TxnItemRow(
    txn: TxnEntity,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = AppDimens.CardPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = txn.categoryName.ifBlank { "未分类" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = BabyColors.TextPrimary,
                    )
                    if (txn.memberName.isNotBlank()) {
                        StatusPill(
                            text = txn.memberName,
                            textColor = BabyColors.TextSecondary,
                            bgColor = BabyColors.NeutralPillBg,
                        )
                    }
                    StatusPill(
                        text = txn.channelName,
                        textColor = BabyColors.Primary,
                        bgColor = BabyColors.PrimarySoft,
                    )
                    if (!txn.channelInStats) {
                        StatusPill(
                            text = "不计入统计",
                            textColor = BabyColors.Warning,
                            bgColor = BabyColors.WarningSoft,
                        )
                    }
                }
                if (txn.note.isNotBlank()) {
                    Text(
                        text = txn.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = BabyColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val prefix = if (txn.type == "income") "+" else "-"
            val amountColor = if (txn.type == "income") BabyColors.Primary else BabyColors.TextPrimary
            Text(
                text = "$prefix¥${formatCentsToYuan(txn.amountCents)}",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFeatureSettings = "tnum",
                ),
                color = amountColor,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (txn.hasConflict) {
            Surface(
                color = BabyColors.DangerSoft,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "存在并发冲突：${txn.conflictNote.ifBlank { "服务端已更新，请核对" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = BabyColors.Danger,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

private data class CategoryOption(
    val uuid: String,
    val serverId: Int?,
    val name: String,
    val type: String,
)

@Composable
private fun CreateTxnTwoStepDialog(
    spaceId: String,
    categories: List<CategoryEntity>,
    channels: List<ChannelEntity>,
    onDismiss: () -> Unit,
    onSave: (
        selectedType: String,
        categoryName: String,
        categoryUuid: String,
        categoryServerId: Int?,
        amountCents: Long,
        channel: ChannelEntity,
        note: String,
    ) -> Unit,
) {
    var step by remember { mutableIntStateOf(1) }
    var selectedType by remember { mutableStateOf("expense") }
    var selectedCategory by remember { mutableStateOf<CategoryOption?>(null) }
    var amountText by remember { mutableStateOf("") }
    var selectedChannel by remember(channels) {
        mutableStateOf(channels.firstOrNull { it.isDefault } ?: channels.first())
    }
    var noteText by remember { mutableStateOf("") }
    var amountError by remember { mutableStateOf<String?>(null) }

    val categoryOptions = remember(categories, selectedType, spaceId) {
        val source = if (categories.isNotEmpty()) {
            categories.filter { it.type == selectedType }.map {
                CategoryOption(
                    uuid = it.uuid,
                    serverId = it.serverId,
                    name = it.name,
                    type = it.type,
                )
            }
        } else {
            DEFAULT_CATEGORY_SEEDS.filter { it.type == selectedType }.map {
                CategoryOption(
                    uuid = UuidV7.generate(),
                    serverId = null,
                    name = it.name,
                    type = it.type,
                )
            }
        }
        source
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (step == 1) "记一笔 · 选择分类" else "记一笔 · ${selectedCategory?.name.orEmpty()}",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            if (step == 1) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TypeToggleChip(
                            label = "支出",
                            selected = selectedType == "expense",
                            modifier = Modifier.weight(1f),
                            onClick = { selectedType = "expense" },
                        )
                        TypeToggleChip(
                            label = "收入",
                            selected = selectedType == "income",
                            modifier = Modifier.weight(1f),
                            onClick = { selectedType = "income" },
                        )
                    }

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(categoryOptions, key = { "${it.type}_${it.name}" }) { option ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = BabyColors.PrimarySoft,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedCategory = option
                                        step = 2
                                    },
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 14.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = option.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = BabyColors.Primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            amountError = null
                        },
                        label = { Text("金额（元）") },
                        singleLine = true,
                        isError = amountError != null,
                        supportingText = amountError?.let { msg -> { Text(msg, color = BabyColors.Danger) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        text = "支付渠道",
                        style = MaterialTheme.typography.labelMedium,
                        color = BabyColors.TextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (channel in channels) {
                            val selected = channel.id == selectedChannel.id
                            StatusPill(
                                text = if (channel.inStats) channel.name else "${channel.name}(不计入)",
                                textColor = if (selected) Color.White else BabyColors.TextPrimary,
                                bgColor = if (selected) BabyColors.Primary else BabyColors.NeutralPillBg,
                                onClick = { selectedChannel = channel },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = noteText,
                        onValueChange = { noteText = it },
                        label = { Text("备注（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (step == 2) {
                Button(
                    onClick = {
                        val cents = parseYuanToCents(amountText)
                        if (cents == null || cents <= 0L) {
                            amountError = "请输入大于 0 的金额"
                            return@Button
                        }
                        val category = selectedCategory ?: return@Button
                        onSave(
                            selectedType,
                            category.name,
                            category.uuid,
                            category.serverId,
                            cents,
                            selectedChannel,
                            noteText.trim(),
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BabyColors.Primary),
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            if (step == 2) {
                TextButton(onClick = { step = 1 }) {
                    Text("上一步")
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("取消")
                }
            }
        },
    )
}

@Composable
private fun EditTxnDialog(
    txn: TxnEntity,
    channels: List<ChannelEntity>,
    onDismiss: () -> Unit,
    onSave: (amountCents: Long, channel: ChannelEntity, note: String) -> Unit,
    onDelete: () -> Unit,
) {
    var amountText by remember(txn.uuid) { mutableStateOf(formatCentsToYuan(txn.amountCents)) }
    var selectedChannel by remember(txn.uuid, channels) {
        mutableStateOf(channels.firstOrNull { it.id == txn.channelId } ?: channels.first())
    }
    var noteText by remember(txn.uuid) { mutableStateOf(txn.note) }
    var amountError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "编辑流水 · ${txn.categoryName}",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        amountText = it
                        amountError = null
                    },
                    label = { Text("金额（元）") },
                    singleLine = true,
                    isError = amountError != null,
                    supportingText = amountError?.let { msg -> { Text(msg, color = BabyColors.Danger) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (channel in channels) {
                        val selected = channel.id == selectedChannel.id
                        StatusPill(
                            text = if (channel.inStats) channel.name else "${channel.name}(不计入)",
                            textColor = if (selected) Color.White else BabyColors.TextPrimary,
                            bgColor = if (selected) BabyColors.Primary else BabyColors.NeutralPillBg,
                            onClick = { selectedChannel = channel },
                        )
                    }
                }

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text("备注") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = BabyColors.Danger),
                ) {
                    Text("删除")
                }
                Button(
                    onClick = {
                        val cents = parseYuanToCents(amountText)
                        if (cents == null || cents <= 0L) {
                            amountError = "请输入大于 0 的金额"
                            return@Button
                        }
                        onSave(cents, selectedChannel, noteText.trim())
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BabyColors.Primary),
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}

@Composable
private fun TypeToggleChip(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = if (selected) BabyColors.PrimarySoft else BabyColors.NeutralPillBg
    val border = if (selected) BabyColors.Primary else Color.Transparent
    val textColor = if (selected) BabyColors.Primary else BabyColors.TextSecondary
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
        )
    }
}

private data class MonthRange(
    val label: String,
    val startMillis: Long,
    val endMillis: Long,
)

private fun computeMonthRange(monthOffset: Int): MonthRange {
    val cal = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.MONTH, monthOffset)
    }
    val startMillis = cal.timeInMillis
    val label = SimpleDateFormat("yyyy-MM", Locale.getDefault()).format(Date(startMillis))
    cal.add(Calendar.MONTH, 1)
    val endMillis = cal.timeInMillis
    return MonthRange(label = label, startMillis = startMillis, endMillis = endMillis)
}

private fun formatDayHeader(millis: Long): String {
    return SimpleDateFormat("MM月dd日 EEEE", Locale.CHINA).format(Date(millis))
}

private fun formatCentsToYuan(cents: Long): String {
    return String.format(Locale.US, "%.2f", cents / 100.0)
}

private fun parseYuanToCents(input: String): Long? {
    val value = input.trim().toDoubleOrNull() ?: return null
    if (value.isNaN() || value.isInfinite()) return null
    return (value * 100.0).roundToLong()
}
