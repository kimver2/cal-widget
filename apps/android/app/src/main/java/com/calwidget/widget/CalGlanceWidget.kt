package com.calwidget.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import com.calwidget.ui.MainActivity
import com.calwidget.ui.MonthCell
import com.calwidget.ui.buildMonthGrid
import com.calwidget.ui.expandEventsForRange
import com.calwidget.ui.getKoreanHoliday
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class CalGlanceWidget : GlanceAppWidget() {

    companion object {
        private val SMALL_SIZE = DpSize(180.dp, 120.dp)
        private val MEDIUM_SIZE = DpSize(250.dp, 200.dp)
        private val LARGE_SIZE = DpSize(300.dp, 280.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(SMALL_SIZE, MEDIUM_SIZE, LARGE_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = CalDatabase.getInstance(context)
        val calendars = db.calendarDao().getActiveCalendarsSnapshot()
        val visibleIds = calendars.filter { it.isVisible }.map { it.id }.toSet()
        val allEvents = db.eventDao().getActiveEventsSnapshot(limit = 100)
        val visibleEvents = if (visibleIds.isEmpty()) {
            allEvents
        } else {
            allEvents.filter { it.calendarId in visibleIds }
        }
        val today = LocalDate.now()
        val currentMonth = YearMonth.from(today)
        val rawCells = buildMonthGrid(currentMonth, firstDayOfWeek = 0)
        // 해당 월의 마지막 날이 5주차 안에 끝나면 5주(35칸)만 사용해 위젯 공간 확보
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
        val eventDates = occurrencesByDate.filterValues { it.isNotEmpty() }.keys

        provideContent {
            CalWidgetContent(
                today = today,
                currentMonth = currentMonth,
                weeks = weeks,
                eventDates = eventDates,
                events = visibleEvents,
            )
        }
    }
}

@Composable
private fun CalWidgetContent(
    today: LocalDate,
    currentMonth: YearMonth,
    weeks: List<List<MonthCell>>,
    eventDates: Set<String>,
    events: List<EventEntity>,
) {
    val size = LocalSize.current
    val showMonthGrid = size.height >= 190.dp && size.width >= 240.dp
    val showEventsBelowGrid = size.height >= 270.dp
    val headerLabel = if (showMonthGrid) {
        "${currentMonth.year}년 ${currentMonth.monthValue}월"
    } else {
        today.format(DateTimeFormatter.ofPattern("yyyy.MM.dd (E)"))
    }
    val maxEvents = when {
        showMonthGrid && showEventsBelowGrid -> 3
        showMonthGrid -> 0
        else -> 4
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xD912161E))
            .padding(10.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = headerLabel,
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity<MainActivity>()),
                style = TextStyle(
                    color = ColorProvider(Color(0xFFF3F6FC)),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = "↻",
                modifier = GlanceModifier
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clickable(actionRunCallback<RefreshWidgetAction>()),
                style = TextStyle(
                    color = ColorProvider(Color(0xFFA0AEC0)),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            )
            Text(
                text = "+",
                modifier = GlanceModifier
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clickable(actionStartActivity<MainActivity>()),
                style = TextStyle(
                    color = ColorProvider(Color(0xFF60A5FA)),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }

        if (showMonthGrid) {
            Spacer(modifier = GlanceModifier.height(4.dp))
            MiniMonthGrid(weeks = weeks, eventDates = eventDates)
        }

        if (maxEvents > 0) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            if (events.isEmpty()) {
                Text(
                    text = "등록된 일정/메모가 없습니다. 탭하여 추가하세요.",
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity<MainActivity>()),
                    style = TextStyle(
                        color = ColorProvider(Color(0xFFA0AEC0)),
                        fontSize = 11.sp
                    )
                )
            } else {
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
                                .clickable(actionStartActivity<MainActivity>()),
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
    }
}

@Composable
private fun MiniMonthGrid(
    weeks: List<List<MonthCell>>,
    eventDates: Set<String>,
) {
    val dayLabels = listOf("일", "월", "화", "수", "목", "금", "토")

    // Glance는 단일 컨테이너 직접 자식 수가 최대 10개로 제한되므로 요일 헤더 1행 + 주 5~6행(<=7)만 배치
    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            for (i in 0..6) {
                Text(
                    text = dayLabels[i],
                    modifier = GlanceModifier
                        .defaultWeight()
                        .padding(vertical = 1.dp),
                    style = TextStyle(
                        color = ColorProvider(
                            when (i) {
                                0 -> Color(0xFFF87171)
                                6 -> Color(0xFF60A5FA)
                                else -> Color(0xFFA0AEC0)
                            }
                        ),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                )
            }
        }

        weeks.forEach { week ->
            Row(modifier = GlanceModifier.fillMaxWidth()) {
                week.forEach { cell ->
                    val hasEvent = cell.dateKey in eventDates
                    val isHoliday = getKoreanHoliday(cell.date) != null
                    val textColor = when {
                        cell.isToday -> Color(0xFFFFFFFF)
                        !cell.isCurrentMonth -> Color(0xFF4A5568)
                        cell.dayOfWeek == 0 || isHoliday -> Color(0xFFF87171)
                        cell.dayOfWeek == 6 -> Color(0xFF60A5FA)
                        else -> Color(0xFFF3F6FC)
                    }
                    val cellBg = if (cell.isToday) Color(0xFF2563EB) else Color.Transparent

                    Column(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .padding(horizontal = 1.dp, vertical = 2.dp)
                            .background(cellBg)
                            .cornerRadius(6.dp)
                            .clickable(actionStartActivity<MainActivity>()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (hasEvent) "${cell.date.dayOfMonth}•" else "${cell.date.dayOfMonth}",
                            style = TextStyle(
                                color = ColorProvider(textColor),
                                fontSize = 11.sp,
                                fontWeight = if (cell.isToday) FontWeight.Bold else FontWeight.Normal,
                                textAlign = TextAlign.Center
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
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
