package com.calwidget.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.calwidget.data.CalendarFeatures
import com.calwidget.data.ParsedIcsEvent
import com.calwidget.data.ParsedQuickEventKo
import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.BabyProfileEntity
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.DayHighlightEntity
import com.calwidget.data.local.EventEntity
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val HIGHLIGHT_SWATCHES = listOf(
    "#334F8EF7",
    "#3310B981",
    "#33F59E0B",
    "#33EF4444",
    "#338B5CF6",
    "#33EC4899",
    "#3314B8A6",
    "#3394A3B8",
)

private val WEEKDAY_LABELS = listOf("일", "월", "화", "수", "목", "금", "토")

@Composable
fun MonthCalendarTab(
    currentMonth: YearMonth,
    selectedDate: LocalDate,
    firstDayOfWeek: Int,
    showHolidays: Boolean,
    showLunar: Boolean,
    calendars: List<CalendarEntity>,
    events: List<EventEntity>,
    highlights: List<DayHighlightEntity>,
    babyProfile: BabyProfileEntity? = null,
    babyLogs: List<BabyLogEntity> = emptyList(),
    currentUserId: String? = null,
    onChangeMonth: (YearMonth) -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onToggleCalendarVisibility: (CalendarEntity) -> Unit,
    onCreateCalendar: (name: String, color: String, kind: String) -> Unit,
    onDeleteCalendar: (CalendarEntity) -> Unit = {},
    onToggleEventComplete: (EventEntity, Boolean) -> Unit,
    onOpenCreateEvent: (LocalDate) -> Unit,
    onOpenCreateAnniversary: (LocalDate) -> Unit,
    onOpenEditEvent: (EventEntity) -> Unit,
    onShareEvent: (EventEntity) -> Unit,
    onSelectDayHighlight: (String, String) -> Unit,
    onClearDayHighlight: (DayHighlightEntity) -> Unit,
    onOpenBabyTabForDate: (LocalDate) -> Unit = {},
    onQuickCreateEvent: (ParsedQuickEventKo) -> Unit = {},
    onShiftEvent: (EventEntity, Int) -> Unit = { _, _ -> },
    onDuplicateEvent: (EventEntity, Int) -> Unit = { _, _ -> },
    onImportIcsEvents: (List<ParsedIcsEvent>) -> Unit = {},
) {
    val context = LocalContext.current
    var showHighlightDialog by remember { mutableStateOf(false) }
    var showCreateCalendarDialog by remember { mutableStateOf(false) }
    var showManageCalendarsDialog by remember { mutableStateOf(false) }
    var showYearMonthDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var isWeekView by remember { mutableStateOf(false) }

    val icsOpenLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.let { text ->
            val parsed = CalendarFeatures.parseIcsEvents(text)
            if (parsed.isNotEmpty()) {
                onImportIcsEvents(parsed)
            }
        }
    }

    val cells = remember(currentMonth, firstDayOfWeek) {
        buildMonthGrid(currentMonth, firstDayOfWeek)
    }
    val orderedWeekdays = remember(firstDayOfWeek) {
        (0..6).map { i ->
            val dow = (firstDayOfWeek + i) % 7
            dow to WEEKDAY_LABELS[dow]
        }
    }

    val visibleCalendarIds = remember(calendars) {
        calendars.filter { it.isVisible }.map { it.id }.toSet()
    }
    val calendarMap = remember(calendars) { calendars.associateBy { it.id } }

    val filteredEvents = remember(events, visibleCalendarIds, calendars) {
        if (calendars.isEmpty()) events else events.filter { it.calendarId in visibleCalendarIds }
    }
    val occurrencesByDate = remember(filteredEvents, cells) {
        if (cells.isEmpty()) emptyMap()
        else expandEventsForRange(filteredEvents, cells.first().date, cells.last().date)
    }
    val highlightByDate = remember(highlights, visibleCalendarIds, calendars) {
        highlights
            .filter { it.deletedAt == null && (calendars.isEmpty() || it.calendarId in visibleCalendarIds) }
            .associateBy { it.dateKey }
    }

    val selectedDateKey = selectedDate.toString()
    val selectedOccurrences = occurrencesByDate[selectedDateKey].orEmpty()
    val selectedHoliday = if (showHolidays) getKoreanHoliday(selectedDate) else null
    val selectedLunar = if (showLunar) getLunarDate(selectedDate) else null
    val selectedHighlight = highlightByDate[selectedDateKey]
    val selectedBabySummary = remember(babyLogs, selectedDate) {
        CalendarFeatures.summarizeDayBabyCare(babyLogs, selectedDate)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 1. 상단 월 네비게이션 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { onChangeMonth(currentMonth.minusMonths(1)) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("‹", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "${currentMonth.year}년 ${currentMonth.monthValue}월 ▾",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clickable { showYearMonthDialog = true }
                )
                TextButton(
                    onClick = { onChangeMonth(currentMonth.plusMonths(1)) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text("›", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
            OutlinedButton(
                onClick = {
                    val today = LocalDate.now()
                    onChangeMonth(YearMonth.from(today))
                    onSelectDate(today)
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                modifier = Modifier.height(34.dp),
            ) {
                Text("오늘", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }

        // 1-2. 보기 전환(월간/주간) · 검색 · ICS 도구 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = !isWeekView,
                onClick = { isWeekView = false },
                label = { Text("월간", fontSize = 12.sp, maxLines = 1, softWrap = false) }
            )
            FilterChip(
                selected = isWeekView,
                onClick = { isWeekView = true },
                label = { Text("주간", fontSize = 12.sp, maxLines = 1, softWrap = false) }
            )
            FilterChip(
                selected = false,
                onClick = { showSearchDialog = true },
                label = { Text("🔍 검색", fontSize = 12.sp, maxLines = 1, softWrap = false) }
            )
            FilterChip(
                selected = false,
                onClick = {
                    runCatching {
                        val ics = CalendarFeatures.exportEventsToIcs(filteredEvents, "CalWidget")
                        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                        val file = File(exportDir, "calwidget-${LocalDate.now()}.ics")
                        file.writeText(ics, Charsets.UTF_8)
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file
                        )
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/calendar"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "ICS 일정 내보내기"))
                    }
                },
                label = { Text("📤 ICS 내보내기", fontSize = 12.sp, maxLines = 1, softWrap = false) }
            )
            FilterChip(
                selected = false,
                onClick = { icsOpenLauncher.launch(arrayOf("text/calendar", "*/*")) },
                label = { Text("📥 ICS 가져오기", fontSize = 12.sp, maxLines = 1, softWrap = false) }
            )
        }

        // 1-3. D-Day 고정 스트립 & 자연어 빠른 입력
        DDayStripRow(
            events = filteredEvents,
            onJumpToDate = { d ->
                onChangeMonth(YearMonth.from(d))
                onSelectDate(d)
            }
        )
        QuickNaturalEventBar(
            referenceDate = selectedDate,
            onCreateQuickEvent = onQuickCreateEvent,
        )

        // 2. 캘린더 필터 칩 바
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            calendars.forEach { cal ->
                FilterChip(
                    selected = cal.isVisible,
                    onClick = { onToggleCalendarVisibility(cal) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(parseColorHex(cal.color))
                        )
                    },
                    label = { Text(cal.name, fontSize = 12.sp) }
                )
            }
            TextButton(onClick = { showCreateCalendarDialog = true }) {
                Text("+ 캘린더", fontSize = 12.sp)
            }
            if (calendars.isNotEmpty()) {
                TextButton(onClick = { showManageCalendarsDialog = true }) {
                    Text("관리", fontSize = 12.sp)
                }
            }
        }

        if (isWeekView) {
            WeekCalendarView(
                selectedDate = selectedDate,
                firstDayOfWeek = firstDayOfWeek,
                events = filteredEvents,
                calendarMap = calendarMap,
                onSelectDate = onSelectDate,
                onOpenEditEvent = onOpenEditEvent,
            )
        } else {
        // 3. 요일 헤더
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            orderedWeekdays.forEach { (dow, label) ->
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = when (dow) {
                        0 -> Color(0xFFEF4444)
                        6 -> Color(0xFF3B82F6)
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }

        // 4. 6x7 월간 달력 그리드 (좌우 스와이프로 월 이동)
        var swipeAccum by remember { mutableStateOf(0f) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .pointerInput(currentMonth) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeAccum = 0f },
                        onDragEnd = {
                            if (swipeAccum > 120f) {
                                onChangeMonth(currentMonth.minusMonths(1))
                            } else if (swipeAccum < -120f) {
                                onChangeMonth(currentMonth.plusMonths(1))
                            }
                            swipeAccum = 0f
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            swipeAccum += dragAmount
                        }
                    )
                },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            for (week in 0 until 6) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    for (col in 0 until 7) {
                        val cell = cells[week * 7 + col]
                        val holiday = if (showHolidays) getKoreanHoliday(cell.date) else null
                        val lunar = if (showLunar) getLunarDate(cell.date) else null
                        val dayEvents = occurrencesByDate[cell.dateKey].orEmpty()
                        val dayBaby = remember(babyLogs, cell.date) {
                            CalendarFeatures.summarizeDayBabyCare(babyLogs, cell.date)
                        }
                        val hl = highlightByDate[cell.dateKey]
                        val isSelected = cell.date == selectedDate

                        val isRedDay = cell.dayOfWeek == 0 || holiday != null
                        val isBlueDay = !isRedDay && cell.dayOfWeek == 6

                        val bgColor = when {
                            hl != null -> parseColorHex(hl.bgColor, MaterialTheme.colorScheme.surfaceVariant)
                            cell.isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            else -> Color.Transparent
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(bgColor)
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(6.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .alpha(if (cell.isCurrentMonth) 1f else 0.38f)
                                .clickable { onSelectDate(cell.date) }
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .then(
                                        if (cell.isToday) {
                                            Modifier
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        } else {
                                            Modifier
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = cell.date.dayOfMonth.toString() +
                                        (if (dayBaby.hasLogs) (if (dayBaby.hasFever) "🌡" else "🍼") else ""),
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = if (cell.isToday || isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = when {
                                        cell.isToday -> MaterialTheme.colorScheme.onPrimary
                                        isRedDay -> Color(0xFFEF4444)
                                        isBlueDay -> Color(0xFF3B82F6)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }

                            if (holiday != null) {
                                Text(
                                    text = holiday,
                                    fontSize = 8.sp,
                                    color = Color(0xFFEF4444),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 9.sp
                                )
                            } else if (lunar != null) {
                                Text(
                                    text = lunar.label,
                                    fontSize = 8.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    lineHeight = 9.sp
                                )
                            }

                            dayEvents.take(2).forEach { occ ->
                                val calColor = calendarMap[occ.event.calendarId]?.color
                                val pillColor = parseColorHex(occ.event.colorOverride ?: calColor)
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 1.dp),
                                    color = pillColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(3.dp)
                                ) {
                                    Text(
                                        text = occ.event.title,
                                        fontSize = 8.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        lineHeight = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                            }
                            if (dayEvents.size > 2) {
                                Text(
                                    text = "+${dayEvents.size - 2}",
                                    fontSize = 8.sp,
                                    color = MaterialTheme.colorScheme.primary,
                                    lineHeight = 9.sp
                                )
                            }
                        }
                    }
                }
                if (week < 5) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                }
            }
        }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

        DayBabySummaryCard(
            summary = selectedBabySummary,
            onOpenBabyTab = { onOpenBabyTabForDate(selectedDate) },
        )

        // 5. 하단 선택일 일정 패널
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedDate.format(DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN)),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                val babyAgeText = babyProfile?.let { prof ->
                    runCatching {
                        val b = LocalDate.parse(prof.birthDate.take(10))
                        val days = ChronoUnit.DAYS.between(b, selectedDate).toInt() + 1
                        when {
                            days < 1 -> null
                            days == 1 -> "👶 ${prof.name} 태어난 날 🎉"
                            days == 50 || days == 100 || days == 200 || days == 300 -> "👶 ${prof.name} ${days}일 🎉"
                            else -> "👶 ${prof.name} 생후 D+${days}일"
                        }
                    }.getOrNull()
                }
                val sub = listOfNotNull(
                    selectedHoliday,
                    selectedLunar?.let { "음력 ${it.label}" },
                    babyAgeText,
                ).joinToString(" · ")
                if (sub.isNotEmpty()) {
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selectedHoliday != null) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = { showHighlightDialog = true }) {
                    Text("배경색", fontSize = 12.sp)
                }
                TextButton(onClick = { onOpenCreateAnniversary(selectedDate) }) {
                    Text("🎂 기념일", fontSize = 12.sp)
                }
                TextButton(onClick = { onOpenCreateEvent(selectedDate) }) {
                    Text("+ 일정", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (selectedOccurrences.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "선택한 날짜에 일정이 없습니다. 우측 상단 '+ 일정'을 눌러 추가해 보세요.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(selectedOccurrences, key = { "${it.event.id}-${it.dateKey}" }) { occ ->
                    val ev = occ.event
                    val accentColor = parseColorHex(ev.colorOverride ?: calendarMap[ev.calendarId]?.color)
                    Card(
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenEditEvent(ev) },
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(accentColor)
                            )
                            Checkbox(
                                checked = ev.isCompleted,
                                onCheckedChange = { onToggleEventComplete(ev, it) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ev.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    textDecoration = if (ev.isCompleted) TextDecoration.LineThrough else null,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatDayEventTime(ev),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (!ev.location.isNullOrBlank()) {
                                    Text(
                                        text = "📍 ${ev.location} (Google 지도)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable { openGoogleMaps(context, ev.location) }
                                    )
                                }
                                if (ev.rrule.isNullOrBlank()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(
                                            onClick = { onShiftEvent(ev, 1) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp),
                                        ) {
                                            Text("내일로", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                        }
                                        TextButton(
                                            onClick = { onDuplicateEvent(ev, 7) },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.height(28.dp),
                                        ) {
                                            Text("다음주 복사", fontSize = 11.sp, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                            }
                            TextButton(onClick = { onShareEvent(ev) }) {
                                Text("공유", fontSize = 12.sp, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(72.dp)) }
            }
        }
    }

    if (showHighlightDialog) {
        DayHighlightDialog(
            dateKey = selectedDateKey,
            existing = selectedHighlight,
            onSelectColor = { colorHex ->
                showHighlightDialog = false
                onSelectDayHighlight(selectedDateKey, colorHex)
            },
            onClear = {
                showHighlightDialog = false
                selectedHighlight?.let(onClearDayHighlight)
            },
            onDismiss = { showHighlightDialog = false }
        )
    }

    if (showCreateCalendarDialog) {
        CreateCalendarDialog(
            onCreate = { name, color, kind ->
                showCreateCalendarDialog = false
                onCreateCalendar(name, color, kind)
            },
            onDismiss = { showCreateCalendarDialog = false }
        )
    }

    if (showManageCalendarsDialog) {
        ManageCalendarsDialog(
            calendars = calendars,
            currentUserId = currentUserId,
            onToggleVisibility = onToggleCalendarVisibility,
            onDeleteCalendar = onDeleteCalendar,
            onDismiss = { showManageCalendarsDialog = false }
        )
    }

    if (showYearMonthDialog) {
        YearMonthJumpDialog(
            currentMonth = currentMonth,
            onSelect = { ym ->
                onChangeMonth(ym)
                onSelectDate(ym.atDay(1))
            },
            onDismiss = { showYearMonthDialog = false }
        )
    }

    if (showSearchDialog) {
        EventSearchDialog(
            events = events,
            calendars = calendars,
            onSelectEvent = { ev, d ->
                onChangeMonth(YearMonth.from(d))
                onSelectDate(d)
                onOpenEditEvent(ev)
            },
            onDismiss = { showSearchDialog = false }
        )
    }
}

internal fun checkCanDeleteCalendar(
    calendar: CalendarEntity,
    activeCalendars: List<CalendarEntity>,
    currentUserId: String?,
): Pair<Boolean, String?> {
    val isOwner = currentUserId == null || calendar.userId == "local" || calendar.userId == currentUserId
    if (!isOwner) {
        return false to "캘린더 소유자만 삭제할 수 있습니다."
    }
    if (activeCalendars.size <= 1) {
        return false to "최소 1개의 캘린더는 유지해야 합니다."
    }
    if (calendar.isDefault) {
        return false to "기본 캘린더는 삭제할 수 없습니다."
    }
    val ownerId = currentUserId ?: calendar.userId
    if (calendar.kind == "personal" && calendar.name == "내 일정") {
        val hasOtherPersonal = activeCalendars.any {
            it.id != calendar.id && it.userId == ownerId && it.kind == "personal"
        }
        if (!hasOtherPersonal) {
            return false to "기본 개인 캘린더는 삭제할 수 없습니다."
        }
    }
    if (calendar.kind == "shared" && calendar.name == "공유 캘린더") {
        val hasOtherShared = activeCalendars.any {
            it.id != calendar.id && it.userId == ownerId && it.kind == "shared"
        }
        if (!hasOtherShared) {
            return false to "기본 공유 캘린더는 삭제할 수 없습니다."
        }
    }
    return true to null
}

@Composable
private fun ManageCalendarsDialog(
    calendars: List<CalendarEntity>,
    currentUserId: String?,
    onToggleVisibility: (CalendarEntity) -> Unit,
    onDeleteCalendar: (CalendarEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<CalendarEntity?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("캘린더 관리") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                calendars.forEach { cal ->
                    val (canDelete, deleteReason) = checkCanDeleteCalendar(cal, calendars, currentUserId)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(parseColorHex(cal.color))
                            )
                            Text(
                                text = cal.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (cal.isDefault || (deleteReason?.contains("기본") == true)) {
                                Text(
                                    text = "기본",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (canDelete) {
                                TextButton(onClick = { pendingDelete = cal }) {
                                    Text(
                                        text = "삭제",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            Switch(
                                checked = cal.isVisible,
                                onCheckedChange = { onToggleVisibility(cal) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )

    val deleteTarget = pendingDelete
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("캘린더 삭제") },
            text = {
                Text("'${deleteTarget.name}' 캘린더를 삭제하시겠습니까?\n이 캘린더에 포함된 일정도 달력과 알림에서 숨겨집니다.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCalendar(deleteTarget)
                        pendingDelete = null
                    }
                ) {
                    Text("삭제", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("취소")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DayHighlightDialog(
    dateKey: String,
    existing: DayHighlightEntity?,
    onSelectColor: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$dateKey 배경색") },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HIGHLIGHT_SWATCHES.forEach { hex ->
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(parseColorHex(hex))
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                            .clickable { onSelectColor(hex) }
                    )
                }
            }
        },
        confirmButton = {
            if (existing != null) {
                TextButton(onClick = onClear) {
                    Text("배경 지우기", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateCalendarDialog(
    onCreate: (name: String, color: String, kind: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("personal") }
    var color by remember { mutableStateOf("#4F8EF7") }
    val colorOptions = listOf("#4F8EF7", "#10B981", "#F59E0B", "#EF4444", "#8B5CF6", "#EC4899")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("새 캘린더 만들기") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("캘린더 이름") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("personal" to "개인", "family" to "가족", "shared" to "공유").forEach { (k, label) ->
                        FilterChip(
                            selected = kind == k,
                            onClick = { kind = k },
                            label = { Text(label) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    colorOptions.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(parseColorHex(hex))
                                .then(
                                    if (color == hex) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else Modifier
                                )
                                .clickable { color = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank()) onCreate(name.trim(), color, kind)
            }) { Text("생성") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

private fun formatDayEventTime(ev: EventEntity): String {
    val base = if (ev.isAllDay) {
        "종일"
    } else {
        runCatching {
            val z = ZoneId.systemDefault()
            val s = Instant.parse(ev.startAt).atZone(z).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
            val e = Instant.parse(ev.endAt).atZone(z).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
            "$s ~ $e"
        }.getOrDefault("시간 일정")
    }
    val badges = buildList {
        if (!ev.rrule.isNullOrBlank()) add("↻ 반복")
        if (ev.reminderMinutes.isNotEmpty()) add("🔔 알림")
    }.joinToString(" · ")
    return if (badges.isNotEmpty()) "$base · $badges" else base
}
