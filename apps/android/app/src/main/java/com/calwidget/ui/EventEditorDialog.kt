package com.calwidget.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.horizontalScroll
import com.calwidget.data.CalendarFeatures
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import com.calwidget.data.remote.EventAttachmentRemote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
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

private val ALL_TIME_SLOTS_15M: List<LocalTime> = (0 until 96).map { idx ->
    LocalTime.of((idx * 15) / 60, (idx * 15) % 60)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EventEditorDialog(
    initialEvent: EventEntity?,
    initialDate: LocalDate = LocalDate.now(),
    calendars: List<CalendarEntity>,
    defaultCalendarId: String,
    userId: String?,
    onSave: (EventEntity) -> Unit,
    onSaveWithPhotos: ((EventEntity, List<Pair<ByteArray, String>>) -> Unit)? = null,
    onDelete: (EventEntity) -> Unit,
    onShare: ((EventEntity) -> Unit)? = null,
    onLoadAttachments: (suspend (eventId: String) -> List<EventAttachmentRemote>)? = null,
    onDownloadAttachmentBytes: (suspend (storagePath: String) -> ByteArray?)? = null,
    onUploadPhoto: (suspend (calendarId: String, eventId: String, jpegBytes: ByteArray, title: String) -> Result<EventAttachmentRemote>)? = null,
    onDeleteAttachment: (suspend (EventAttachmentRemote) -> Result<Unit>)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEdit = initialEvent != null

    var attachments by remember(initialEvent?.id) { mutableStateOf<List<EventAttachmentRemote>>(emptyList()) }
    var attachmentBytesMap by remember(initialEvent?.id) { mutableStateOf<Map<String, ByteArray>>(emptyMap()) }
    var pendingPhotos by remember(initialEvent?.id) { mutableStateOf<List<Pair<ByteArray, String>>>(emptyList()) }
    var isLoadingAttachments by remember(initialEvent?.id) { mutableStateOf(false) }
    var isUploadingPhoto by remember(initialEvent?.id) { mutableStateOf(false) }
    var attachmentError by remember(initialEvent?.id) { mutableStateOf<String?>(null) }
    var previewBitmap by remember { mutableStateOf<Pair<Bitmap, String>?>(null) }

    LaunchedEffect(initialEvent?.id) {
        val targetId = initialEvent?.id ?: return@LaunchedEffect
        val loader = onLoadAttachments ?: return@LaunchedEffect
        isLoadingAttachments = true
        attachmentError = null
        val list = runCatching { loader(targetId) }.getOrDefault(emptyList())
        attachments = list
        isLoadingAttachments = false

        val downloader = onDownloadAttachmentBytes
        if (downloader != null) {
            list.filter { it.kind == "photo" && !it.storagePath.isNullOrBlank() }.forEach { att ->
                val path = att.storagePath ?: return@forEach
                val bytes = runCatching { downloader(path) }.getOrNull()
                if (bytes != null) {
                    attachmentBytesMap = attachmentBytesMap + (att.id to bytes)
                }
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            attachmentError = null
            val compressed = withContext(Dispatchers.IO) { compressUriToJpeg(context, uri) }
            if (compressed == null) {
                attachmentError = "이미지를 읽거나 압축할 수 없습니다."
                return@launch
            }
            val (jpegBytes, fileName) = compressed
            if (initialEvent != null && onUploadPhoto != null) {
                if (userId.isNullOrBlank()) {
                    attachmentError = "로그인 후 사진을 첨부할 수 있습니다."
                    return@launch
                }
                isUploadingPhoto = true
                onUploadPhoto(initialEvent.calendarId, initialEvent.id, jpegBytes, fileName)
                    .onSuccess { created ->
                        attachments = attachments + created
                        attachmentBytesMap = attachmentBytesMap + (created.id to jpegBytes)
                    }
                    .onFailure {
                        attachmentError = it.message ?: "사진 업로드에 실패했습니다."
                    }
                isUploadingPhoto = false
            } else {
                pendingPhotos = pendingPhotos + (jpegBytes to fileName)
            }
        }
    }

    var selectedCalendarId by remember {
        mutableStateOf(initialEvent?.calendarId ?: defaultCalendarId)
    }
    var title by remember { mutableStateOf(initialEvent?.title ?: "") }
    var isAllDay by remember { mutableStateOf(initialEvent?.isAllDay ?: true) }
    val isLunar = initialEvent?.isLunar ?: false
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

    var startTime by remember {
        mutableStateOf(
            initialEvent?.takeIf { !it.isAllDay }?.let { extractLocalTime(it.startAt) }
                ?: LocalTime.of(9, 0)
        )
    }
    var endTime by remember {
        mutableStateOf(
            initialEvent?.takeIf { !it.isAllDay }?.let { extractLocalTime(it.endAt) }
                ?: LocalTime.of(10, 0)
        )
    }
    var showStartTimePicker by remember { mutableStateOf(false) }
    var showEndTimePicker by remember { mutableStateOf(false) }
    var rrule by remember { mutableStateOf(initialEvent?.rrule ?: "") }
    var colorOverride by remember { mutableStateOf(initialEvent?.colorOverride) }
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
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnClickOutside = false,
            dismissOnBackPress = false,
        ),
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

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CalendarFeatures.EVENT_CATEGORY_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = title.startsWith(preset.icon),
                            onClick = { title = CalendarFeatures.applyCategoryPresetToTitle(title, preset.icon) },
                            label = {
                                Text(
                                    text = "${preset.icon} ${preset.label}",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        )
                    }
                }

                if (calendars.isNotEmpty()) {
                    Text("캘린더", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        calendars.forEach { cal ->
                            val isSelected = selectedCalendarId == cal.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { if (!isEdit) selectedCalendarId = cal.id },
                                enabled = !isEdit,
                                colors = highContrastChipColors(),
                                border = highContrastChipBorder(isSelected),
                                label = {
                                    Text(
                                        text = if (isSelected) "✓ ${cal.name}" else cal.name,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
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
                        OutlinedButton(
                            onClick = { showStartTimePicker = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "시작: ${formatTimeLabelKo(startTime)}",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                        OutlinedButton(
                            onClick = { showEndTimePicker = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = "종료: ${formatTimeLabelKo(endTime)}",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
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
                            colors = highContrastChipColors(),
                            border = highContrastChipBorder(isSelected),
                            label = {
                                Text(
                                    text = if (isSelected) "✓ $label" else label,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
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
                            colors = highContrastChipColors(),
                            border = highContrastChipBorder(selected),
                            label = {
                                Text(
                                    text = if (selected) "✓ $label" else label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                Text("색상", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val isDefaultColor = colorOverride == null
                    FilterChip(
                        selected = isDefaultColor,
                        onClick = { colorOverride = null },
                        colors = highContrastChipColors(),
                        border = highContrastChipBorder(isDefaultColor),
                        label = {
                            Text(
                                text = if (isDefaultColor) "✓ 기본" else "기본",
                                fontWeight = if (isDefaultColor) FontWeight.Bold else FontWeight.Normal
                            )
                        }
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

                // 사진 및 첨부 섹션
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("사진 및 첨부", style = MaterialTheme.typography.labelMedium)
                        TextButton(
                            onClick = {
                                if (userId.isNullOrBlank()) {
                                    attachmentError = "설정 탭에서 로그인한 뒤 사진을 첨부할 수 있습니다."
                                } else {
                                    photoPickerLauncher.launch("image/*")
                                }
                            },
                            enabled = !isUploadingPhoto
                        ) {
                            Text(if (isUploadingPhoto) "업로드 중..." else "+ 사진 첨부")
                        }
                    }

                    if (isLoadingAttachments) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                "첨부 이미지를 불러오는 중...",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val photoAttachments = attachments.filter { it.kind == "photo" }
                    val linkAttachments = attachments.filter { it.kind != "photo" && !it.externalUrl.isNullOrBlank() }

                    if (photoAttachments.isNotEmpty() || pendingPhotos.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            photoAttachments.forEach { att ->
                                val bytes = attachmentBytesMap[att.id]
                                val thumb = remember(bytes) {
                                    bytes?.let { decodeScaledBitmap(it, 480) }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(88.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                        .clickable(enabled = bytes != null) {
                                            val full = bytes?.let { decodeScaledBitmap(it, 1800) }
                                            if (full != null) {
                                                previewBitmap = full to (att.title ?: "첨부 이미지")
                                            }
                                        }
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = att.title ?: "첨부 사진",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier.fillMaxSize(),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        }
                                    }
                                    if (onDeleteAttachment != null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(4.dp)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.6f))
                                                .clickable {
                                                    scope.launch {
                                                        onDeleteAttachment(att).onSuccess {
                                                            attachments = attachments.filterNot { it.id == att.id }
                                                            attachmentBytesMap = attachmentBytesMap - att.id
                                                        }.onFailure {
                                                            attachmentError = it.message ?: "첨부 삭제 실패"
                                                        }
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text("✕", color = Color.White, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }

                            pendingPhotos.forEachIndexed { idx, (bytes, name) ->
                                val thumb = remember(bytes) { decodeScaledBitmap(bytes, 480) }
                                Box(
                                    modifier = Modifier
                                        .size(88.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                        .clickable {
                                            val full = decodeScaledBitmap(bytes, 1800)
                                            if (full != null) previewBitmap = full to name
                                        }
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(4.dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.6f))
                                            .clickable {
                                                pendingPhotos = pendingPhotos.filterIndexed { i, _ -> i != idx }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("✕", color = Color.White, fontSize = 10.sp)
                                    }
                                }
                            }
                        }
                    }

                    linkAttachments.forEach { att ->
                        val url = att.externalUrl ?: return@forEach
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { openSafeHttpUrl(context, url) },
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = "🔗 ${att.title?.takeIf { it.isNotBlank() } ?: url}",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    attachmentError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                    }
                }

                errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                if (initialEvent != null && onShare != null) {
                    OutlinedButton(
                        onClick = { onShare(initialEvent) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("이 일정 공유하기")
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
                        val zone = ZoneId.systemDefault()
                        val sInst = LocalDateTime.of(startDate, startTime).atZone(zone).toInstant()
                        val eInst = LocalDateTime.of(endDate, endTime).atZone(zone).toInstant()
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
                    if (onSaveWithPhotos != null) {
                        onSaveWithPhotos(savedEntity, pendingPhotos)
                    } else {
                        onSave(savedEntity)
                    }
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

    if (showStartTimePicker) {
        val slots = remember(startTime) {
            if (startTime in ALL_TIME_SLOTS_15M) ALL_TIME_SLOTS_15M
            else (ALL_TIME_SLOTS_15M + startTime).sorted()
        }
        TimeSlotPickerDialog(
            title = "시작 시각 선택",
            slots = slots,
            selectedTime = startTime,
            durationLabelFor = { null },
            onSelect = { picked ->
                val prevDurationMins = Duration.between(
                    LocalDateTime.of(startDate, startTime),
                    LocalDateTime.of(endDate, endTime)
                ).toMinutes().let { if (it > 0) it.coerceAtLeast(30L) else 60L }

                startTime = picked
                val newEndDt = LocalDateTime.of(startDate, picked).plusMinutes(prevDurationMins)
                endDate = newEndDt.toLocalDate()
                endTime = newEndDt.toLocalTime()
                showStartTimePicker = false
            },
            onDismiss = { showStartTimePicker = false }
        )
    }

    if (showEndTimePicker) {
        val slots = remember(startDate, endDate, startTime, endTime) {
            val base = if (endDate == startDate) {
                ALL_TIME_SLOTS_15M.filter { !it.isBefore(startTime) }
            } else {
                ALL_TIME_SLOTS_15M
            }
            if (endTime in base) base else (base + endTime).sorted()
        }
        TimeSlotPickerDialog(
            title = "종료 시각 선택",
            slots = slots,
            selectedTime = endTime,
            durationLabelFor = { candidate ->
                if (endDate == startDate) {
                    val mins = Duration.between(startTime, candidate).toMinutes()
                    if (mins > 0) formatDurationKo(mins) else null
                } else {
                    null
                }
            },
            onSelect = { picked ->
                endTime = picked
                showEndTimePicker = false
            },
            onDismiss = { showEndTimePicker = false }
        )
    }

    previewBitmap?.let { (bmp, caption) ->
        Dialog(onDismissRequest = { previewBitmap = null }) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = caption,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = caption,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { previewBitmap = null }) {
                            Text("닫기")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeSlotPickerDialog(
    title: String,
    slots: List<LocalTime>,
    selectedTime: LocalTime,
    durationLabelFor: (LocalTime) -> String?,
    onSelect: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(selectedTime, slots) {
        val idx = slots.indexOf(selectedTime)
        if (idx >= 0) {
            listState.scrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(slots, key = { it.toString() }) { slot ->
                    val isSelected = slot == selectedTime
                    val durationText = durationLabelFor(slot)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surface
                            )
                            .clickable { onSelect(slot) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatTimeLabelKo(slot),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFeatureSettings = "tnum"
                            ),
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        if (durationText != null) {
                            Text(
                                text = durationText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFeatureSettings = "tnum"
                                ),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("닫기")
            }
        }
    )
}

@Composable
private fun highContrastChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    disabledSelectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    labelColor = MaterialTheme.colorScheme.onSurface,
)

@Composable
private fun highContrastChipBorder(selected: Boolean) = FilterChipDefaults.filterChipBorder(
    enabled = true,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outlineVariant,
    selectedBorderColor = MaterialTheme.colorScheme.primary,
)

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

private fun extractLocalTime(iso: String): LocalTime {
    return runCatching {
        Instant.parse(iso)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
            .withSecond(0)
            .withNano(0)
    }.getOrDefault(LocalTime.of(9, 0))
}

private fun formatTimeLabelKo(time: LocalTime): String {
    val h24 = time.hour
    val period = if (h24 < 12) "오전" else "오후"
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return "$period $h12:${time.minute.toString().padStart(2, '0')}"
}

private fun formatDurationKo(minutes: Long): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h > 0 && m > 0 -> "${h}시간 ${m}분"
        h > 0 -> "${h}시간"
        else -> "${m}분"
    }
}

private fun openSafeHttpUrl(context: Context, rawUrl: String) {
    val clean = rawUrl.trim()
    if (!clean.startsWith("http://", ignoreCase = true) && !clean.startsWith("https://", ignoreCase = true)) {
        return
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)))
    }
}

private fun compressUriToJpeg(
    context: Context,
    uri: Uri,
    maxDimension: Int = 1600,
): Pair<ByteArray, String>? = runCatching {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) return@runCatching null

    var sample = 1
    while ((srcW / sample) > maxDimension * 2 || (srcH / sample) > maxDimension * 2) {
        sample *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOpts)
    } ?: return@runCatching null

    val maxSide = maxOf(decoded.width, decoded.height)
    val scaled = if (maxSide > maxDimension) {
        val ratio = maxDimension.toFloat() / maxSide.toFloat()
        val dstW = (decoded.width * ratio).toInt().coerceAtLeast(1)
        val dstH = (decoded.height * ratio).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(decoded, dstW, dstH, true).also {
            if (it !== decoded) decoded.recycle()
        }
    } else {
        decoded
    }

    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
    scaled.recycle()
    val name = uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "photo.jpg" } ?: "photo.jpg"
    out.toByteArray() to name
}.getOrNull()

private fun decodeScaledBitmap(bytes: ByteArray, reqMaxPx: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while ((bounds.outWidth / sample) > reqMaxPx * 2 || (bounds.outHeight / sample) > reqMaxPx * 2) {
        sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}.getOrNull()
