package com.calwidget.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calwidget.data.CalendarFeatures
import com.calwidget.data.DayBabyCareSummary
import com.calwidget.data.ParsedQuickEventKo
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

private fun parseAccentColor(hex: String?): Color {
    if (hex.isNullOrBlank()) return Color(0xFF4F8EF7)
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }
        .getOrDefault(Color(0xFF4F8EF7))
}

@Composable
fun DDayStripRow(
    events: List<EventEntity>,
    onJumpToDate: (LocalDate) -> Unit,
) {
    val ddays = remember(events) { CalendarFeatures.computeUpcomingDDays(events, limit = 3) }
    if (ddays.isEmpty()) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ddays.forEach { item ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.clickable {
                    runCatching { LocalDate.parse(item.dateKey) }.getOrNull()?.let(onJumpToDate)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = item.label,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        text = item.event.title,
                        fontSize = 11.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun QuickNaturalEventBar(
    referenceDate: LocalDate,
    onCreateQuickEvent: (ParsedQuickEventKo) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val preview = remember(input, referenceDate) {
        CalendarFeatures.parseQuickEventKo(input, referenceDate)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = {
                    Text(
                        "빠른 입력 (예: 내일 오후 3시 소아과)",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    if (preview != null) {
                        onCreateQuickEvent(preview)
                        input = ""
                    }
                },
                enabled = preview != null,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(40.dp),
            ) {
                Text("추가", fontSize = 12.sp, maxLines = 1, softWrap = false)
            }
        }
        if (preview != null) {
            val timeLabel = preview.startTime?.let {
                " ${it.format(DateTimeFormatter.ofPattern("HH:mm"))}"
            } ?: " (종일)"
            Text(
                text = "→ ${preview.date}$timeLabel · ${preview.title}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
fun YearMonthJumpDialog(
    currentMonth: YearMonth,
    onSelect: (YearMonth) -> Unit,
    onDismiss: () -> Unit,
) {
    var year by remember { mutableIntStateOf(currentMonth.year) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { year -= 1 }) { Text("◀") }
                Text("${year}년", fontWeight = FontWeight.Bold)
                TextButton(onClick = { year += 1 }) { Text("▶") }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (row in 0 until 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (col in 1..4) {
                            val month = row * 4 + col
                            val isSelected = year == currentMonth.year && month == currentMonth.monthValue
                            OutlinedButton(
                                onClick = {
                                    onSelect(YearMonth.of(year, month))
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "${month}월",
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventSearchDialog(
    events: List<EventEntity>,
    calendars: List<CalendarEntity>,
    onSelectEvent: (EventEntity, LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCalId by remember { mutableStateOf<String?>(null) }

    val matches = remember(events, query, selectedCalId) {
        CalendarFeatures.searchEvents(events, query, calendarId = selectedCalId)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("일정 검색") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("제목, 메모, 장소") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (calendars.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = selectedCalId == null,
                            onClick = { selectedCalId = null },
                            label = { Text("전체", maxLines = 1, softWrap = false) },
                        )
                        calendars.forEach { cal ->
                            FilterChip(
                                selected = selectedCalId == cal.id,
                                onClick = { selectedCalId = cal.id },
                                label = { Text(cal.name, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (matches.isEmpty()) {
                        item {
                            Text(
                                "검색 결과가 없습니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        items(matches.take(50), key = { it.event.id }) { m ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val d = runCatching { LocalDate.parse(m.dateKey) }
                                            .getOrElse { LocalDate.now() }
                                        onSelectEvent(m.event, d)
                                        onDismiss()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = m.dateKey,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    Text(
                                        text = m.event.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

@Composable
fun WeekCalendarView(
    selectedDate: LocalDate,
    firstDayOfWeek: Int,
    events: List<EventEntity>,
    calendarMap: Map<String, CalendarEntity>,
    onSelectDate: (LocalDate) -> Unit,
    onOpenEditEvent: (EventEntity) -> Unit,
) {
    val weekDates = remember(selectedDate, firstDayOfWeek) {
        val startDow = if (firstDayOfWeek == 1) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
        val start = selectedDate.with(TemporalAdjusters.previousOrSame(startDow))
        (0..6).map { start.plusDays(it.toLong()) }
    }
    val zone = ZoneId.systemDefault()
    val hmFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val today = LocalDate.now()

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 270.dp)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(weekDates, key = { it.toString() }) { day ->
            val dayEvents = events
                .filter { it.deletedAt == null && CalendarFeatures.eventLocalDate(it, zone) == day }
                .sortedWith(compareBy<EventEntity> { !it.isAllDay }.thenBy { it.startAt })
            val isSelected = day == selectedDate
            val isToday = day == today
            Surface(
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                color = if (isToday) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.06f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectDate(day) },
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = day.format(DateTimeFormatter.ofPattern("M월 d일 (E)")),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    if (dayEvents.isEmpty()) {
                        Text(
                            text = "일정 없음",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        dayEvents.forEach { ev ->
                            val color = parseAccentColor(ev.colorOverride ?: calendarMap[ev.calendarId]?.color)
                            val timeStr = if (ev.isAllDay) {
                                "종일"
                            } else {
                                runCatching { Instant.parse(ev.startAt).atZone(zone).toLocalTime().format(hmFmt) }
                                    .getOrDefault("")
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenEditEvent(ev) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(color)
                                )
                                Text(
                                    text = timeStr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = ev.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    textDecoration = if (ev.isCompleted) TextDecoration.LineThrough else null,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
fun DayBabySummaryCard(
    summary: DayBabyCareSummary,
    onOpenBabyTab: () -> Unit,
) {
    if (!summary.hasLogs) return
    val sleepH = summary.totalSleepMinutes / 60
    val sleepM = summary.totalSleepMinutes % 60
    val sleepText = if (sleepH > 0) "${sleepH}시간 ${sleepM}분" else "${sleepM}분"

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clickable(onClick = onOpenBabyTab),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "🍼 수유 ${summary.totalFeedMl}ml (${summary.feedCount}회) · 수면 $sleepText" +
                    (summary.latestTemp?.let { " · 🌡️ ${it}°C" } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "육아일지 →",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
