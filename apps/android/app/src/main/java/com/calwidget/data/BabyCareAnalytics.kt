package com.calwidget.data

import com.calwidget.data.local.BabyLogEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

data class BabyWakeWindowSpec(
    val monthsOld: Int,
    val wakeWindowMinMins: Int,
    val wakeWindowMaxMins: Int,
    val feedIntervalMins: Int,
)

data class BabyPredictions(
    val monthsOld: Int,
    val nextFeedAtMs: Long?,
    val feedRemainingMins: Int?,
    val isFeedOverdue: Boolean,
    val isSleeping: Boolean,
    val nextNapAtMs: Long?,
    val napRemainingMins: Int?,
    val isNapOverdue: Boolean,
    val wakeWindowMinMins: Int,
    val wakeWindowMaxMins: Int,
    val feedIntervalMins: Int,
)

data class BabyTrendDay(
    val date: LocalDate,
    val totalFeedMl: Int,
    val totalSleepMins: Long,
    val peeCount: Int,
    val poopCount: Int,
)

data class WhoGrowthRef(
    val monthsOld: Double,
    val weightKgP50: Double,
    val heightCmP50: Double,
    val headCmP50: Double,
)

data class BabyGrowthPoint(
    val id: String,
    val date: LocalDate,
    val monthsOld: Double,
    val weightKg: Double?,
    val heightCm: Double?,
    val headCm: Double?,
    val memo: String,
)

data class BabyFoodChecklistItem(
    val foodName: String,
    val firstDate: LocalDate,
    val tryCount: Int,
    val isNewFood: Boolean,
    val latestReaction: String?,
)

object BabyCareAnalytics {
    private val whoMonths = listOf(0.0, 1.0, 2.0, 3.0, 4.0, 6.0, 9.0, 12.0, 15.0, 18.0, 24.0)
    private val whoWeightBoy = listOf(3.3, 4.5, 5.6, 6.4, 7.0, 7.9, 8.9, 9.6, 10.3, 10.9, 12.2)
    private val whoWeightGirl = listOf(3.2, 4.2, 5.1, 5.8, 6.4, 7.3, 8.2, 8.9, 9.6, 10.2, 11.5)
    private val whoHeightBoy = listOf(49.9, 54.7, 58.4, 61.4, 63.9, 67.6, 72.0, 75.7, 79.1, 82.3, 87.8)
    private val whoHeightGirl = listOf(49.1, 53.7, 57.1, 59.8, 62.1, 65.7, 70.1, 74.0, 77.5, 80.7, 86.4)
    private val whoHeadBoy = listOf(34.5, 37.3, 39.1, 40.5, 41.6, 43.3, 45.0, 46.1, 46.9, 47.4, 48.3)
    private val whoHeadGirl = listOf(33.9, 36.5, 38.3, 39.5, 40.6, 42.2, 43.8, 44.9, 45.7, 46.2, 47.2)

    fun wakeWindowSpec(monthsOld: Int): BabyWakeWindowSpec = when {
        monthsOld <= 1 -> BabyWakeWindowSpec(monthsOld, 45, 75, 150)
        monthsOld <= 3 -> BabyWakeWindowSpec(monthsOld, 75, 110, 180)
        monthsOld <= 5 -> BabyWakeWindowSpec(monthsOld, 105, 150, 210)
        monthsOld <= 8 -> BabyWakeWindowSpec(monthsOld, 135, 180, 240)
        monthsOld <= 11 -> BabyWakeWindowSpec(monthsOld, 180, 240, 240)
        monthsOld <= 17 -> BabyWakeWindowSpec(monthsOld, 240, 330, 270)
        else -> BabyWakeWindowSpec(monthsOld, 300, 390, 300)
    }

    fun computeMonthsOld(birthDateStr: String?, targetDate: LocalDate = LocalDate.now()): Int {
        val birth = runCatching { birthDateStr?.take(10)?.let { LocalDate.parse(it) } }.getOrNull() ?: return 9
        val days = ChronoUnit.DAYS.between(birth, targetDate).coerceAtLeast(0L)
        return (days.toDouble() / 30.4375).toInt().coerceAtLeast(0)
    }

    fun computePredictions(
        logs: List<BabyLogEntity>,
        birthDateStr: String?,
        nowMs: Long = System.currentTimeMillis(),
        customFeedIntervalMins: Int? = null,
        customWakeWindowMins: Int? = null,
    ): BabyPredictions {
        val monthsOld = computeMonthsOld(birthDateStr)
        val spec = wakeWindowSpec(monthsOld)
        val feedInterval = customFeedIntervalMins?.takeIf { it > 0 } ?: spec.feedIntervalMins
        val wakeTarget = customWakeWindowMins?.takeIf { it > 0 }
            ?: ((spec.wakeWindowMinMins + spec.wakeWindowMaxMins) / 2)

        val active = logs.filter { it.deletedAt == null }.sortedByDescending { it.startedAt }
        val latestFeed = active.firstOrNull { it.category == "feed" || it.category == "food" }
        var nextFeedAtMs: Long? = null
        var feedRemainingMins: Int? = null
        var isFeedOverdue = false

        if (latestFeed != null) {
            val startMs = runCatching { Instant.parse(latestFeed.startedAt).toEpochMilli() }.getOrNull()
            if (startMs != null) {
                val targetMs = startMs + feedInterval * 60_000L
                nextFeedAtMs = targetMs
                val rem = ((targetMs - nowMs).toDouble() / 60_000.0).roundToInt()
                feedRemainingMins = rem
                isFeedOverdue = rem <= 0
            }
        }

        val activeSleep = active.firstOrNull { it.category == "sleep" && it.endedAt == null }
        val isSleeping = activeSleep != null
        var nextNapAtMs: Long? = null
        var napRemainingMins: Int? = null
        var isNapOverdue = false

        if (!isSleeping) {
            val latestEndedSleep = active.firstOrNull { it.category == "sleep" && !it.endedAt.isNullOrBlank() }
            val endIso = latestEndedSleep?.endedAt
            if (endIso != null) {
                val endMs = runCatching { Instant.parse(endIso).toEpochMilli() }.getOrNull()
                if (endMs != null) {
                    val targetMs = endMs + wakeTarget * 60_000L
                    nextNapAtMs = targetMs
                    val rem = ((targetMs - nowMs).toDouble() / 60_000.0).roundToInt()
                    napRemainingMins = rem
                    isNapOverdue = rem <= 0
                }
            }
        }

        return BabyPredictions(
            monthsOld = monthsOld,
            nextFeedAtMs = nextFeedAtMs,
            feedRemainingMins = feedRemainingMins,
            isFeedOverdue = isFeedOverdue,
            isSleeping = isSleeping,
            nextNapAtMs = nextNapAtMs,
            napRemainingMins = napRemainingMins,
            isNapOverdue = isNapOverdue,
            wakeWindowMinMins = spec.wakeWindowMinMins,
            wakeWindowMaxMins = spec.wakeWindowMaxMins,
            feedIntervalMins = feedInterval,
        )
    }

    fun buildTrendSeries(
        logs: List<BabyLogEntity>,
        endDate: LocalDate,
        days: Int,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<BabyTrendDay> {
        val active = logs.filter { it.deletedAt == null }
        val byDate = active.groupBy { log ->
            runCatching { Instant.parse(log.startedAt).atZone(zone).toLocalDate() }.getOrNull()
        }
        return (-(days - 1)..0).map { offset ->
            val d = endDate.plusDays(offset.toLong())
            val dayLogs = byDate[d].orEmpty()
            val feedMl = dayLogs.filter { it.category == "feed" }.sumOf { it.amountMl ?: 0 }
            val sleepMins = dayLogs.filter { it.category == "sleep" && it.endedAt != null }.sumOf { l ->
                runCatching {
                    Duration.between(Instant.parse(l.startedAt), Instant.parse(l.endedAt)).toMinutes().coerceAtLeast(0L)
                }.getOrDefault(0L)
            }
            val pee = dayLogs.count { it.category == "diaper" && (it.diaperKind == "pee" || it.diaperKind == "both") }
            val poop = dayLogs.count { it.category == "diaper" && (it.diaperKind == "poop" || it.diaperKind == "both") }
            BabyTrendDay(d, feedMl, sleepMins, pee, poop)
        }
    }

    private fun interpolate(monthsOld: Double, values: List<Double>): Double {
        val m = monthsOld.coerceIn(0.0, 24.0)
        for (i in 0 until whoMonths.size - 1) {
            val m0 = whoMonths[i]
            val m1 = whoMonths[i + 1]
            if (m in m0..m1) {
                val r = if (m1 == m0) 0.0 else (m - m0) / (m1 - m0)
                val v = values[i] + (values[i + 1] - values[i]) * r
                return (v * 10.0).roundToInt() / 10.0
            }
        }
        return values.last()
    }

    fun getWhoGrowthReference(monthsOld: Double, gender: String?): WhoGrowthRef {
        val isMale = gender == "male"
        return WhoGrowthRef(
            monthsOld = monthsOld,
            weightKgP50 = interpolate(monthsOld, if (isMale) whoWeightBoy else whoWeightGirl),
            heightCmP50 = interpolate(monthsOld, if (isMale) whoHeightBoy else whoHeightGirl),
            headCmP50 = interpolate(monthsOld, if (isMale) whoHeadBoy else whoHeadGirl),
        )
    }

    fun extractGrowthSeries(
        logs: List<BabyLogEntity>,
        birthDateStr: String?,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<BabyGrowthPoint> {
        val birth = runCatching { birthDateStr?.take(10)?.let { LocalDate.parse(it) } }.getOrNull()
        return logs.filter {
            it.deletedAt == null && it.category == "growth" &&
                (it.weightKg != null || it.heightCm != null || it.headCm != null)
        }.sortedBy { it.startedAt }.mapNotNull { l ->
            val date = runCatching { Instant.parse(l.startedAt).atZone(zone).toLocalDate() }.getOrNull()
                ?: return@mapNotNull null
            val months = if (birth != null) {
                val days = ChronoUnit.DAYS.between(birth, date).coerceAtLeast(0L)
                ((days.toDouble() / 30.4375) * 10.0).roundToInt() / 10.0
            } else {
                0.0
            }
            BabyGrowthPoint(l.id, date, months, l.weightKg, l.heightCm, l.headCm, l.memo)
        }
    }

    fun extractNewFoodChecklist(
        logs: List<BabyLogEntity>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<BabyFoodChecklistItem> {
        val map = linkedMapOf<String, BabyFoodChecklistItem>()
        val sorted = logs.filter {
            it.deletedAt == null && it.category == "food" && !it.foodText.isNullOrBlank()
        }.sortedBy { it.startedAt }

        for (l in sorted) {
            val name = l.foodText!!.trim()
            val date = runCatching { Instant.parse(l.startedAt).atZone(zone).toLocalDate() }
                .getOrDefault(LocalDate.now())
            val prev = map[name]
            if (prev == null) {
                map[name] = BabyFoodChecklistItem(
                    foodName = name,
                    firstDate = date,
                    tryCount = 1,
                    isNewFood = l.isNewFood,
                    latestReaction = l.allergyReaction,
                )
            } else {
                map[name] = prev.copy(
                    tryCount = prev.tryCount + 1,
                    isNewFood = prev.isNewFood || l.isNewFood,
                    latestReaction = l.allergyReaction ?: prev.latestReaction,
                )
            }
        }
        return map.values.sortedByDescending { it.firstDate }
    }

    private fun escapeCsvCell(raw: Any?): String {
        val s = raw?.toString() ?: ""
        val safe = if (s.isNotEmpty() && s[0] in listOf('=', '+', '-', '@', '\t', '\r')) "'$s" else s
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"${safe.replace("\"", "\"\"")}\""
        } else {
            safe
        }
    }

    fun buildBabyLogsCsv(
        logs: List<BabyLogEntity>,
        babyName: String,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val header = listOf(
            "아기이름", "날짜", "시작시각", "종료시각", "분류",
            "수유량(ml)", "체온(C)", "이유식/식재료", "새식재료",
            "알레르기반응", "기저귀", "몸무게(kg)", "키(cm)", "머리둘레(cm)",
            "메모", "기록자"
        ).joinToString(",")

        val hmFmt = DateTimeFormatter.ofPattern("HH:mm")
        val rows = logs.filter { it.deletedAt == null }
            .sortedByDescending { it.startedAt }
            .map { l ->
                val startZoned = runCatching { Instant.parse(l.startedAt).atZone(zone) }.getOrNull()
                val endZoned = l.endedAt?.let { runCatching { Instant.parse(it).atZone(zone) }.getOrNull() }
                val catKo = when (l.category) {
                    "feed" -> "수유"
                    "food" -> "이유식"
                    "sleep" -> "수면"
                    "diaper" -> "기저귀"
                    "temp" -> "체온"
                    "medicine" -> "투약"
                    "bath" -> "목욕"
                    "growth" -> "성장측정"
                    "photo" -> "사진일기"
                    else -> "메모"
                }
                val diaperKo = when (l.diaperKind) {
                    "pee" -> "소변"
                    "poop" -> "대변"
                    "both" -> "소변+대변"
                    else -> ""
                }
                val allergyKo = when (l.allergyReaction) {
                    "none" -> "이상없음"
                    "mild" -> "경미"
                    "severe" -> "주의"
                    else -> ""
                }
                listOf(
                    babyName,
                    startZoned?.toLocalDate()?.toString() ?: l.startedAt.take(10),
                    startZoned?.toLocalTime()?.format(hmFmt) ?: "",
                    endZoned?.toLocalTime()?.format(hmFmt) ?: "",
                    catKo,
                    l.amountMl ?: "",
                    l.temperature ?: "",
                    l.foodText ?: "",
                    if (l.isNewFood) "Y" else "",
                    allergyKo,
                    diaperKo,
                    l.weightKg ?: "",
                    l.heightCm ?: "",
                    l.headCm ?: "",
                    l.memo,
                    l.recordedByName,
                ).joinToString(",") { escapeCsvCell(it) }
            }

        return "\uFEFF" + (listOf(header) + rows).joinToString("\n")
    }
}
