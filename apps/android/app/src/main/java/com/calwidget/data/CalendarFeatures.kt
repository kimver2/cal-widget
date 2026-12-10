package com.calwidget.data

import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.EventEntity
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

data class EventCategoryPreset(val icon: String, val label: String)

data class EventSearchMatch(
    val event: EventEntity,
    val dateKey: String,
)

data class UpcomingDDay(
    val event: EventEntity,
    val dateKey: String,
    val daysLeft: Int,
    val label: String,
)

data class DayBabyCareSummary(
    val dateKey: String,
    val totalFeedMl: Int,
    val feedCount: Int,
    val totalSleepMinutes: Int,
    val hasFever: Boolean,
    val latestTemp: Double?,
    val hasLogs: Boolean,
)

data class ParsedQuickEventKo(
    val title: String,
    val date: LocalDate,
    val startTime: LocalTime?,
    val endTime: LocalTime?,
    val isAllDay: Boolean,
)

data class ParsedIcsEvent(
    val title: String,
    val description: String,
    val location: String?,
    val startAt: String,
    val endAt: String,
    val isAllDay: Boolean,
    val rrule: String?,
)

object CalendarFeatures {
    val EVENT_CATEGORY_PRESETS = listOf(
        EventCategoryPreset("🏥", "병원"),
        EventCategoryPreset("💉", "예방접종"),
        EventCategoryPreset("✈️", "여행"),
        EventCategoryPreset("🎂", "가족행사"),
        EventCategoryPreset("💼", "업무"),
        EventCategoryPreset("🛒", "장보기"),
        EventCategoryPreset("🍼", "육아"),
    )

    fun applyCategoryPresetToTitle(title: String, icon: String): String {
        var cleaned = title.trim()
        for (preset in EVENT_CATEGORY_PRESETS) {
            if (cleaned.startsWith("${preset.icon} ")) {
                cleaned = cleaned.removePrefix("${preset.icon} ").trimStart()
                break
            } else if (cleaned.startsWith(preset.icon)) {
                cleaned = cleaned.removePrefix(preset.icon).trimStart()
                break
            }
        }
        return if (cleaned.isEmpty()) "$icon " else "$icon $cleaned"
    }

    fun eventLocalDate(event: EventEntity, zone: ZoneId = ZoneId.systemDefault()): LocalDate {
        if (event.isAllDay) {
            return runCatching { LocalDate.parse(event.startAt.take(10)) }
                .getOrElse { LocalDate.now() }
        }
        return runCatching {
            Instant.parse(event.startAt).atZone(zone).toLocalDate()
        }.getOrElse {
            runCatching { LocalDate.parse(event.startAt.take(10)) }.getOrElse { LocalDate.now() }
        }
    }

    fun searchEvents(
        events: List<EventEntity>,
        query: String,
        calendarId: String? = null,
        fromDate: LocalDate? = null,
        toDate: LocalDate? = null,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<EventSearchMatch> {
        val q = query.trim().lowercase()
        return events
            .asSequence()
            .filter { it.deletedAt == null }
            .filter { calendarId.isNullOrBlank() || it.calendarId == calendarId }
            .map { ev -> EventSearchMatch(ev, eventLocalDate(ev, zone).toString()) }
            .filter { match ->
                val d = runCatching { LocalDate.parse(match.dateKey) }.getOrNull() ?: return@filter false
                if (fromDate != null && d.isBefore(fromDate)) return@filter false
                if (toDate != null && d.isAfter(toDate)) return@filter false
                if (q.isEmpty()) return@filter true
                val hay = listOfNotNull(
                    match.event.title,
                    match.event.description,
                    match.event.location,
                    match.event.locationAddress,
                ).joinToString(" ").lowercase()
                hay.contains(q)
            }
            .sortedBy { it.event.startAt }
            .toList()
    }

    fun computeUpcomingDDays(
        events: List<EventEntity>,
        today: LocalDate = LocalDate.now(),
        limit: Int = 3,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<UpcomingDDay> {
        return events
            .asSequence()
            .filter { it.deletedAt == null && !it.isCompleted }
            .mapNotNull { ev ->
                val d = eventLocalDate(ev, zone)
                val diff = ChronoUnit.DAYS.between(today, d).toInt()
                if (diff < 0) return@mapNotNull null
                val label = if (diff == 0) "D-Day" else "D-$diff"
                UpcomingDDay(ev, d.toString(), diff, label)
            }
            .sortedWith(compareBy<UpcomingDDay> { it.daysLeft }.thenBy { it.event.startAt })
            .take(limit.coerceAtLeast(0))
            .toList()
    }

    fun summarizeDayBabyCare(
        babyLogs: List<BabyLogEntity>,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): DayBabyCareSummary {
        var totalFeedMl = 0
        var feedCount = 0
        var totalSleepMins = 0
        var latestTemp: Double? = null
        var hasLogs = false

        for (log in babyLogs) {
            if (log.deletedAt != null) continue
            val d = runCatching { Instant.parse(log.startedAt).atZone(zone).toLocalDate() }.getOrNull()
                ?: continue
            if (d != date) continue
            hasLogs = true
            when (log.category) {
                "feed" -> {
                    feedCount += 1
                    totalFeedMl += log.amountMl ?: 0
                }
                "sleep" -> {
                    if (log.endedAt != null) {
                        val mins = runCatching {
                            Duration.between(Instant.parse(log.startedAt), Instant.parse(log.endedAt))
                                .toMinutes()
                                .coerceAtLeast(0)
                                .toInt()
                        }.getOrDefault(0)
                        totalSleepMins += mins
                    }
                }
                "temp" -> {
                    if (log.temperature != null) {
                        latestTemp = log.temperature
                    }
                }
            }
        }

        return DayBabyCareSummary(
            dateKey = date.toString(),
            totalFeedMl = totalFeedMl,
            feedCount = feedCount,
            totalSleepMinutes = totalSleepMins,
            hasFever = (latestTemp ?: 0.0) >= 38.0,
            latestTemp = latestTemp,
            hasLogs = hasLogs,
        )
    }

    fun parseQuickEventKo(
        rawInput: String,
        referenceDate: LocalDate = LocalDate.now(),
    ): ParsedQuickEventKo? {
        var working = rawInput.trim()
        if (working.isEmpty()) return null

        var targetDate = referenceDate
        var dateMatched = false

        when {
            working.contains("모레") -> {
                targetDate = referenceDate.plusDays(2)
                working = working.replace("모레", " ")
                dateMatched = true
            }
            working.contains("내일") -> {
                targetDate = referenceDate.plusDays(1)
                working = working.replace("내일", " ")
                dateMatched = true
            }
            working.contains("오늘") -> {
                targetDate = referenceDate
                working = working.replace("오늘", " ")
                dateMatched = true
            }
        }

        if (!dateMatched) {
            val nextWeekMatch = Regex("다음\\s*주\\s*([월화수목금토일])요일?").find(working)
            if (nextWeekMatch != null) {
                val dow = when (nextWeekMatch.groupValues[1]) {
                    "월" -> DayOfWeek.MONDAY
                    "화" -> DayOfWeek.TUESDAY
                    "수" -> DayOfWeek.WEDNESDAY
                    "목" -> DayOfWeek.THURSDAY
                    "금" -> DayOfWeek.FRIDAY
                    "토" -> DayOfWeek.SATURDAY
                    else -> DayOfWeek.SUNDAY
                }
                val mondayThisWeek = referenceDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                targetDate = mondayThisWeek.plusWeeks(1).with(TemporalAdjusters.nextOrSame(dow))
                working = working.removeRange(nextWeekMatch.range)
                dateMatched = true
            }
        }

        if (!dateMatched) {
            val mdMatch = Regex("(\\d{1,2})\\s*/\\s*(\\d{1,2})").find(working)
            if (mdMatch != null) {
                val m = mdMatch.groupValues[1].toIntOrNull()
                val d = mdMatch.groupValues[2].toIntOrNull()
                if (m in 1..12 && d in 1..31) {
                    runCatching { LocalDate.of(referenceDate.year, m!!, d!!) }.getOrNull()?.let {
                        targetDate = it
                        working = working.removeRange(mdMatch.range)
                    }
                }
            }
        }

        var startTime: LocalTime? = null
        val koTimeMatch = Regex("(오전|오후)?\\s*(\\d{1,2})시(?:\\s*(반|(\\d{1,2})분))?").find(working)
        if (koTimeMatch != null) {
            val period = koTimeMatch.groupValues[1]
            var hour = koTimeMatch.groupValues[2].toIntOrNull() ?: 9
            val minPart = koTimeMatch.groupValues[3]
            val minute = when {
                minPart == "반" -> 30
                koTimeMatch.groupValues[4].isNotEmpty() -> koTimeMatch.groupValues[4].toIntOrNull() ?: 0
                else -> 0
            }.coerceIn(0, 59)
            if (period == "오후" && hour in 1..11) hour += 12
            if (period == "오전" && hour == 12) hour = 0
            startTime = LocalTime.of(hour.coerceIn(0, 23), minute)
            working = working.removeRange(koTimeMatch.range)
        } else {
            val colonTimeMatch = Regex("\\b(\\d{1,2}):(\\d{2})\\b").find(working)
            if (colonTimeMatch != null) {
                val hour = (colonTimeMatch.groupValues[1].toIntOrNull() ?: 9).coerceIn(0, 23)
                val minute = (colonTimeMatch.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
                startTime = LocalTime.of(hour, minute)
                working = working.removeRange(colonTimeMatch.range)
            }
        }

        val cleanTitle = working.replace(Regex("\\s+"), " ").trim()
        if (cleanTitle.isEmpty()) return null

        val endTime = startTime?.plusHours(1)
        return ParsedQuickEventKo(
            title = cleanTitle,
            date = targetDate,
            startTime = startTime,
            endTime = endTime,
            isAllDay = startTime == null,
        )
    }

    private fun escapeIcs(raw: String): String = raw
        .replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace(";", "\\;")
        .replace(",", "\\,")

    private fun unescapeIcs(raw: String): String = raw
        .replace("\\n", "\n")
        .replace("\\N", "\n")
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")

    private fun formatUtcIcs(iso: String): String {
        val instant = runCatching { Instant.parse(iso) }.getOrElse { Instant.now() }
        return DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC)
            .format(instant)
    }

    fun exportEventsToIcs(events: List<EventEntity>, calendarName: String = "CalWidget"): String {
        val sb = StringBuilder()
        sb.appendLine("BEGIN:VCALENDAR")
        sb.appendLine("VERSION:2.0")
        sb.appendLine("PRODID:-//CalWidget//Android//KO")
        sb.appendLine("X-WR-CALNAME:${escapeIcs(calendarName)}")

        for (ev in events.filter { it.deletedAt == null }) {
            sb.appendLine("BEGIN:VEVENT")
            sb.appendLine("UID:${ev.id}@calwidget")
            sb.appendLine("DTSTAMP:${formatUtcIcs(ev.updatedAt.ifBlank { ev.createdAt })}")
            if (ev.isAllDay) {
                val startKey = ev.startAt.take(10).replace("-", "")
                val endDate = runCatching { LocalDate.parse(ev.endAt.take(10)).plusDays(1) }
                    .getOrElse { LocalDate.now().plusDays(1) }
                sb.appendLine("DTSTART;VALUE=DATE:$startKey")
                sb.appendLine("DTEND;VALUE=DATE:${endDate.toString().replace("-", "")}")
            } else {
                sb.appendLine("DTSTART:${formatUtcIcs(ev.startAt)}")
                sb.appendLine("DTEND:${formatUtcIcs(ev.endAt)}")
            }
            sb.appendLine("SUMMARY:${escapeIcs(ev.title)}")
            if (ev.description.isNotBlank()) {
                sb.appendLine("DESCRIPTION:${escapeIcs(ev.description)}")
            }
            if (!ev.location.isNullOrBlank()) {
                sb.appendLine("LOCATION:${escapeIcs(ev.location)}")
            }
            if (!ev.rrule.isNullOrBlank()) {
                sb.appendLine("RRULE:${ev.rrule}")
            }
            sb.appendLine("END:VEVENT")
        }

        sb.appendLine("END:VCALENDAR")
        return sb.toString()
    }

    private fun parseIcsDateTime(raw: String, isDateParam: Boolean): Pair<String, Boolean>? {
        val v = raw.trim()
        if (isDateParam || Regex("^\\d{8}$").matches(v)) {
            val d = runCatching {
                LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE)
            }.getOrNull() ?: return null
            val iso = d.atStartOfDay().toInstant(ZoneOffset.UTC).toString()
            return iso to true
        }
        val m = Regex("^(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(\\d{2})(Z)?$").matchEntire(v)
            ?: return null
        val (y, mo, day, h, mi, s, z) = m.destructured
        val ldt = runCatching {
            LocalDateTime.of(y.toInt(), mo.toInt(), day.toInt(), h.toInt(), mi.toInt(), s.toInt())
        }.getOrNull() ?: return null
        val instant = if (z == "Z") {
            ldt.toInstant(ZoneOffset.UTC)
        } else {
            ldt.atZone(ZoneId.systemDefault()).toInstant()
        }
        return instant.toString() to false
    }

    fun parseIcsEvents(icsText: String): List<ParsedIcsEvent> {
        val unfolded = icsText.replace(Regex("\\r?\\n[ \\t]"), "")
        val lines = unfolded.split(Regex("\\r?\\n"))

        val results = mutableListOf<ParsedIcsEvent>()
        var inEvent = false
        var title = ""
        var description = ""
        var location: String? = null
        var startAt: String? = null
        var endAt: String? = null
        var isAllDay = false
        var rrule: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line == "BEGIN:VEVENT") {
                inEvent = true
                title = ""
                description = ""
                location = null
                startAt = null
                endAt = null
                isAllDay = false
                rrule = null
                continue
            }
            if (line == "END:VEVENT") {
                if (inEvent && startAt != null) {
                    val startInstant = Instant.parse(startAt)
                    val resolvedEnd = when {
                        endAt == null && isAllDay -> startInstant.plusSeconds(86_399).toString()
                        endAt == null -> startInstant.plusSeconds(3_600).toString()
                        isAllDay -> {
                            val endInstant = Instant.parse(endAt)
                            if (endInstant.isAfter(startInstant)) endInstant.minusSeconds(1).toString() else endAt!!
                        }
                        else -> endAt!!
                    }
                    results.add(
                        ParsedIcsEvent(
                            title = title.ifBlank { "가져온 일정" },
                            description = description,
                            location = location,
                            startAt = startAt!!,
                            endAt = resolvedEnd,
                            isAllDay = isAllDay,
                            rrule = rrule,
                        )
                    )
                }
                inEvent = false
                continue
            }
            if (!inEvent) continue
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) continue
            val propPart = line.substring(0, colonIdx)
            val valuePart = line.substring(colonIdx + 1)
            val parts = propPart.split(';')
            val propName = parts.first().uppercase()
            val isDateParam = parts.drop(1).any { it.equals("VALUE=DATE", ignoreCase = true) }

            when (propName) {
                "SUMMARY" -> title = unescapeIcs(valuePart)
                "DESCRIPTION" -> description = unescapeIcs(valuePart)
                "LOCATION" -> location = unescapeIcs(valuePart).trim().ifBlank { null }
                "RRULE" -> rrule = valuePart.trim().ifBlank { null }
                "DTSTART" -> {
                    val parsed = parseIcsDateTime(valuePart, isDateParam)
                    if (parsed != null) {
                        startAt = parsed.first
                        isAllDay = parsed.second
                    }
                }
                "DTEND" -> {
                    val parsed = parseIcsDateTime(valuePart, isDateParam)
                    if (parsed != null) {
                        endAt = parsed.first
                    }
                }
            }
        }
        return results
    }
}
