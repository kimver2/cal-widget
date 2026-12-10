package com.calwidget.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

private val REMINDER_PRESETS = listOf(
    0 to "정시",
    10 to "10분 전",
    30 to "30분 전",
    60 to "1시간 전",
    1440 to "1일 전",
)

private val RRULE_PRESETS = listOf(
    "" to "반복 안 함",
    "FREQ=DAILY" to "매일",
    "FREQ=WEEKLY" to "매주",
    "FREQ=MONTHLY" to "매월",
    "FREQ=YEARLY" to "매년",
)

private val COLOR_PRESETS = listOf(
    "#4F8EF7",
    "#10B981",
    "#F59E0B",
    "#EF4444",
    "#8B5CF6",
    "#EC4899",
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EventEditorDialog(
    initialEvent: EventEntity?,
    initialDate: LocalDate = LocalDate.now(),
    isAnniversaryPreset: Boolean = false,
    calendars: List<CalendarEntity>,
    defaultCalendarId: String,
    userId: String?,
    onSave: (EventEntity) -> Unit,
    onDelete: (EventEntity) -> Unit,
    onShare: ((EventEntity) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isEdit = initialEvent != null
    val startAsAnniversary = !isEdit && isAnniversaryPreset

    var selectedCalendarId by remember {
        mutableStateOf(initialEvent?.calendarId ?: defaultCalendarId)
    }
    var title by remember { mutableStateOf(initialEvent?.title ?: "") }
    var isAllDay by remember { mutableStateOf(initialEvent?.isAllDay ?: true) }
    var isLunar by remember { mutableStateOf(initialEvent?.isLunar ?: false) }
    var startDate by remember {
        mutableStateOf(
            initialEvent?.let { extractLocalDate(it.startAt, it.isAllDay) } ?: initialDate
        )
    }
    var endDate by remember {
        mutableStateOf(
            initialEvent?.let { extractLocalDate(it.endAt, it.isAllDay) } ?: initialDate
        )
    }
    var showStartDatePicker by remember { mutableStateOf(false) }
    var showEndDatePicker by remember { mutableStateOf(false) }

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
    var rrule by remember {
        mutableStateOf(initialEvent?.rrule ?: if (startAsAnniversary) "FREQ=YEARLY" else "")
    }
    var colorOverride by remember {
        mutableStateOf(initialEvent?.colorOverride ?: if (startAsAnniversary) "#EC4899" else null)
    }
    var locationText by remember {
        mutableStateOf(
            listOfNotNull(initialEvent?.location, initialEvent?.locationAddress)
                .joinToString(" ")
                .trim()
        )
    }
    var reminderMinutes by remember {
        mutableStateOf(
            initialEvent?.reminderMinutes ?: if (startAsAnniversary) listOf(0, 1440) else emptyList()
        )
    }
    var description by remember { mutableStateOf(initialEvent?.description ?: "") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    isEdit -> "일정 상세 편집"
                    isAnniversaryPreset -> "🎂 생일·기념일 빠른 추가"
                    else -> "새 일정 추가"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isEdit) {
                    val isAnnivApplied = rrule == "FREQ=YEARLY" && isAllDay
                    FilterChip(
                        selected = isAnnivApplied,
                        onClick = {
                            if (isAnnivApplied) {
                                rrule = ""
                                colorOverride = null
                                reminderMinutes = emptyList()
                            } else {
                                isAllDay = true
                                rrule = "FREQ=YEARLY"
                                colorOverride = "#EC4899"
                                reminderMinutes = listOf(0, 1440)
                            }
                        },
                        label = { Text("🎂 생일·기념일 (매년 반복 · 1일전 알림)") }
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (isAnniversaryPreset) "예: 우리 아기 생일, 결혼기념일" else "제목") },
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isLunar, onCheckedChange = { isLunar = it })
                    Text("음력 기념일/생일")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showStartDatePicker = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("시작: $startDate")
                    }
                    OutlinedButton(
                        onClick = { showEndDatePicker = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("종료: $endDate")
                    }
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

                Text("반복", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RRULE_PRESETS.forEach { (ruleValue, label) ->
                        val isSelected = if (ruleValue.isEmpty()) {
                            rrule.isBlank()
                        } else {
                            rrule.startsWith(ruleValue, ignoreCase = true)
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = { rrule = ruleValue },
                            label = { Text(label) }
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

                Text("색상", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = colorOverride == null,
                        onClick = { colorOverride = null },
                        label = { Text("기본") }
                    )
                    COLOR_PRESETS.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(parseColorHex(hex))
                                .then(
                                    if (colorOverride == hex) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { colorOverride = hex }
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

                if (initialEvent != null && onShare != null) {
                    OutlinedButton(
                        onClick = { onShare(initialEvent) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("👥 이 일정 공유하기")
                    }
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

                    if (endDate.isBefore(startDate)) {
                        errorMessage = "종료일은 시작일과 같거나 이후여야 합니다."
                        return@TextButton
                    }

                    val startIso: String
                    val endIso: String
                    val tz: String
                    if (isAllDay) {
                        startIso = "${startDate}T00:00:00.000Z"
                        endIso = "${endDate}T23:59:59.999Z"
                        tz = "UTC"
                    } else {
                        val sTime = runCatching { LocalTime.parse(startTimeText.trim()) }.getOrNull()
                        val eTime = runCatching { LocalTime.parse(endTimeText.trim()) }.getOrNull()
                        if (sTime == null || eTime == null) {
                            errorMessage = "시각을 HH:mm 형식으로 입력해 주세요."
                            return@TextButton
                        }
                        val zone = ZoneId.systemDefault()
                        val sInst = LocalDateTime.of(startDate, sTime).atZone(zone).toInstant()
                        val eInst = LocalDateTime.of(endDate, eTime).atZone(zone).toInstant()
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
                    val cleanRRule = rrule.trim().ifEmpty { null }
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
                            colorOverride = colorOverride,
                            startAt = startIso,
                            endAt = endIso,
                            isAllDay = isAllDay,
                            timezone = tz,
                            reminderMinutes = reminderMinutes,
                            isLunar = isLunar,
                            rrule = cleanRRule,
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
                            colorOverride = colorOverride,
                            startAt = startIso,
                            endAt = endIso,
                            isAllDay = isAllDay,
                            timezone = tz,
                            reminderMinutes = reminderMinutes,
                            isLunar = isLunar,
                            rrule = cleanRRule,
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

    if (showStartDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showStartDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        startDate = picked
                        if (endDate.isBefore(picked)) endDate = picked
                    }
                    showStartDatePicker = false
                }) { Text("확인") }
            },
            dismissButton = {
                TextButton(onClick = { showStartDatePicker = false }) { Text("취소") }
            }
        ) {
            DatePicker(state = state)
        }
    }

    if (showEndDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showEndDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        endDate = if (picked.isBefore(startDate)) startDate else picked
                    }
                    showEndDatePicker = false
                }) { Text("확인") }
            },
            dismissButton = {
                TextButton(onClick = { showEndDatePicker = false }) { Text("취소") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

fun openGoogleMaps(context: Context, query: String) {
    val encoded = Uri.encode(query.trim())
    if (encoded.isNullOrBlank()) return
    val uri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    runCatching { context.startActivity(intent) }
}

private fun extractLocalDate(iso: String, isAllDay: Boolean): LocalDate {
    if (isAllDay) {
        return runCatching { LocalDate.parse(iso.take(10)) }.getOrDefault(LocalDate.now())
    }
    return runCatching {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate()
    }.getOrElse {
        runCatching { LocalDate.parse(iso.take(10)) }.getOrDefault(LocalDate.now())
    }
}

private fun extractTimeText(iso: String): String {
    return runCatching {
        Instant.parse(iso)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    }.getOrDefault("09:00")
}
