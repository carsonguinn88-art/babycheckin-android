package com.babycheckin.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.domain.TimeUtil
import com.babycheckin.app.ui.theme.AppDimens
import com.babycheckin.app.ui.theme.BabyColors
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun CheckinEditDialog(
    record: CheckinEntity,
    onDismiss: () -> Unit,
    onSave: (CheckinEntity) -> Unit,
    onDelete: (Long) -> Unit,
) {
    var timeInput by remember(record.id) { mutableStateOf(record.localTime) }
    var noteInput by remember(record.id) { mutableStateOf(record.note ?: "") }
    var errorText by remember(record.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(record.id) { mutableStateOf(false) }

    val kindLabel = if (record.kind == CheckinEntity.KIND_ARRIVE) "上学到校" else "放学离校"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BabyColors.CardBg,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        title = {
            Text(
                text = "编辑$kindLabel · ${record.localDate}",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = timeInput,
                    onValueChange = {
                        timeInput = it
                        errorText = null
                    },
                    label = { Text("打卡时间 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("备注（可选）") },
                    maxLines = 3,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = BabyColors.Danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (confirmDelete) {
                    Text(
                        text = "确认删除这条记录吗？删除后不可恢复。",
                        color = BabyColors.Danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (confirmDelete) {
                    Button(
                        onClick = { onDelete(record.id) },
                        shape = RoundedCornerShape(AppDimens.ButtonCorner),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BabyColors.Danger,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text("确认删除")
                    }
                } else {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("删除", color = BabyColors.Danger)
                    }
                }
                Button(
                    onClick = {
                        val minutes = try {
                            TimeUtil.hmToMinutes(timeInput)
                        } catch (e: IllegalArgumentException) {
                            errorText = e.message
                            return@Button
                        }
                        val normalizedHm = TimeUtil.minutesToHm(minutes)
                        val newMillis = LocalDate.parse(record.localDate)
                            .atTime(LocalTime.of(minutes / 60, minutes % 60))
                            .atZone(TimeUtil.DEFAULT_ZONE)
                            .toInstant()
                            .toEpochMilli()
                        onSave(
                            record.copy(
                                localTime = normalizedHm,
                                occurredAtMillis = newMillis,
                                note = noteInput.trim().ifBlank { null },
                            ),
                        )
                    },
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                ) {
                    Text("保存")
                }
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
fun CheckinBackfillDialog(
    initialDate: String,
    initialKind: String = CheckinEntity.KIND_ARRIVE,
    onDismiss: () -> Unit,
    onSubmit: (occurredAtMillis: Long, kind: String, note: String?) -> Unit,
) {
    var dateInput by remember { mutableStateOf(initialDate) }
    var kind by remember { mutableStateOf(initialKind) }
    var timeInput by remember {
        mutableStateOf(if (initialKind == CheckinEntity.KIND_ARRIVE) "08:00" else "17:00")
    }
    var noteInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BabyColors.CardBg,
        shape = RoundedCornerShape(AppDimens.CardCorner),
        title = {
            Text("补录打卡", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = {
                        dateInput = it
                        errorText = null
                    },
                    label = { Text("日期 (YYYY-MM-DD)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = kind == CheckinEntity.KIND_ARRIVE,
                        onClick = {
                            kind = CheckinEntity.KIND_ARRIVE
                            if (timeInput == "17:00") timeInput = "08:00"
                        },
                        label = { Text("上学到校") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BabyColors.PrimarySoft,
                            selectedLabelColor = BabyColors.Primary,
                        ),
                    )
                    FilterChip(
                        selected = kind == CheckinEntity.KIND_LEAVE,
                        onClick = {
                            kind = CheckinEntity.KIND_LEAVE
                            if (timeInput == "08:00") timeInput = "17:00"
                        },
                        label = { Text("放学离校") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BabyColors.PrimarySoft,
                            selectedLabelColor = BabyColors.Primary,
                        ),
                    )
                }

                OutlinedTextField(
                    value = timeInput,
                    onValueChange = {
                        timeInput = it
                        errorText = null
                    },
                    label = { Text("时间 (HH:mm)") },
                    singleLine = true,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("备注（可选）") },
                    maxLines = 3,
                    shape = RoundedCornerShape(AppDimens.ButtonCorner),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = BabyColors.Danger,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val validDate = try {
                        TimeUtil.validateLocalDate(dateInput)
                    } catch (_: Exception) {
                        errorText = "日期格式应为 YYYY-MM-DD"
                        return@Button
                    }
                    val minutes = try {
                        TimeUtil.hmToMinutes(timeInput)
                    } catch (e: IllegalArgumentException) {
                        errorText = e.message
                        return@Button
                    }
                    val millis = LocalDate.parse(validDate)
                        .atTime(LocalTime.of(minutes / 60, minutes % 60))
                        .atZone(TimeUtil.DEFAULT_ZONE)
                        .toInstant()
                        .toEpochMilli()
                    onSubmit(millis, kind, noteInput.trim().ifBlank { null })
                },
                shape = RoundedCornerShape(AppDimens.ButtonCorner),
            ) {
                Text("确认补录")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = BabyColors.TextSecondary)
            }
        },
    )
}
