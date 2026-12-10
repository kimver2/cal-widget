package com.calwidget.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

private val ANNIVERSARY_PRESETS = listOf(
    "🎂 생일",
    "💍 결혼기념일",
    "🎉 백일/돌",
    "💐 부모님 생신",
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AnniversaryQuickDialog(
    initialDate: LocalDate,
    calendars: List<CalendarEntity>,
    defaultCalendarId: String,
    userId: String?,
    onSave: (EventEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedCalendarId by remember { mutableStateOf(defaultCalendarId) }
    var title by remember { mutableStateOf("") }
    var pickedDate by remember { mutableStateOf(initialDate) }
    var isLunar by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnClickOutside = false,
            dismissOnBackPress = false,
        ),
        title = { Text("🎂 생일·기념일 빠른 등록") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ANNIVERSARY_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = title == preset,
                            onClick = { title = preset },
                            label = { Text(preset) }
                        )
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("기념일 / 생일 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("날짜: $pickedDate")
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isLunar,
                        onClick = { isLunar = false },
                        label = { Text("☀ 양력") }
                    )
                    FilterChip(
                        selected = isLunar,
                        onClick = { isLunar = true },
                        label = { Text("🌙 음력") }
                    )
                }

                if (calendars.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        calendars.forEach { cal ->
                            FilterChip(
                                selected = selectedCalendarId == cal.id,
                                onClick = { selectedCalendarId = cal.id },
                                label = { Text(cal.name) }
                            )
                        }
                    }
                }

                Text(
                    text = "매년 반복 · 당일 및 1일 전 알림으로 자동 등록됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val cleanTitle = title.trim()
                if (cleanTitle.isEmpty()) {
                    errorMessage = "기념일 이름을 입력해 주세요."
                    return@Button
                }
                val dateStr = pickedDate.toString()
                val nowIso = Instant.now().toString()
                val uid = userId ?: "local"
                onSave(
                    EventEntity(
                        id = UUID.randomUUID().toString(),
                        calendarId = selectedCalendarId,
                        userId = uid,
                        title = cleanTitle,
                        description = if (isLunar) "음력 매년 반복 기념일" else "매년 반복 기념일",
                        startAt = "${dateStr}T00:00:00.000Z",
                        endAt = "${dateStr}T23:59:59.999Z",
                        isAllDay = true,
                        timezone = "UTC",
                        colorOverride = "#EC4899",
                        reminderMinutes = listOf(0, 1440),
                        isLunar = isLunar,
                        rrule = "FREQ=YEARLY",
                        createdBy = uid,
                        updatedBy = uid,
                        createdAt = nowIso,
                        updatedAt = nowIso,
                    )
                )
            }) {
                Text("등록")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = pickedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        pickedDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showDatePicker = false
                }) { Text("확인") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("취소") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}
