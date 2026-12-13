package com.babycheckin.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.domain.TimeUtil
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
        title = { Text("编辑$kindLabel · ${record.localDate}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = timeInput,
                    onValueChange = {
                        timeInput = it
                        errorText = null
                    },
                    label = { Text("打卡时间 (HH:mm)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("备注（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (confirmDelete) {
                    Text(
                        text = "确认删除这条记录吗？删除后不可恢复。",
                        color = MaterialTheme.colorScheme.error,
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
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Text("确认删除")
                    }
                } else {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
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
        title = { Text("补录打卡记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = {
                        dateInput = it
                        errorText = null
                    },
                    label = { Text("日期 (YYYY-MM-DD)") },
                    singleLine = true,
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
                    )
                    FilterChip(
                        selected = kind == CheckinEntity.KIND_LEAVE,
                        onClick = {
                            kind = CheckinEntity.KIND_LEAVE
                            if (timeInput == "08:00") timeInput = "17:00"
                        },
                        label = { Text("放学离校") },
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
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it },
                    label = { Text("备注（可选）") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (errorText != null) {
                    Text(
                        text = errorText!!,
                        color = MaterialTheme.colorScheme.error,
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
            ) {
                Text("确认补录")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("取消")
            }
        },
    )
}
