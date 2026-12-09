package com.calwidget.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val REMINDER_PRESETS = listOf(
    0 to "정시",
    10 to "10분 전",
    30 to "30분 전",
    60 to "1시간 전",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventEditorDialog(
    initialEvent: EventEntity?,
    calendars: List<CalendarEntity>,
    defaultCalendarId: String,
    userId: String?,
    onSave: (EventEntity) -> Unit,
    onDelete: (EventEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isEdit = initialEvent != null

    var selectedCalendarId by remember {
        mutableStateOf(initialEvent?.calendarId ?: defaultCalendarId)
    }
    var title by remember { mutableStateOf(initialEvent?.title ?: "") }
    var isAllDay by remember { mutableStateOf(initialEvent?.isAllDay ?: true) }
    var startDateText by remember {
        mutableStateOf(
            initialEvent?.let { extractDateText(it.startAt, it.isAllDay) }
                ?: LocalDate.now().toString()
        )
    }
    var endDateText by remember {
        mutableStateOf(
            initialEvent?.let { extractDateText(it.endAt, it.isAllDay) }
                ?: LocalDate.now().toString()
        )
    }
    var startTimeText by remember {
        mutableStateOf(
            initialEvent?.takeIf { !it.isAllDay }?.let { extractTimeText(it.startAt) } ?: "09:00"
        )
    }
    var endTimeText by remember {
        mutableStateOf(
            initialEvent?.takeIf { !it.isAllDay }?.let { extractTimeText(it.endAt) } ?: "10:00"
        )
    }
    var locationText by remember {
        mutableStateOf(
            listOfNotNull(initialEvent?.location, initialEvent?.locationAddress)
                .joinToString(" ")
                .trim()
        )
    }
    var reminderMinutes by remember {
        mutableStateOf(initialEvent?.reminderMinutes ?: emptyList())
    }
    var description by remember { mutableStateOf(initialEvent?.description ?: "") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "일정 상세 편집" else "새 일정 추가") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("제목") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (calendars.isNotEmpty()) {
                    Text("캘린더", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        calendars.forEach { cal ->
                            FilterChip(
                                selected = selectedCalendarId == cal.id,
                                onClick = { if (!isEdit) selectedCalendarId = cal.id },
                                enabled = !isEdit,
                                label = { Text(cal.name) }
                            )
                        }
                    }
                    if (isEdit) {
                        Text(
                            "기존 일정의 캘린더는 변경할 수 없습니다.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isAllDay, onCheckedChange = { isAllDay = it })
                    Text("종일 일정")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startDateText,
                        onValueChange = { startDateText = it },
                        label = { Text("시작일 (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = endDateText,
                        onValueChange = { endDateText = it },
                        label = { Text("종료일 (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!isAllDay) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startTimeText,
                            onValueChange = { startTimeText = it },
                            label = { Text("시작 시각 (HH:mm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endTimeText,
                            onValueChange = { endTimeText = it },
                            label = { Text("종료 시각 (HH:mm)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = locationText,
                    onValueChange = { locationText = it },
                    label = { Text("장소 / 상세 주소") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (locationText.isNotBlank()) {
                    OutlinedButton(
                        onClick = { openGoogleMaps(context, locationText) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Google 지도에서 위치 확인")
                    }
                }

                Text("알림", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    REMINDER_PRESETS.forEach { (mins, label) ->
                        val selected = mins in reminderMinutes
                        FilterChip(
                            selected = selected,
                            onClick = {
                                reminderMinutes = if (selected) {
                                    reminderMinutes - mins
                                } else {
                                    (reminderMinutes + mins).sorted()
                                }
                            },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("메모 / 설명") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (initialEvent != null) {
                    TextButton(onClick = { onDelete(initialEvent) }) {
                        Text("삭제", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = {
                    val cleanTitle = title.trim()
                    if (cleanTitle.isEmpty()) {
                        errorMessage = "일정 제목을 입력해 주세요."
                        return@TextButton
                    }

                    val parsedStartDate = runCatching { LocalDate.parse(startDateText.trim()) }.getOrNull()
                    val parsedEndDate = runCatching { LocalDate.parse(endDateText.trim()) }.getOrNull()
                    if (parsedStartDate == null || parsedEndDate == null || parsedEndDate.isBefore(parsedStartDate)) {
                        errorMessage = "날짜 형식이 올바르지 않거나 종료일이 시작일보다 빠릅니다."
                        return@TextButton
                    }

                    val startIso: String
                    val endIso: String
                    val tz: String
                    if (isAllDay) {
                        startIso = "${parsedStartDate}T00:00:00.000Z"
                        endIso = "${parsedEndDate}T23:59:59.999Z"
                        tz = "UTC"
                    } else {
                        val sTime = runCatching { LocalTime.parse(startTimeText.trim()) }.getOrNull()
                        val eTime = runCatching { LocalTime.parse(endTimeText.trim()) }.getOrNull()
                        if (sTime == null || eTime == null) {
                            errorMessage = "시각을 HH:mm 형식으로 입력해 주세요."
                            return@TextButton
                        }
                        val zone = ZoneId.systemDefault()
                        val sInst = LocalDateTime.of(parsedStartDate, sTime).atZone(zone).toInstant()
                        val eInst = LocalDateTime.of(parsedEndDate, eTime).atZone(zone).toInstant()
                        if (eInst.isBefore(sInst)) {
                            errorMessage = "종료 시각은 시작 시각 이후여야 합니다."
                            return@TextButton
                        }
                        startIso = sInst.toString()
                        endIso = eInst.toString()
                        tz = zone.id
                    }

                    val nowIso = Instant.now().toString()
                    val cleanLocation = locationText.trim().ifEmpty { null }
                    val uid = userId ?: initialEvent?.userId ?: "local"

                    val savedEntity = if (initialEvent != null) {
                        initialEvent.copy(
                            title = cleanTitle,
                            description = description.trim(),
                            location = cleanLocation,
                            locationAddress = null,
                            locationLat = null,
                            locationLng = null,
                            locationUrl = null,
                            startAt = startIso,
                            endAt = endIso,
                            isAllDay = isAllDay,
                            timezone = tz,
                            reminderMinutes = reminderMinutes,
                            updatedBy = uid,
                            version = initialEvent.version + 1,
                            updatedAt = nowIso,
                        )
                    } else {
                        EventEntity(
                            id = UUID.randomUUID().toString(),
                            calendarId = selectedCalendarId,
                            userId = uid,
                            title = cleanTitle,
                            description = description.trim(),
                            location = cleanLocation,
                            startAt = startIso,
                            endAt = endIso,
                            isAllDay = isAllDay,
                            timezone = tz,
                            reminderMinutes = reminderMinutes,
                            createdBy = uid,
                            updatedBy = uid,
                            createdAt = nowIso,
                            updatedAt = nowIso,
                        )
                    }
                    onSave(savedEntity)
                }) {
                    Text("저장")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소")
            }
        }
    )
}

fun openGoogleMaps(context: Context, query: String) {
    val encoded = Uri.encode(query.trim())
    if (encoded.isNullOrBlank()) return
    val uri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    runCatching { context.startActivity(intent) }
}

private fun extractDateText(iso: String, isAllDay: Boolean): String {
    if (isAllDay) return iso.take(10)
    return runCatching {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate().toString()
    }.getOrDefault(iso.take(10))
}

private fun extractTimeText(iso: String): String {
    return runCatching {
        Instant.parse(iso)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    }.getOrDefault("09:00")
}
