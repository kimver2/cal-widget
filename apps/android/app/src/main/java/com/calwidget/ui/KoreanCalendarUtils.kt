package com.calwidget.ui

import android.icu.util.ChineseCalendar
import androidx.compose.ui.graphics.Color
import com.calwidget.data.local.EventEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Calendar as JavaCalendar

data class MonthCell(
    val date: LocalDate,
    val dateKey: String,
    val isCurrentMonth: Boolean,
    val isToday: Boolean,
    val dayOfWeek: Int, // 0=일 .. 6=토
)

data class LunarInfo(
    val month: Int,
    val day: Int,
    val isLeapMonth: Boolean,
    val label: String,
)

data class EventOccurrence(
    val event: EventEntity,
    val dateKey: String,
    val startMillis: Long,
)

private val SOLAR_HOLIDAYS = mapOf(
    "01-01" to "신정",
    "03-01" to "삼일절",
    "05-05" to "어린이날",
    "06-06" to "현충일",
    "08-15" to "광복절",
    "10-03" to "개천절",
    "10-09" to "한글날",
    "12-25" to "성탄절",
)

private val DAY_CODE_TO_SUNDAY_IDX = mapOf(
    "SU" to 0, "MO" to 1, "TU" to 2, "WE" to 3, "TH" to 4, "FR" to 5, "SA" to 6
)

fun LocalDate.sundayBasedDayOfWeek(): Int = this.dayOfWeek.value % 7

fun buildMonthGrid(yearMonth: YearMonth, firstDayOfWeek: Int = 0): List<MonthCell> {
    val firstOfMonth = yearMonth.atDay(1)
    val firstDow = firstOfMonth.sundayBasedDayOfWeek()
    val leadingDays = (firstDow - firstDayOfWeek + 7) % 7
    val gridStart = firstOfMonth.minusDays(leadingDays.toLong())
    val today = LocalDate.now()

    return (0 until 42).map { idx ->
        val date = gridStart.plusDays(idx.toLong())
        MonthCell(
            date = date,
            dateKey = date.toString(),
            isCurrentMonth = date.year == yearMonth.year && date.monthValue == yearMonth.monthValue,
            isToday = date == today,
            dayOfWeek = date.sundayBasedDayOfWeek(),
        )
    }
}

fun getLunarDate(date: LocalDate): LunarInfo? = runCatching {
    val cal = ChineseCalendar()
    cal.set(JavaCalendar.YEAR, date.year)
    cal.set(JavaCalendar.MONTH, date.monthValue - 1)
    cal.set(JavaCalendar.DAY_OF_MONTH, date.dayOfMonth)
    val lunarMonth = cal.get(JavaCalendar.MONTH) + 1
    val lunarDay = cal.get(JavaCalendar.DAY_OF_MONTH)
    val isLeap = cal.get(JavaCalendar.IS_LEAP_MONTH) == 1
    LunarInfo(
        month = lunarMonth,
        day = lunarDay,
        isLeapMonth = isLeap,
        label = "${if (isLeap) "윤" else ""}$lunarMonth.$lunarDay"
    )
}.getOrNull()

fun getKoreanHoliday(date: LocalDate): String? {
    val solarKey = date.toString().substring(5)
    val solarName = SOLAR_HOLIDAYS[solarKey]
    var lunarName: String? = null

    val lunar = getLunarDate(date)
    if (lunar != null && !lunar.isLeapMonth) {
        lunarName = when {
            lunar.month == 1 && lunar.day == 1 -> "설날"
            lunar.month == 1 && lunar.day == 2 -> "설날 연휴"
            lunar.month == 4 && lunar.day == 8 -> "부처님오신날"
            lunar.month == 8 && lunar.day == 14 -> "추석 연휴"
            lunar.month == 8 && lunar.day == 15 -> "추석"
            lunar.month == 8 && lunar.day == 16 -> "추석 연휴"
            else -> null
        }
    }

    if (lunarName == null) {
        val nextLunar = getLunarDate(date.plusDays(1))
        if (nextLunar != null && !nextLunar.isLeapMonth && nextLunar.month == 1 && nextLunar.day == 1) {
            lunarName = "설날 연휴"
        }
    }

    return when {
        solarName != null && lunarName != null -> "$solarName · $lunarName"
        solarName != null -> solarName
        else -> lunarName
    }
}

fun expandEventsForRange(
    events: List<EventEntity>,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
): Map<String, List<EventOccurrence>> {
    val active = events.filter { it.deletedAt == null }
    val activeParentIds = active.map { it.id }.toSet()

    val exceptionsByParent = mutableMapOf<String, MutableList<EventEntity>>()
    val cancelledKeysByParent = mutableMapOf<String, MutableSet<String>>()

    for (ev in events) {
        val parentId = ev.recurrenceId ?: continue
        val origStart = ev.originalStartAt ?: continue
        if (parentId !in activeParentIds) continue
        cancelledKeysByParent.getOrPut(parentId) { mutableSetOf() }.add(origStart.take(10))
        if (ev.deletedAt == null) {
            exceptionsByParent.getOrPut(parentId) { mutableListOf() }.add(ev)
        }
    }

    val result = mutableMapOf<String, MutableList<EventOccurrence>>()
    val zone = ZoneId.systemDefault()

    for (ev in active) {
        if (ev.recurrenceId != null) continue
        val cancelledDates = cancelledKeysByParent[ev.id].orEmpty()
        val exdates = ev.exdates.map { it.take(10) }.toSet()

        if (ev.rrule.isNullOrBlank()) {
            addSingleOrMultiDayOccurrences(ev, rangeStart, rangeEnd, zone, result)
        } else {
            expandRecurringOccurrences(ev, rangeStart, rangeEnd, zone, exdates + cancelledDates, result)
        }

        for (exc in exceptionsByParent[ev.id].orEmpty()) {
            addSingleOrMultiDayOccurrences(exc, rangeStart, rangeEnd, zone, result)
        }
    }

    return result.mapValues { (_, list) -> list.sortedBy { it.startMillis } }
}

private fun addSingleOrMultiDayOccurrences(
    ev: EventEntity,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
    zone: ZoneId,
    out: MutableMap<String, MutableList<EventOccurrence>>,
) {
    val startDate = eventLocalDate(ev.startAt, ev.isAllDay, zone) ?: return
    val endDate = eventLocalDate(ev.endAt, ev.isAllDay, zone) ?: startDate
    val clampedStart = if (startDate.isBefore(rangeStart)) rangeStart else startDate
    val clampedEnd = if (endDate.isAfter(rangeEnd)) rangeEnd else endDate
    if (clampedEnd.isBefore(clampedStart)) return

    val startMillis = runCatching { Instant.parse(ev.startAt).toEpochMilli() }.getOrDefault(0L)
    var cur = clampedStart
    var guard = 0
    while (!cur.isAfter(clampedEnd) && guard < 90) {
        val key = cur.toString()
        out.getOrPut(key) { mutableListOf() }.add(EventOccurrence(ev, key, startMillis))
        cur = cur.plusDays(1)
        guard++
    }
}

private fun expandRecurringOccurrences(
    ev: EventEntity,
    rangeStart: LocalDate,
    rangeEnd: LocalDate,
    zone: ZoneId,
    excludedDateKeys: Set<String>,
    out: MutableMap<String, MutableList<EventOccurrence>>,
) {
    val parsed = parseSimpleRRule(ev.rrule ?: return) ?: return
    val baseDate = eventLocalDate(ev.startAt, ev.isAllDay, zone) ?: return
    val startMillis = runCatching { Instant.parse(ev.startAt).toEpochMilli() }.getOrDefault(0L)

    var emitted = 0
    var step = 0
    val maxSteps = 400

    while (step < maxSteps) {
        if (parsed.count != null && emitted >= parsed.count) break

        if (parsed.freq == "WEEKLY" && !parsed.byDay.isNullOrEmpty()) {
            val weekStart = baseDate.plusWeeks((step * parsed.interval).toLong())
            for (offset in 0..6) {
                val cand = weekStart.plusDays(offset.toLong())
                if (cand.isBefore(baseDate)) continue
                if (parsed.until != null && cand.isAfter(parsed.until)) return
                if (parsed.count != null && emitted >= parsed.count) return
                if (cand.sundayBasedDayOfWeek() in parsed.byDay) {
                    emitted++
                    if (!cand.isBefore(rangeStart) && !cand.isAfter(rangeEnd)) {
                        val key = cand.toString()
                        if (key !in excludedDateKeys) {
                            out.getOrPut(key) { mutableListOf() }.add(EventOccurrence(ev, key, startMillis))
                        }
                    }
                }
                if (cand.isAfter(rangeEnd)) return
            }
        } else {
            val cand = when (parsed.freq) {
                "DAILY" -> baseDate.plusDays((step * parsed.interval).toLong())
                "WEEKLY" -> baseDate.plusWeeks((step * parsed.interval).toLong())
                "MONTHLY" -> baseDate.plusMonths((step * parsed.interval).toLong())
                "YEARLY" -> baseDate.plusYears((step * parsed.interval).toLong())
                else -> break
            }
            if (parsed.until != null && cand.isAfter(parsed.until)) break
            emitted++
            if (!cand.isBefore(rangeStart) && !cand.isAfter(rangeEnd)) {
                val key = cand.toString()
                if (key !in excludedDateKeys) {
                    out.getOrPut(key) { mutableListOf() }.add(EventOccurrence(ev, key, startMillis))
                }
            }
            if (cand.isAfter(rangeEnd)) break
        }
        step++
    }
}

private data class SimpleRRule(
    val freq: String,
    val interval: Int,
    val count: Int?,
    val until: LocalDate?,
    val byDay: Set<Int>?,
)

private fun parseSimpleRRule(raw: String): SimpleRRule? {
    var freq: String? = null
    var interval = 1
    var count: Int? = null
    var until: LocalDate? = null
    var byDay: Set<Int>? = null

    for (part in raw.trim().uppercase().split(';')) {
        val kv = part.split('=', limit = 2)
        if (kv.size != 2) continue
        when (kv[0]) {
            "FREQ" -> if (kv[1] in setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")) freq = kv[1]
            "INTERVAL" -> interval = kv[1].toIntOrNull()?.coerceAtLeast(1) ?: 1
            "COUNT" -> count = kv[1].toIntOrNull()?.coerceAtLeast(1)
            "UNTIL" -> {
                val digits = kv[1].take(8)
                if (digits.length == 8 && digits.all { it.isDigit() }) {
                    until = runCatching {
                        LocalDate.of(
                            digits.substring(0, 4).toInt(),
                            digits.substring(4, 6).toInt(),
                            digits.substring(6, 8).toInt()
                        )
                    }.getOrNull()
                }
            }
            "BYDAY" -> {
                val days = kv[1].split(',').mapNotNull { DAY_CODE_TO_SUNDAY_IDX[it] }.toSet()
                if (days.isNotEmpty()) byDay = days
            }
        }
    }
    val resolvedFreq = freq ?: return null
    return SimpleRRule(resolvedFreq, interval, count, until, byDay)
}

private fun eventLocalDate(iso: String, isAllDay: Boolean, zone: ZoneId): LocalDate? {
    if (isAllDay) {
        return runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()
    }
    return runCatching {
        Instant.parse(iso).atZone(zone).toLocalDate()
    }.getOrElse {
        runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()
    }
}

fun parseColorHex(raw: String?, fallback: Color = Color(0xFF4F8EF7)): Color {
    if (raw.isNullOrBlank()) return fallback
    val trimmed = raw.trim()
    if (trimmed.startsWith("#")) {
        return runCatching {
            Color(android.graphics.Color.parseColor(trimmed))
        }.getOrDefault(fallback)
    }
    if (trimmed.startsWith("rgba(", ignoreCase = true)) {
        val nums = trimmed.removePrefix("rgba(").removeSuffix(")").split(",").map { it.trim() }
        if (nums.size == 4) {
            val r = nums[0].toIntOrNull()?.coerceIn(0, 255) ?: return fallback
            val g = nums[1].toIntOrNull()?.coerceIn(0, 255) ?: return fallback
            val b = nums[2].toIntOrNull()?.coerceIn(0, 255) ?: return fallback
            val a = nums[3].toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.28f
            return Color(r / 255f, g / 255f, b / 255f, a)
        }
    }
    return fallback
}
