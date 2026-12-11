package com.calwidget.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.calwidget.data.BabyCareAnalytics
import com.calwidget.data.BabyPredictions
import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.CalDatabase
import com.calwidget.reminder.BabyReminderScheduler
import com.calwidget.ui.MainActivity
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

val BABY_WIDGET_REV_KEY = longPreferencesKey("baby_widget_rev")

class BabyCareGlanceWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = CalDatabase.getInstance(context)
        val initialProfiles = runCatching {
            db.babyProfileDao().getActiveProfilesSnapshot()
        }.getOrDefault(emptyList())
        val initialLogs = runCatching {
            db.babyLogDao().getActiveLogsSnapshot(limit = 80)
        }.getOrDefault(emptyList())

        provideContent {
            val prefs = currentState<Preferences>()
            @Suppress("UNUSED_VARIABLE")
            val rev = prefs[BABY_WIDGET_REV_KEY] ?: 0L

            val profiles by db.babyProfileDao().observeActiveProfiles().collectAsState(initial = initialProfiles)
            val logs by db.babyLogDao().observeActiveLogs().collectAsState(initial = initialLogs)
            val profile = profiles.firstOrNull()

            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val babyName = profile?.name?.takeIf { it.isNotBlank() } ?: "신유하"
            val birthDate = runCatching {
                profile?.birthDate?.take(10)?.let { LocalDate.parse(it) }
            }.getOrNull() ?: LocalDate.of(2026, 2, 11)

            val daysOld = (ChronoUnit.DAYS.between(birthDate, today) + 1L).coerceAtLeast(1L)
            val monthsOld = ((daysOld - 1L).toDouble() / 30.4375).toInt().coerceAtLeast(0)

            val todayLogs = logs.filter { log ->
                log.deletedAt == null && runCatching {
                    Instant.parse(log.startedAt).atZone(zone).toLocalDate() == today
                }.getOrDefault(false)
            }

            val totalFeedMl = todayLogs.filter { it.category == "feed" }.sumOf { it.amountMl ?: 0 }
            val feedCount = todayLogs.count { it.category == "feed" }
            val totalSleepMins = todayLogs.filter { it.category == "sleep" && it.endedAt != null }.sumOf { log ->
                runCatching {
                    Duration.between(Instant.parse(log.startedAt), Instant.parse(log.endedAt)).toMinutes().coerceAtLeast(0L)
                }.getOrDefault(0L)
            }
            val peeCount = todayLogs.count {
                it.category == "diaper" && (it.diaperKind == "pee" || it.diaperKind == "both")
            }
            val poopCount = todayLogs.count {
                it.category == "diaper" && (it.diaperKind == "poop" || it.diaperKind == "both")
            }

            val activeSleep = logs.firstOrNull { it.deletedAt == null && it.category == "sleep" && it.endedAt == null }
            val activeSleepMins = activeSleep?.let {
                runCatching {
                    Duration.between(Instant.parse(it.startedAt), Instant.now()).toMinutes().coerceAtLeast(0L)
                }.getOrDefault(0L)
            } ?: 0L
            val latestFeed = logs.firstOrNull { it.deletedAt == null && (it.category == "feed" || it.category == "food") }
            val latestSleep = logs.firstOrNull { it.deletedAt == null && it.category == "sleep" }

            val reminderSettings = BabyReminderScheduler.getSettings(context)
            val predictions = BabyCareAnalytics.computePredictions(
                logs = logs,
                birthDateStr = profile?.birthDate ?: "2026-02-11",
                customFeedIntervalMins = reminderSettings.feedIntervalMins,
                customWakeWindowMins = reminderSettings.wakeWindowMins,
            )
            val statusLine = buildBabyStatusLine(latestFeed, activeSleep, latestSleep, predictions, zone)
            val recentLogs = logs.filter { it.deletedAt == null }.take(3)

            BabyWidgetContent(
                babyName = babyName,
                monthsOld = monthsOld,
                daysOld = daysOld,
                totalFeedMl = totalFeedMl,
                feedCount = feedCount,
                totalSleepMins = totalSleepMins,
                peeCount = peeCount,
                poopCount = poopCount,
                isSleeping = activeSleep != null,
                activeSleepMins = activeSleepMins,
                statusLine = statusLine,
                recentLogs = recentLogs,
                zone = zone,
            )
        }
    }
}

@Composable
private fun BabyWidgetContent(
    babyName: String,
    monthsOld: Int,
    daysOld: Long,
    totalFeedMl: Int,
    feedCount: Int,
    totalSleepMins: Long,
    peeCount: Int,
    poopCount: Int,
    isSleeping: Boolean,
    activeSleepMins: Long,
    statusLine: String,
    recentLogs: List<BabyLogEntity>,
    zone: ZoneId,
) {
    val context = LocalContext.current
    val openBabyTabIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(MainActivity.EXTRA_OPEN_TAB, 1)
    }

    val ageText = if (monthsOld >= 1) {
        "생후 ${monthsOld}개월 · D+${daysOld}일"
    } else {
        "생후 D+${daysOld}일"
    }
    val sleepSummary = if (isSleeping) {
        "🌙 수면중"
    } else {
        val h = totalSleepMins / 60
        val m = totalSleepMins % 60
        if (h > 0) "${h}h ${m}m" else "${m}m"
    }
    val sleepSub = if (isSleeping) {
        if (activeSleepMins > 0L) "${activeSleepMins}분째" else "진행 중"
    } else {
        "오늘 누적"
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ColorProvider(Color(0xF20F172A)))
            .cornerRadius(16.dp)
            .padding(12.dp)
    ) {
        // 헤더: 아기 이름 + 개월수/D+일수 (탭 시 육아 탭 직행) + 새로고침
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(openBabyTabIntent))
            ) {
                Text(
                    text = "👶 $babyName",
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = ageText,
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF93C5FD)),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }

            Box(
                modifier = GlanceModifier
                    .background(ColorProvider(Color(0x33FFFFFF)))
                    .cornerRadius(8.dp)
                    .clickable(actionRunCallback<RefreshBabyWidgetAction>())
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "↻",
                    style = TextStyle(
                        color = ColorProvider(Color.White),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        // 오늘 요약 4칸
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BabySummaryTile(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF1E3A5F),
                label = "수유",
                value = "${totalFeedMl}ml",
                sub = "${feedCount}회",
            )
            Spacer(modifier = GlanceModifier.width(5.dp))
            BabySummaryTile(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = if (isSleeping) Color(0xFF4338CA) else Color(0xFF26235C),
                label = "수면",
                value = sleepSummary,
                sub = sleepSub,
            )
            Spacer(modifier = GlanceModifier.width(5.dp))
            BabySummaryTile(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF422E10),
                label = "소변",
                value = "${peeCount}회",
                sub = "오늘",
            )
            Spacer(modifier = GlanceModifier.width(5.dp))
            BabySummaryTile(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF103B2F),
                label = "대변",
                value = "${poopCount}회",
                sub = "오늘",
            )
        }

        Spacer(modifier = GlanceModifier.height(7.dp))

        Text(
            text = statusLine,
            style = TextStyle(
                color = ColorProvider(Color(0xFFCBD5E1)),
                fontSize = 11.sp,
            ),
            maxLines = 1,
            modifier = GlanceModifier.fillMaxWidth(),
        )

        Spacer(modifier = GlanceModifier.height(8.dp))

        // 위젯 원터치 빠른 기록 버튼 5개
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF0284C7),
                label = "+120",
                onClick = actionRunCallback<QuickFeedWidgetAction>(
                    actionParametersOf(FeedMlParamKey to 120)
                ),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF0369A1),
                label = "+160",
                onClick = actionRunCallback<QuickFeedWidgetAction>(
                    actionParametersOf(FeedMlParamKey to 160)
                ),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = if (isSleeping) Color(0xFFF97316) else Color(0xFF4F46E5),
                label = if (isSleeping) "☀️ 깸" else "잠듦",
                onClick = actionRunCallback<ToggleSleepWidgetAction>(),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFFD97706),
                label = "소변",
                onClick = actionRunCallback<QuickDiaperWidgetAction>(
                    actionParametersOf(DiaperKindParamKey to "pee")
                ),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF059669),
                label = "대변",
                onClick = actionRunCallback<QuickDiaperWidgetAction>(
                    actionParametersOf(DiaperKindParamKey to "poop")
                ),
            )
        }

        Spacer(modifier = GlanceModifier.height(5.dp))

        // 위젯 2행 원터치 빠른 기록 버튼 4개 (목욕, 이유식, 해열제, 체온)
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF0891B2),
                label = "🛁 목욕",
                onClick = actionRunCallback<QuickBathWidgetAction>(),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF16A34A),
                label = "🥣 이유식",
                onClick = actionRunCallback<QuickFoodWidgetAction>(),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFFDC2626),
                label = "💊 해열제",
                onClick = actionRunCallback<QuickMedicineWidgetAction>(),
            )
            Spacer(modifier = GlanceModifier.width(4.dp))
            BabyActionChip(
                modifier = GlanceModifier.defaultWeight(),
                bgColor = Color(0xFF7C3AED),
                label = "🌡️ 체온",
                onClick = actionStartActivity(openBabyTabIntent),
            )
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        // 하단 최근 기록 3줄 + ↩️ 실행취소
        Column(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(ColorProvider(Color(0x22FFFFFF)))
                .cornerRadius(10.dp)
                .padding(8.dp),
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "최근 기록",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF93C5FD)),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    modifier = GlanceModifier.defaultWeight(),
                    maxLines = 1,
                )
                if (recentLogs.isNotEmpty()) {
                    Box(
                        modifier = GlanceModifier
                            .background(ColorProvider(Color(0x33FFFFFF)))
                            .cornerRadius(6.dp)
                            .clickable(actionRunCallback<UndoLatestBabyLogWidgetAction>())
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = "↩️ 최근 취소",
                            style = TextStyle(
                                color = ColorProvider(Color.White),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
            if (recentLogs.isEmpty()) {
                Text(
                    text = "기록을 누르면 여기에 표시됩니다.",
                    style = TextStyle(
                        color = ColorProvider(Color(0xFF94A3B8)),
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            } else {
                recentLogs.forEach { log ->
                    Text(
                        text = formatWidgetLogLine(log, zone),
                        style = TextStyle(
                            color = ColorProvider(Color(0xFFE2E8F0)),
                            fontSize = 10.sp,
                        ),
                        maxLines = 1,
                        modifier = GlanceModifier.padding(vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BabySummaryTile(
    modifier: GlanceModifier,
    bgColor: Color,
    label: String,
    value: String,
    sub: String,
) {
    Column(
        modifier = modifier
            .background(ColorProvider(bgColor))
            .cornerRadius(10.dp)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(Color(0xFFCBD5E1)),
                fontSize = 10.sp,
            ),
            maxLines = 1,
        )
        Text(
            text = value,
            style = TextStyle(
                color = ColorProvider(Color.White),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        Text(
            text = sub,
            style = TextStyle(
                color = ColorProvider(Color(0xFF94A3B8)),
                fontSize = 9.sp,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun BabyActionChip(
    modifier: GlanceModifier,
    bgColor: Color,
    label: String,
    onClick: androidx.glance.action.Action,
) {
    Box(
        modifier = modifier
            .background(ColorProvider(bgColor))
            .cornerRadius(8.dp)
            .clickable(onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextStyle(
                color = ColorProvider(Color.White),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            maxLines = 1,
        )
    }
}

private fun buildBabyStatusLine(
    latestFeed: BabyLogEntity?,
    activeSleep: BabyLogEntity?,
    latestSleep: BabyLogEntity?,
    predictions: BabyPredictions,
    zone: ZoneId,
): String {
    val hmFmt = DateTimeFormatter.ofPattern("HH:mm")
    val nextFeedText = predictions.nextFeedAtMs?.let { ms ->
        val hm = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().format(hmFmt)
        "다음수유 $hm"
    }
    val nextNapText = when {
        predictions.isSleeping -> "수면 중 ${formatElapsedShort(activeSleep?.startedAt ?: "", suffix = "")}"
        predictions.nextNapAtMs != null -> {
            val hm = Instant.ofEpochMilli(predictions.nextNapAtMs).atZone(zone).toLocalTime().format(hmFmt)
            "낮잠 $hm"
        }
        latestSleep != null -> "수면 ${formatElapsedShort(latestSleep.endedAt ?: latestSleep.startedAt)}"
        else -> null
    }
    val feedPart = nextFeedText ?: if (latestFeed != null) {
        val elapsed = formatElapsedShort(latestFeed.startedAt)
        val detail = if (latestFeed.category == "feed") {
            "${latestFeed.amountMl ?: 0}ml"
        } else {
            latestFeed.foodText ?: "식사"
        }
        "수유 $elapsed ($detail)"
    } else {
        "수유 기록 없음"
    }

    return if (nextNapText != null) "$feedPart · $nextNapText" else feedPart
}

private fun formatWidgetLogLine(log: BabyLogEntity, zone: ZoneId): String {
    val hm = runCatching {
        Instant.parse(log.startedAt).atZone(zone).toLocalTime()
            .format(DateTimeFormatter.ofPattern("HH:mm"))
    }.getOrDefault("--:--")
    val detail = when (log.category) {
        "feed" -> "🍼 수유 ${log.amountMl ?: 0}ml"
        "food" -> "🥣 ${log.foodText ?: "이유식"}"
        "sleep" -> if (log.endedAt == null) "🌙 잠듦 (수면중)" else "😴 수면"
        "diaper" -> when (log.diaperKind) {
            "pee" -> "💧 소변"
            "poop" -> "💩 대변"
            else -> "💧💩 소변+대변"
        }
        "bath" -> "🛁 목욕"
        "temp" -> "🌡️ 체온 ${log.temperature ?: ""}°C"
        "medicine" -> "💊 ${log.memo.ifBlank { "투약" }}"
        "growth" -> "📏 성장측정"
        "photo" -> "📷 사진일기"
        else -> "📝 기록"
    }
    val who = log.recordedByName.ifBlank { "부모" }
    return "$hm  $detail · $who"
}

private fun formatElapsedShort(iso: String, suffix: String = " 전"): String {
    val mins = runCatching {
        Duration.between(Instant.parse(iso), Instant.now()).toMinutes().coerceAtLeast(0L)
    }.getOrDefault(0L)
    val h = mins / 60
    val m = mins % 60
    return when {
        h > 0 -> "${h}시간 ${m}분$suffix"
        m > 0 -> "${m}분$suffix"
        else -> if (suffix.isEmpty()) "방금" else "방금 전"
    }
}
