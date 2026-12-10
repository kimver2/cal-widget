package com.calwidget.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.DayHighlightEntity
import com.calwidget.data.local.EventEntity
import com.calwidget.ui.EventOccurrence
import com.calwidget.ui.MainActivity
import com.calwidget.ui.MonthCell
import com.calwidget.ui.buildMonthGrid
import com.calwidget.ui.expandEventsForRange
import com.calwidget.ui.getKoreanHoliday
import com.calwidget.ui.parseColorHex
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class CalGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = CalDatabase.getInstance(context)
        val calendars = db.calendarDao().getActiveCalendarsSnapshot()
        val visibleIds = calendars.filter { it.isVisible }.map { it.id }.toSet()
        val calendarMap = calendars.associateBy { it.id }

        val allEvents = db.eventDao().getActiveEventsSnapshot(limit = 150)
        val visibleEvents = if (visibleIds.isEmpty()) {
            allEvents
        } else {
            allEvents.filter { it.calendarId in visibleIds }
        }

        val highlights = db.dayHighlightDao().getActiveHighlightsSnapshot()
        val highlightByDate = highlights
            .filter { it.deletedAt == null && (visibleIds.isEmpty() || it.calendarId in visibleIds) }
            .associateBy { it.dateKey }

        val today = LocalDate.now()
        val currentMonth = YearMonth.from(today)
        val rawCells = buildMonthGrid(currentMonth, firstDayOfWeek = 0)
        val weeks = rawCells.chunked(7).let { allWeeks ->
            if (allWeeks.size == 6 && allWeeks[5].none { it.isCurrentMonth }) {
                allWeeks.take(5)
            } else {
                allWeeks
            }
        }
        val flatCells = weeks.flatten()
        val occurrencesByDate = if (flatCells.isEmpty()) {
            emptyMap()
        } else {
            expandEventsForRange(visibleEvents, flatCells.first().date, flatCells.last().date)
        }
        val babyLogs = runCatching { db.babyLogDao().getActiveLogsSnapshot(limit = 20) }.getOrDefault(emptyList())
        val babyStatusBanner = buildWidgetBabyBanner(babyLogs)

        provideContent {
            CalWidgetContent(
                today = today,
                currentMonth = currentMonth,
                weeks = weeks,
                occurrencesByDate = occurrencesByDate,
                highlightByDate = highlightByDate,
                calendarMap = calendarMap,
                events = visibleEvents,
                babyStatusBanner = babyStatusBanner,
            )
        }
    }
}

@Composable
private fun CalWidgetContent(
    today: LocalDate,
    currentMonth: YearMonth,
    weeks: List<List<MonthCell>>,
    occurrencesByDate: Map<String, List<EventOccurrence>>,
    highlightByDate: Map<String, DayHighlightEntity>,
    calendarMap: Map<String, CalendarEntity>,
    events: List<EventEntity>,
    babyStatusBanner: String?,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val showMonthGrid = size.height >= 190.dp && size.width >= 220.dp
    val isFullScreen = size.height >= 440.dp
    val maxEventsPerCell = when {
        size.height >= 500.dp -> 4
        size.height >= 360.dp -> 3
        size.height >= 260.dp -> 2
        else -> 1
    }
    val headerLabel = if (showMonthGrid) {
        "${currentMonth.year}년 ${currentMonth.monthValue}월"
    } else {
        today.format(DateTimeFormatter.ofPattern("yyyy.MM.dd (E)", Locale.KOREAN))
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xE6111622))
            .cornerRadius(16.dp)
            .padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerLabel,
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(buildOpenDateIntent(context, today.toString()))),
                style = TextStyle(
                    color = ColorProvider(Color(0xFFF8FAFC)),
                    fontSize = if (isFullScreen) 19.sp else 16.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = "↻",
                modifier = GlanceModifier
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clickable(actionRunCallback<RefreshWidgetAction>()),
                style = TextStyle(
                    color = ColorProvider(Color(0xFF94A3B8)),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = "+",
                modifier = GlanceModifier
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clickable(
                        actionStartActivity(
                            buildOpenDateIntent(context, today.toString(), openCreate = true)
                        )
                    ),
                style = TextStyle(
                    color = ColorProvider(Color(0xFF60A5FA)),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }

        if (!babyStatusBanner.isNullOrBlank()) {
            Text(
                text = babyStatusBanner,
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clickable(actionStartActivity(buildOpenDateIntent(context, today.toString()))),
                style = TextStyle(
                    color = ColorProvider(Color(0xFF93C5FD)),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
        }

        if (showMonthGrid) {
            Spacer(modifier = GlanceModifier.height(4.dp))
            WeekdayHeaderRow(isFullScreen = isFullScreen)
            Spacer(modifier = GlanceModifier.height(2.dp))
            FullMonthGrid(
                weeks = weeks,
                occurrencesByDate = occurrencesByDate,
                highlightByDate = highlightByDate,
                calendarMap = calendarMap,
                maxEventsPerCell = maxEventsPerCell,
                isFullScreen = isFullScreen,
                modifier = GlanceModifier.fillMaxWidth().defaultWeight()
            )
        } else {
            Spacer(modifier = GlanceModifier.height(6.dp))
            CompactEventList(events = events, maxEvents = 4)
        }
    }
}

@Composable
private fun WeekdayHeaderRow(isFullScreen: Boolean) {
    val dayLabels = listOf("일", "월", "화", "수", "목", "금", "토")
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        for (i in 0..6) {
            Text(
                text = dayLabels[i],
                modifier = GlanceModifier
                    .defaultWeight()
                    .padding(vertical = 2.dp),
                style = TextStyle(
                    color = ColorProvider(
                        when (i) {
                            0 -> Color(0xFFF87171)
                            6 -> Color(0xFF60A5FA)
                            else -> Color(0xFF94A3B8)
                        }
                    ),
                    fontSize = if (isFullScreen) 13.sp else 11.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            )
        }
    }
}

@Composable
private fun FullMonthGrid(
    weeks: List<List<MonthCell>>,
    occurrencesByDate: Map<String, List<EventOccurrence>>,
    highlightByDate: Map<String, DayHighlightEntity>,
    calendarMap: Map<String, CalendarEntity>,
    maxEventsPerCell: Int,
    isFullScreen: Boolean,
    modifier: GlanceModifier = GlanceModifier,
) {
    val context = LocalContext.current
    // Glance 컨테이너 직접 자식 수 제한(<= 10) 준수: 주 Row 최대 6개, 각 주 Row에 셀 Box 7개
    Column(modifier = modifier) {
        weeks.forEach { week ->
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .defaultWeight()
            ) {
                week.forEach { cell ->
                    val dayOccurrences = occurrencesByDate[cell.dateKey].orEmpty()
                    val holiday = getKoreanHoliday(cell.date)
                    val highlight = highlightByDate[cell.dateKey]
                    val isRedDay = cell.dayOfWeek == 0 || holiday != null
                    val isBlueDay = !isRedDay && cell.dayOfWeek == 6

                    val cellBg = when {
                        highlight != null -> parseColorHex(highlight.bgColor, Color(0x263B82F6))
                        cell.isToday -> Color(0x333B82F6)
                        cell.isCurrentMonth -> Color(0x12FFFFFF)
                        else -> Color.Transparent
                    }
                    val dateTextColor = when {
                        cell.isToday -> Color(0xFFFFFFFF)
                        !cell.isCurrentMonth -> Color(0xFF64748B)
                        isRedDay -> Color(0xFFF87171)
                        isBlueDay -> Color(0xFF60A5FA)
                        else -> Color(0xFFF8FAFC)
                    }

                    Box(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxHeight()
                            .padding(1.dp)
                    ) {
                        Column(
                            modifier = GlanceModifier
                                .fillMaxSize()
                                .background(cellBg)
                                .cornerRadius(6.dp)
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                                .clickable(actionStartActivity(buildOpenDateIntent(context, cell.dateKey))),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "${cell.date.dayOfMonth}",
                                modifier = if (cell.isToday) {
                                    GlanceModifier
                                        .background(Color(0xFF2563EB))
                                        .cornerRadius(10.dp)
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                } else {
                                    GlanceModifier.padding(horizontal = 2.dp, vertical = 1.dp)
                                },
                                style = TextStyle(
                                    color = ColorProvider(dateTextColor),
                                    fontSize = if (isFullScreen) 13.sp else 11.sp,
                                    fontWeight = if (cell.isToday) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                ),
                                maxLines = 1
                            )

                            if (holiday != null && cell.isCurrentMonth) {
                                Text(
                                    text = holiday,
                                    modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 1.dp),
                                    style = TextStyle(
                                        color = ColorProvider(Color(0xFFF87171)),
                                        fontSize = 8.sp,
                                        textAlign = TextAlign.Center
                                    ),
                                    maxLines = 1
                                )
                            }

                            dayOccurrences.take(maxEventsPerCell).forEach { occ ->
                                val rawColor = occ.event.colorOverride
                                    ?: calendarMap[occ.event.calendarId]?.color
                                val baseColor = parseColorHex(rawColor, Color(0xFF4F8EF7))
                                val chipBg = if (occ.event.isCompleted) {
                                    baseColor.copy(alpha = 0.14f)
                                } else {
                                    baseColor.copy(alpha = 0.34f)
                                }
                                val titlePrefix = if (occ.event.isCompleted) "✓ " else ""
                                Text(
                                    text = "$titlePrefix${occ.event.title}",
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 2.dp, vertical = 1.dp)
                                        .background(chipBg)
                                        .cornerRadius(4.dp),
                                    style = TextStyle(
                                        color = ColorProvider(
                                            if (occ.event.isCompleted) Color(0xFF94A3B8) else Color(0xFFF8FAFC)
                                        ),
                                        fontSize = if (isFullScreen) 10.sp else 9.sp,
                                        textAlign = TextAlign.Start
                                    ),
                                    maxLines = 1
                                )
                            }

                            if (dayOccurrences.size > maxEventsPerCell) {
                                Text(
                                    text = "+${dayOccurrences.size - maxEventsPerCell}",
                                    style = TextStyle(
                                        color = ColorProvider(Color(0xFF60A5FA)),
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactEventList(events: List<EventEntity>, maxEvents: Int) {
    val context = LocalContext.current
    if (events.isEmpty()) {
        Text(
            text = "등록된 일정/메모가 없습니다. 탭하여 추가하세요.",
            modifier = GlanceModifier
                .fillMaxWidth()
                .clickable(
                    actionStartActivity(
                        buildOpenDateIntent(context, LocalDate.now().toString(), openCreate = true)
                    )
                ),
            style = TextStyle(
                color = ColorProvider(Color(0xFFA0AEC0)),
                fontSize = 11.sp
            )
        )
        return
    }
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        events.take(maxEvents).forEach { ev ->
            val timePrefix = formatEventTimePrefix(ev)
            val locationSuffix = if (!ev.location.isNullOrBlank()) " 📍" else ""
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (ev.isCompleted) "☑" else "☐",
                    modifier = GlanceModifier
                        .padding(end = 6.dp)
                        .clickable(
                            actionRunCallback<ToggleEventCompleteAction>(
                                actionParametersOf(EventIdParamKey to ev.id)
                            )
                        ),
                    style = TextStyle(
                        color = ColorProvider(
                            if (ev.isCompleted) Color(0xFF718096) else Color(0xFF60A5FA)
                        ),
                        fontSize = 12.sp
                    )
                )
                Text(
                    text = "$timePrefix${ev.title}$locationSuffix",
                    modifier = GlanceModifier
                        .defaultWeight()
                        .clickable(actionStartActivity(buildOpenDateIntent(context, ev.startAt.take(10)))),
                    style = TextStyle(
                        color = ColorProvider(
                            if (ev.isCompleted) Color(0xFF718096) else Color(0xFFE2E8F0)
                        ),
                        fontSize = 11.sp
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

private fun buildWidgetBabyBanner(logs: List<BabyLogEntity>): String? {
    val activeSleep = logs.firstOrNull { it.deletedAt == null && it.category == "sleep" && it.endedAt == null }
    val latestFeed = logs.firstOrNull { it.deletedAt == null && (it.category == "feed" || it.category == "food") }
    val parts = mutableListOf<String>()
    if (latestFeed != null) {
        val elapsed = formatShortElapsed(latestFeed.startedAt)
        val detail = if (latestFeed.category == "feed") {
            latestFeed.amountMl?.let { " ${it}ml" } ?: ""
        } else {
            latestFeed.foodText?.let { " $it" } ?: ""
        }
        parts.add("🍼 $elapsed$detail")
    }
    if (activeSleep != null) {
        parts.add("😴 수면 중 ${formatShortElapsed(activeSleep.startedAt)}")
    }
    return if (parts.isEmpty()) null else parts.joinToString(" · ")
}

private fun formatShortElapsed(iso: String): String {
    val mins = runCatching {
        Duration.between(Instant.parse(iso), Instant.now()).toMinutes().coerceAtLeast(0)
    }.getOrDefault(0L)
    val h = mins / 60
    val m = mins % 60
    return when {
        h > 0 -> "${h}시간 ${m}분"
        m > 0 -> "${m}분"
        else -> "방금"
    }
}

private fun buildOpenDateIntent(context: Context, dateKey: String, openCreate: Boolean = false): Intent {
    val host = if (openCreate) "create" else "date"
    return Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        data = Uri.parse("calwidget://$host/$dateKey")
        putExtra(MainActivity.EXTRA_SELECTED_DATE, dateKey)
        if (openCreate) {
            putExtra(MainActivity.EXTRA_OPEN_CREATE, true)
        }
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
}

private fun formatEventTimePrefix(ev: EventEntity): String {
    if (ev.isAllDay) return ""
    return runCatching {
        val local = Instant.parse(ev.startAt)
            .atZone(ZoneId.systemDefault())
            .toLocalTime()
        "${local.format(DateTimeFormatter.ofPattern("HH:mm"))} "
    }.getOrDefault("")
}
