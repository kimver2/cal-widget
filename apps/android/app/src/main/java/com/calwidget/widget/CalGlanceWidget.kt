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
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import com.calwidget.ui.MainActivity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class CalGlanceWidget : GlanceAppWidget() {

    companion object {
        private val SMALL_SIZE = DpSize(180.dp, 120.dp)
        private val MEDIUM_SIZE = DpSize(250.dp, 180.dp)
        private val LARGE_SIZE = DpSize(300.dp, 260.dp)
    }

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(SMALL_SIZE, MEDIUM_SIZE, LARGE_SIZE)
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = CalDatabase.getInstance(context)
        val calendars = db.calendarDao().getActiveCalendarsSnapshot()
        val visibleIds = calendars.filter { it.isVisible }.map { it.id }.toSet()
        val allEvents = db.eventDao().getActiveEventsSnapshot(limit = 40)
        val visibleEvents = if (visibleIds.isEmpty()) {
            allEvents
        } else {
            allEvents.filter { it.calendarId in visibleIds }
        }
        val today = LocalDate.now()
        val todayLabel = today.format(DateTimeFormatter.ofPattern("yyyy.MM.dd (E)"))

        provideContent {
            CalWidgetContent(
                today = today,
                todayLabel = todayLabel,
                events = visibleEvents,
            )
        }
    }
}

@Composable
private fun CalWidgetContent(
    today: LocalDate,
    todayLabel: String,
    events: List<EventEntity>,
) {
    val size = LocalSize.current
    val showMiniMonth = size.height >= 240.dp && size.width >= 280.dp
    val maxEvents = when {
        showMiniMonth -> 5
        size.height >= 170.dp -> 7
        else -> 4
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(Color(0xD912161E))
            .padding(12.dp)
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = todayLabel,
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

        if (showMiniMonth) {
            Spacer(modifier = GlanceModifier.height(6.dp))
            MiniWeekStrip(today = today, events = events)
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        if (events.isEmpty()) {
            Text(
                text = "등록된 일정/메모가 없습니다. 탭하여 추가하세요.",
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity<MainActivity>()),
                style = TextStyle(
                    color = ColorProvider(Color(0xFFA0AEC0)),
                    fontSize = 12.sp
                )
            )
        } else {
            events.take(maxEvents).forEach { ev ->
                val timePrefix = formatEventTimePrefix(ev)
                val locationSuffix = if (!ev.location.isNullOrBlank()) " 📍" else ""
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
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
                            fontSize = 13.sp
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
                            fontSize = 12.sp
                        ),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniWeekStrip(today: LocalDate, events: List<EventEntity>) {
    val eventDates = events.map { it.startAt.take(10) }.toSet()
    val startOfWeek = today.minusDays((today.dayOfWeek.value % 7).toLong())
    val dayLabels = listOf("일", "월", "화", "수", "목", "금", "토")

    Column(modifier = GlanceModifier.fillMaxWidth()) {
        Row(modifier = GlanceModifier.fillMaxWidth()) {
            for (i in 0..6) {
                val date = startOfWeek.plusDays(i.toLong())
                val isToday = date == today
                val hasEvent = date.toString() in eventDates
                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = dayLabels[i],
                        style = TextStyle(
                            color = ColorProvider(
                                when (i) {
                                    0 -> Color(0xFFF87171)
                                    6 -> Color(0xFF60A5FA)
                                    else -> Color(0xFFA0AEC0)
                                }
                            ),
                            fontSize = 10.sp
                        )
                    )
                    Spacer(modifier = GlanceModifier.height(2.dp))
                    Text(
                        text = if (hasEvent) "${date.dayOfMonth}•" else "${date.dayOfMonth}",
                        style = TextStyle(
                            color = ColorProvider(
                                if (isToday) Color(0xFF60A5FA) else Color(0xFFF3F6FC)
                            ),
                            fontSize = 11.sp,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal
                        )
                    )
                }
                if (i < 6) Spacer(modifier = GlanceModifier.width(2.dp))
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
