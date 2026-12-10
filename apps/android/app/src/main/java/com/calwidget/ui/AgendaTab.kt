package com.calwidget.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class AgendaItem(
    val event: EventEntity,
    val displayDate: LocalDate,
)

@Composable
fun AgendaTab(
    calendars: List<CalendarEntity>,
    events: List<EventEntity>,
    onToggleComplete: (EventEntity, Boolean) -> Unit,
    onOpenEditEvent: (EventEntity) -> Unit,
    onShareEvent: (EventEntity) -> Unit,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    val today = remember { LocalDate.now() }
    val visibleCalendarIds = remember(calendars) {
        calendars.filter { it.isVisible }.map { it.id }.toSet()
    }
    val calendarMap = remember(calendars) { calendars.associateBy { it.id } }

    val groupedByMonth = remember(events, visibleCalendarIds, calendars, searchQuery, today) {
        val q = searchQuery.trim().lowercase()
        events.mapNotNull { ev ->
            val calOk = calendars.isEmpty() || ev.calendarId in visibleCalendarIds
            val queryOk = q.isEmpty() ||
                ev.title.lowercase().contains(q) ||
                ev.description.lowercase().contains(q) ||
                (ev.location?.lowercase()?.contains(q) == true)
            if (!calOk || !queryOk) return@mapNotNull null

            val displayDate = resolveAgendaDisplayDate(ev, today) ?: return@mapNotNull null
            AgendaItem(event = ev, displayDate = displayDate)
        }
            .sortedWith(compareBy<AgendaItem>({ it.displayDate }, { it.event.startAt }))
            .groupBy { YearMonth.from(it.displayDate) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            label = { Text("일정 검색") },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (groupedByMonth.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (searchQuery.isBlank()) "다가오는 일정이 없습니다." else "검색 결과가 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groupedByMonth.forEach { (yearMonth, monthItems) ->
                    item(key = "header-$yearMonth") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${yearMonth.year}년 ${yearMonth.monthValue}월",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                            Text(
                                text = "${monthItems.size}건",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    items(monthItems, key = { it.event.id }) { item ->
                        val ev = item.event
                        val accentColor = parseColorHex(ev.colorOverride ?: calendarMap[ev.calendarId]?.color)
                        val calName = calendarMap[ev.calendarId]?.name ?: "내 일정"
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenEditEvent(ev) }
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
                                        .height(36.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(accentColor)
                                )
                                Checkbox(
                                    checked = ev.isCompleted,
                                    onCheckedChange = { onToggleComplete(ev, it) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ev.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        textDecoration = if (ev.isCompleted) TextDecoration.LineThrough else null
                                    )
                                    Text(
                                        text = "${formatAgendaDate(ev, item.displayDate)} · $calName",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFeatureSettings = "tnum"
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!ev.location.isNullOrBlank()) {
                                        Text(
                                            text = "${ev.location} · 지도 열기",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.clickable { openGoogleMaps(context, ev.location) }
                                        )
                                    }
                                }
                                TextButton(onClick = { onShareEvent(ev) }) {
                                    Text("공유")
                                }
                            }
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(96.dp)) }
            }
        }
    }
}

private fun resolveAgendaDisplayDate(ev: EventEntity, today: LocalDate): LocalDate? {
    val startDate = parseEventLocalDate(ev.startAt, ev.isAllDay) ?: return null
    val endDate = parseEventLocalDate(ev.endAt, ev.isAllDay) ?: startDate
    val isYearly = ev.rrule?.contains("FREQ=YEARLY", ignoreCase = true) == true

    if (isYearly && startDate.isBefore(today)) {
        val month = startDate.monthValue
        val day = startDate.dayOfMonth
        val thisYearDate = safeYearlyDate(today.year, month, day)
        return if (!thisYearDate.isBefore(today)) {
            thisYearDate
        } else {
            safeYearlyDate(today.year + 1, month, day)
        }
    }

    if (endDate.isBefore(today)) {
        return null
    }
    return if (startDate.isBefore(today)) today else startDate
}

private fun safeYearlyDate(year: Int, month: Int, dayOfMonth: Int): LocalDate {
    val ym = YearMonth.of(year, month)
    return LocalDate.of(year, month, dayOfMonth.coerceAtMost(ym.lengthOfMonth()))
}

private fun parseEventLocalDate(iso: String, isAllDay: Boolean): LocalDate? {
    if (isAllDay) {
        return runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()
    }
    return runCatching {
        Instant.parse(iso).atZone(ZoneId.systemDefault()).toLocalDate()
    }.getOrElse {
        runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()
    }
}

private fun formatAgendaDate(ev: EventEntity, displayDate: LocalDate): String {
    val isYearly = ev.rrule?.contains("FREQ=YEARLY", ignoreCase = true) == true
    if (ev.isAllDay) {
        val suffix = if (isYearly) " (종일 · 매년 반복)" else " (종일)"
        return "${displayDate}$suffix"
    }
    return runCatching {
        Instant.parse(ev.startAt)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
    }.getOrDefault(displayDate.toString())
}
