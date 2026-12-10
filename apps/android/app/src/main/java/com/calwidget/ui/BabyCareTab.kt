package com.calwidget.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calwidget.R
import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.BabyProfileEntity
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BabyCareTab(
    babyProfile: BabyProfileEntity?,
    logs: List<BabyLogEntity>,
    onSaveProfile: (name: String, birthDate: String, gender: String) -> Unit,
    onRegisterMilestones: (name: String, birthDate: LocalDate) -> Unit,
    onSyncNow: () -> Unit,
    onAddFeed: (amountMl: Int?, memo: String) -> Unit,
    onAddFood: (foodText: String, memo: String, isNewFood: Boolean, allergyReaction: String?) -> Unit,
    onStartSleep: () -> Unit,
    onEndSleep: (BabyLogEntity) -> Unit,
    onAddDiaper: (kind: String) -> Unit,
    onAddTempOrMed: (temp: Double?, memo: String) -> Unit,
    onAddBath: () -> Unit,
    onAddMedicineQuick: (name: String) -> Unit,
    onAddGrowth: (weightKg: Double?, heightCm: Double?, headCm: Double?, memo: String) -> Unit,
    onUploadPhoto: suspend (jpegBytes: ByteArray, memo: String) -> Result<Unit>,
    onLoadPhotoBytes: suspend (storagePath: String) -> ByteArray?,
    onReminderSettingsChanged: () -> Unit,
    onDeleteLog: (BabyLogEntity) -> Unit,
) {
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var sectionTab by remember { mutableStateOf("today") }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showFeedDialog by remember { mutableStateOf(false) }
    var showFoodDialog by remember { mutableStateOf(false) }
    var showDiaperDialog by remember { mutableStateOf(false) }
    var showTempDialog by remember { mutableStateOf(false) }

    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val dateLogs = remember(logs, selectedDate) {
        logs.filter { it.deletedAt == null && logLocalDate(it.startedAt, zone) == selectedDate }
    }

    val activeSleep = remember(logs) {
        logs.firstOrNull { it.deletedAt == null && it.category == "sleep" && it.endedAt == null }
    }
    val latestFeed = remember(logs) {
        logs.firstOrNull { it.deletedAt == null && (it.category == "feed" || it.category == "food") }
    }
    val latestSleep = remember(logs) {
        logs.firstOrNull { it.deletedAt == null && it.category == "sleep" }
    }

    // 하루 요약 계산
    val totalFeedMl = remember(dateLogs) {
        dateLogs.filter { it.category == "feed" }.sumOf { it.amountMl ?: 0 }
    }
    val feedCount = remember(dateLogs) { dateLogs.count { it.category == "feed" } }
    val foodList = remember(dateLogs) {
        dateLogs.filter { it.category == "food" }.mapNotNull { it.foodText }
    }
    val totalSleepMins = remember(dateLogs) {
        dateLogs.filter { it.category == "sleep" && it.endedAt != null }.sumOf { log ->
            runCatching {
                Duration.between(Instant.parse(log.startedAt), Instant.parse(log.endedAt)).toMinutes().coerceAtLeast(0)
            }.getOrDefault(0L)
        }
    }
    val peeCount = remember(dateLogs) {
        dateLogs.count { it.category == "diaper" && (it.diaperKind == "pee" || it.diaperKind == "both") }
    }
    val poopCount = remember(dateLogs) {
        dateLogs.count { it.category == "diaper" && (it.diaperKind == "poop" || it.diaperKind == "both") }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "today" to "오늘",
                    "trend" to "추세·CSV",
                    "growth" to "성장",
                    "food" to "이유식·알레르기",
                    "photo" to "사진일기",
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = sectionTab == key,
                        onClick = { sectionTab = key },
                        label = { Text(label, maxLines = 1, softWrap = false) },
                    )
                }
            }
        }

        if (sectionTab == "trend") {
            item {
                BabyTrendAndCsvSection(
                    logs = logs,
                    selectedDate = selectedDate,
                    babyName = babyProfile?.name ?: "신유하",
                )
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        } else if (sectionTab == "growth") {
            item {
                BabyGrowthSection(
                    babyProfile = babyProfile,
                    logs = logs,
                    onSaveGrowth = onAddGrowth,
                )
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        } else if (sectionTab == "food") {
            item { BabyFoodChecklistSection(logs = logs) }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        } else if (sectionTab == "photo") {
            item {
                BabyPhotoDiarySection(
                    logs = logs,
                    onUploadPhoto = onUploadPhoto,
                    onLoadPhotoBytes = onLoadPhotoBytes,
                )
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        } else {
        // 1. 아기 프로필 & D+일수 카드
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (babyProfile != null) {
                                val birth = runCatching { LocalDate.parse(babyProfile.birthDate.take(10)) }.getOrNull()
                                val daysOld = birth?.let { ChronoUnit.DAYS.between(it, today).toInt() + 1 }
                                val genderLabel = when (babyProfile.gender) {
                                    "male" -> "남아"
                                    "female" -> "여아"
                                    else -> ""
                                }
                                Text(
                                    text = babyProfile.name +
                                        (if (genderLabel.isNotEmpty()) " ($genderLabel)" else "") +
                                        (daysOld?.let { if (it >= 1) " · 생후 D+${it}일" else "" } ?: ""),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "출생일 ${babyProfile.birthDate.take(10)}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = "아기 프로필을 등록해 주세요",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "생후 D+일수와 100일·첫돌·예방접종 일정을 자동으로 챙겨드려요.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        OutlinedButton(onClick = { showProfileDialog = true }) {
                            Text(if (babyProfile == null) "아기 등록" else "수정", fontSize = 12.sp)
                        }
                    }

                    if (babyProfile != null) {
                        val birth = runCatching { LocalDate.parse(babyProfile.birthDate.take(10)) }.getOrNull()
                        if (birth != null) {
                            OutlinedButton(
                                onClick = { onRegisterMilestones(babyProfile.name, birth) },
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    "50·100·200일·첫돌·예방접종 달력 자동 등록",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 실시간 경과 시간 배너 (부부 교대 육아 핵심)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "실시간 상태 · 부부 자동 공유",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(onClick = onSyncNow) {
                            Text("새로고침", fontSize = 12.sp)
                        }
                    }
                    val feedStatusText = latestFeed?.let { feed ->
                        val elapsed = formatElapsedSince(feed.startedAt)
                        val detail = when (feed.category) {
                            "feed" -> feed.amountMl?.let { "${it}ml" } ?: "수유"
                            else -> feed.foodText ?: "식사"
                        }
                        val who = feed.recordedByName.ifBlank { "부모" }
                        "마지막 수유/밥: $elapsed ($detail · $who)"
                    } ?: "아직 수유/식사 기록이 없습니다."
                    Text(
                        feedStatusText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                    )

                    if (activeSleep != null) {
                        val mins = formatElapsedSince(activeSleep.startedAt)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "현재 수면 중 ($mins 경과)",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Button(
                                onClick = { onEndSleep(activeSleep) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary
                                )
                            ) {
                                Text("깼어요", fontSize = 12.sp)
                            }
                        }
                    } else {
                        val sleepStatusText = latestSleep?.let { slp ->
                            val elapsed = formatElapsedSince(slp.endedAt ?: slp.startedAt)
                            "마지막 수면: $elapsed"
                        } ?: "아직 수면 기록이 없습니다."
                        Text(
                            sleepStatusText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                        )
                    }
                }
            }
        }

        // 3. 1초 육아 기록 버튼 그리드
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("빠른 기록", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { showFeedDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("수유", fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { showFoodDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("밥/음식", fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (activeSleep != null) {
                            Button(
                                onClick = { onEndSleep(activeSleep) },
                                modifier = Modifier.weight(1f).height(40.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    "깸 기록",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            OutlinedButton(
                                onClick = onStartSleep,
                                modifier = Modifier.weight(1f).height(40.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            ) {
                                Text(
                                    "잠듦",
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showDiaperDialog = true },
                            modifier = Modifier.weight(1f).height(40.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        ) {
                            Text(
                                "기저귀",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { showTempDialog = true },
                            modifier = Modifier.weight(1f).height(40.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        ) {
                            Text(
                                "체온/약",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = onAddBath,
                            modifier = Modifier.weight(1f).height(40.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                        ) {
                            Text(
                                "🛁 목욕",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("해열제", "처방약", "비타민D").forEach { med ->
                            FilterChip(
                                selected = false,
                                onClick = { onAddMedicineQuick(med) },
                                label = { Text("💊 $med", fontSize = 12.sp, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }
            }
        }

        // ① 다음 수유·낮잠 예상 (Wake Window) & ② 알림 설정
        item {
            BabyPredictionAndReminderCard(
                babyProfile = babyProfile,
                logs = logs,
                onSettingsChanged = onReminderSettingsChanged,
            )
        }

        // 4. 날짜 선택 & 하루 요약 (아이콘 타일 + 24시간 리듬 차트 + 월령 비교 그래프)
        item {
            val benchmark = remember(babyProfile?.birthDate, selectedDate) {
                getBabyAgeBenchmarkKo(babyProfile?.birthDate, selectedDate)
            }
            val feedEval = remember(totalFeedMl, benchmark) {
                evaluateBabyMetricRange(totalFeedMl, benchmark.feedMinMl, benchmark.feedMaxMl)
            }
            val sleepEval = remember(totalSleepMins, benchmark) {
                evaluateBabyMetricRange(totalSleepMins.toInt(), benchmark.sleepMinMinutes, benchmark.sleepMaxMinutes)
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { selectedDate = selectedDate.minusDays(1) }) { Text("‹ 어제") }
                        Text(
                            text = if (selectedDate == today) "오늘 요약 ($selectedDate)" else "$selectedDate 요약",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(onClick = { selectedDate = selectedDate.plusDays(1) }) { Text("내일 ›") }
                    }

                    // 귀여운 2x2 파스텔 아이콘 요약 타일
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BabyStatTile(
                            modifier = Modifier.weight(1f),
                            iconRes = R.drawable.ic_baby_bottle,
                            tintColor = Color(0xFF0EA5E9),
                            label = "수유",
                            value = "${totalFeedMl}ml",
                            subText = "${feedCount}회",
                        )
                        BabyStatTile(
                            modifier = Modifier.weight(1f),
                            iconRes = R.drawable.ic_baby_moon,
                            tintColor = Color(0xFF6366F1),
                            label = "수면",
                            value = formatMinutesKo(totalSleepMins),
                            subText = "누적",
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BabyStatTile(
                            modifier = Modifier.weight(1f),
                            iconRes = R.drawable.ic_baby_diaper,
                            tintColor = Color(0xFFF59E0B),
                            label = "기저귀",
                            value = "${peeCount + poopCount}회",
                            subText = "소변 $peeCount · 대변 $poopCount",
                        )
                        BabyStatTile(
                            modifier = Modifier.weight(1f),
                            iconRes = R.drawable.ic_baby_bowl,
                            tintColor = Color(0xFF10B981),
                            label = "이유식",
                            value = "${foodList.size}회",
                            subText = foodList.firstOrNull() ?: "기록 없음",
                        )
                    }

                    if (foodList.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            foodList.forEach { food ->
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color(0xFF10B981).copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.30f))
                                ) {
                                    Text(
                                        text = food,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    // 24시간 하루 리듬 차트
                    BabyDayRhythmChart(
                        dateLogs = dateLogs,
                        selectedDate = selectedDate,
                        today = today,
                        zone = zone
                    )

                    // 월령별 평균 비교 그래프
                    BabyBenchmarkSection(
                        bracketLabel = if (babyProfile != null) benchmark.bracketLabel else "참고 평균",
                        totalFeedMl = totalFeedMl,
                        feedMinMl = benchmark.feedMinMl,
                        feedMaxMl = benchmark.feedMaxMl,
                        feedEval = feedEval,
                        totalSleepMins = totalSleepMins.toInt(),
                        sleepMinMinutes = benchmark.sleepMinMinutes,
                        sleepMaxMinutes = benchmark.sleepMaxMinutes,
                        sleepEval = sleepEval
                    )
                }
            }
        }

        // 5. 타임라인
        if (dateLogs.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "이 날짜에는 기록된 육아 일지가 없습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(dateLogs, key = { it.id }) { log ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = formatBabyLogTitle(log),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = buildString {
                                    append(formatTimeHm(log.startedAt, zone))
                                    if (log.endedAt != null) {
                                        append(" ~ ${formatTimeHm(log.endedAt, zone)}")
                                    }
                                    if (log.recordedByName.isNotBlank()) {
                                        append(" · ${log.recordedByName}")
                                    }
                                    if (log.memo.isNotBlank()) {
                                        append(" · ${log.memo}")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { onDeleteLog(log) }) {
                            Text("삭제", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
        }
    }

    if (showProfileDialog) {
        BabyProfileDialog(
            initialName = babyProfile?.name ?: "신유하",
            initialBirthDate = babyProfile?.birthDate?.take(10)?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            } ?: LocalDate.of(2026, 2, 11),
            initialGender = babyProfile?.gender ?: "female",
            onSave = { name, dateStr, gender ->
                showProfileDialog = false
                onSaveProfile(name, dateStr, gender)
            },
            onDismiss = { showProfileDialog = false }
        )
    }

    if (showFeedDialog) {
        FeedInputDialog(
            onSave = { ml, memo ->
                showFeedDialog = false
                onAddFeed(ml, memo)
            },
            onDismiss = { showFeedDialog = false }
        )
    }

    if (showFoodDialog) {
        FoodInputDialog(
            onSave = { food, memo, isNewFood, reaction ->
                showFoodDialog = false
                onAddFood(food, memo, isNewFood, reaction)
            },
            onDismiss = { showFoodDialog = false }
        )
    }

    if (showDiaperDialog) {
        AlertDialog(
            onDismissRequest = { showDiaperDialog = false },
            title = { Text("🧷 기저귀 기록") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { showDiaperDialog = false; onAddDiaper("pee") },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("💧 소변") }
                    Button(
                        onClick = { showDiaperDialog = false; onAddDiaper("poop") },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("💩 대변") }
                    Button(
                        onClick = { showDiaperDialog = false; onAddDiaper("both") },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("💧💩 소변 + 대변") }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showDiaperDialog = false }) { Text("닫기") }
            }
        )
    }

    if (showTempDialog) {
        TempMedicineDialog(
            onSave = { temp, memo ->
                showTempDialog = false
                onAddTempOrMed(temp, memo)
            },
            onDismiss = { showTempDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun BabyProfileDialog(
    initialName: String,
    initialBirthDate: LocalDate,
    initialGender: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var birthDate by remember { mutableStateOf(initialBirthDate) }
    var gender by remember { mutableStateOf(initialGender) }
    var showDatePicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("👶 아기 프로필 설정") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("아기 이름 / 태명") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = gender == "female",
                        onClick = { gender = "female" },
                        label = { Text("👧 여자아이") }
                    )
                    FilterChip(
                        selected = gender == "male",
                        onClick = { gender = "male" },
                        label = { Text("👦 남자아이") }
                    )
                }
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("출생일: $birthDate")
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(name.trim().ifEmpty { "신유하" }, birthDate.toString(), gender) }) {
                Text("저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = birthDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        birthDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showDatePicker = false
                }) { Text("확인") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("취소") }
            }
        ) {
            DatePicker(state = state)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeedInputDialog(
    onSave: (Int?, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var mlText by remember { mutableStateOf("120") }
    var memo by remember { mutableStateOf("") }
    val presets = listOf(60, 80, 100, 120, 160, 200, 240)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🍼 수유 기록") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { ml ->
                        FilterChip(
                            selected = mlText == ml.toString(),
                            onClick = { mlText = ml.toString() },
                            label = { Text("${ml}ml") }
                        )
                    }
                }
                OutlinedTextField(
                    value = mlText,
                    onValueChange = { mlText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("용량 (ml, 모유 직수 시 비워두세요)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("메모 (예: 직수 15분, 트림 완료)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(mlText.toIntOrNull(), memo) }) { Text("기록") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodInputDialog(
    onSave: (String, String, Boolean, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    var foodText by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
    var isNewFood by remember { mutableStateOf(false) }
    var allergyReaction by remember { mutableStateOf("none") }
    val quickFoods = listOf("쌀미음", "소고기 미음", "이유식", "분유", "바나나", "과일퓨레", "보리차/물")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🥣 먹은 음식 / 이유식 기록") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickFoods.forEach { item ->
                        FilterChip(
                            selected = foodText == item,
                            onClick = { foodText = item },
                            label = { Text(item) }
                        )
                    }
                }
                OutlinedTextField(
                    value = foodText,
                    onValueChange = { foodText = it },
                    label = { Text("먹은 음식 (예: 소고기 애호박 죽 80g)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Checkbox(checked = isNewFood, onCheckedChange = { isNewFood = it })
                    Text("새 식재료 처음 시도", style = MaterialTheme.typography.bodySmall)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("none" to "이상없음", "mild" to "경미반응", "severe" to "주의필요").forEach { (k, label) ->
                        FilterChip(
                            selected = allergyReaction == k,
                            onClick = { allergyReaction = k },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("메모 (반응, 알레르기 등)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (foodText.isNotBlank()) onSave(foodText.trim(), memo, isNewFood, allergyReaction) },
                enabled = foodText.isNotBlank()
            ) { Text("기록") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TempMedicineDialog(
    onSave: (Double?, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var tempText by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
    val quickMeds = listOf("해열제", "유산균", "비타민D", "콧물약")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🌡️ 체온 / 투약 기록") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = tempText,
                    onValueChange = { tempText = it },
                    label = { Text("체온 (°C, 예: 37.4)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickMeds.forEach { med ->
                        FilterChip(
                            selected = memo == med,
                            onClick = { memo = med },
                            label = { Text(med) }
                        )
                    }
                }
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("약 이름 / 증상 메모") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val parsedTemp = tempText.trim().toDoubleOrNull()
            Button(
                onClick = { onSave(parsedTemp, memo) },
                enabled = parsedTemp != null || memo.isNotBlank()
            ) { Text("기록") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        }
    )
}

private fun logLocalDate(iso: String, zone: ZoneId): LocalDate =
    runCatching { Instant.parse(iso).atZone(zone).toLocalDate() }.getOrDefault(LocalDate.now())

private fun formatTimeHm(iso: String, zone: ZoneId): String =
    runCatching {
        Instant.parse(iso).atZone(zone).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
    }.getOrDefault("")

private fun formatElapsedSince(iso: String): String {
    val mins = runCatching {
        Duration.between(Instant.parse(iso), Instant.now()).toMinutes().coerceAtLeast(0)
    }.getOrDefault(0L)
    val h = mins / 60
    val m = mins % 60
    return when {
        h > 0 -> "${h}시간 ${m}분 전"
        m > 0 -> "${m}분 전"
        else -> "방금 전"
    }
}

private fun formatMinutesKo(totalMins: Long): String {
    val h = totalMins / 60
    val m = totalMins % 60
    return if (h > 0) "${h}시간 ${m}분" else "${m}분"
}

private fun formatBabyLogTitle(log: BabyLogEntity): String = when (log.category) {
    "feed" -> "🍼 수유 " + (log.amountMl?.let { "${it}ml" } ?: "완료")
    "food" -> "🥣 ${log.foodText ?: "식사/음식"}"
    "sleep" -> if (log.endedAt == null) {
        "😴 잠듦 (수면 중)"
    } else {
        val mins = runCatching {
            Duration.between(Instant.parse(log.startedAt), Instant.parse(log.endedAt)).toMinutes().coerceAtLeast(0)
        }.getOrDefault(0L)
        "😴 수면 (${formatMinutesKo(mins)})"
    }
    "diaper" -> when (log.diaperKind) {
        "pee" -> "💧 기저귀 (소변)"
        "poop" -> "💩 기저귀 (대변)"
        else -> "💧💩 기저귀 (소변+대변)"
    }
    "temp" -> "🌡️ 체온 ${log.temperature?.let { "${it}°C" } ?: ""}".trim()
    "medicine" -> "💊 투약"
    "bath" -> "🛁 목욕"
    "growth" -> {
        val parts = buildList {
            log.weightKg?.let { add("${it}kg") }
            log.heightCm?.let { add("${it}cm") }
            log.headCm?.let { add("머리 ${it}cm") }
        }
        "📏 성장측정 ${parts.joinToString(" · ")}".trim()
    }
    "photo" -> "📷 사진 일기"
    else -> "📝 육아 메모"
}

private data class BabyAgeBenchmarkKo(
    val monthsOld: Int,
    val bracketLabel: String,
    val feedMinMl: Int,
    val feedMaxMl: Int,
    val sleepMinMinutes: Int,
    val sleepMaxMinutes: Int,
)

private enum class BabyMetricStatusKo { NONE, LOW, NORMAL, HIGH }

private data class BabyRangeEvalKo(
    val status: BabyMetricStatusKo,
    val statusLabel: String,
    val valueRatio: Float,
    val minRatio: Float,
    val maxRatio: Float,
    val midRatio: Float,
)

private fun getBabyAgeBenchmarkKo(birthDateStr: String?, targetDate: LocalDate): BabyAgeBenchmarkKo {
    val monthsOld = runCatching {
        if (birthDateStr.isNullOrBlank()) return@runCatching 9
        val birth = LocalDate.parse(birthDateStr.take(10))
        val diffDays = ChronoUnit.DAYS.between(birth, targetDate).coerceAtLeast(0L)
        (diffDays / 30.4375).toInt().coerceAtLeast(0)
    }.getOrDefault(9)

    return when {
        monthsOld <= 1 -> BabyAgeBenchmarkKo(monthsOld, "생후 0~1개월 평균", 500, 750, 900, 1020)
        monthsOld <= 3 -> BabyAgeBenchmarkKo(monthsOld, "생후 2~3개월 평균", 700, 950, 840, 960)
        monthsOld <= 5 -> BabyAgeBenchmarkKo(monthsOld, "생후 4~5개월 평균", 800, 1000, 840, 900)
        monthsOld <= 8 -> BabyAgeBenchmarkKo(monthsOld, "생후 6~8개월 평균", 700, 900, 810, 870)
        monthsOld <= 11 -> BabyAgeBenchmarkKo(monthsOld, "생후 9~11개월 평균", 550, 750, 780, 840)
        monthsOld <= 17 -> BabyAgeBenchmarkKo(monthsOld, "생후 12~17개월 평균", 400, 550, 750, 810)
        else -> BabyAgeBenchmarkKo(monthsOld, "생후 18개월+ 평균", 350, 500, 690, 780)
    }
}

private fun evaluateBabyMetricRange(value: Int, min: Int, max: Int): BabyRangeEvalKo {
    val (status, label) = when {
        value <= 0 -> BabyMetricStatusKo.NONE to "기록 대기"
        value < min -> BabyMetricStatusKo.LOW to "평균보다 조금 적음"
        value <= max -> BabyMetricStatusKo.NORMAL to "또래 평균 범위"
        else -> BabyMetricStatusKo.HIGH to "평균보다 넉넉함"
    }
    val chartMax = maxOf(
        ((kotlin.math.ceil(max * 1.35 / 50.0) * 50.0).toInt()),
        ((kotlin.math.ceil(value * 1.12 / 50.0) * 50.0).toInt()),
        100
    ).toFloat()
    fun ratio(v: Float) = (v / chartMax).coerceIn(0f, 1f)
    return BabyRangeEvalKo(
        status = status,
        statusLabel = label,
        valueRatio = ratio(value.toFloat()),
        minRatio = ratio(min.toFloat()),
        maxRatio = ratio(max.toFloat()),
        midRatio = ratio((min + max) / 2f),
    )
}

@Composable
private fun BabyStatTile(
    modifier: Modifier = Modifier,
    iconRes: Int,
    tintColor: Color,
    label: String,
    value: String,
    subText: String,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = tintColor.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, tintColor.copy(alpha = 0.24f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(tintColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = label,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subText,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BabyDayRhythmChart(
    dateLogs: List<BabyLogEntity>,
    selectedDate: LocalDate,
    today: LocalDate,
    zone: ZoneId,
) {
    val nowTime = remember(selectedDate) { Instant.now().atZone(zone).toLocalTime() }
    val nowMinute = nowTime.hour * 60 + nowTime.minute

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "24시간 하루 리듬",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RhythmLegendDot(Color(0xFF0EA5E9), "수유")
                    RhythmLegendDot(Color(0xFF6366F1), "수면")
                    RhythmLegendDot(Color(0xFF10B981), "이유식")
                    RhythmLegendDot(Color(0xFFF59E0B), "기저귀")
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp),
                contentAlignment = Alignment.Center
            ) {
                val trackBg = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val radius = CornerRadius(14f, 14f)
                    drawRoundRect(color = trackBg, cornerRadius = radius)
                    // 밤 시간대 음영 (0~6시, 20~24시)
                    drawRect(
                        color = Color(0xFF6366F1).copy(alpha = 0.08f),
                        topLeft = Offset.Zero,
                        size = Size(w * 0.25f, h)
                    )
                    drawRect(
                        color = Color(0xFF6366F1).copy(alpha = 0.08f),
                        topLeft = Offset(w * (20f / 24f), 0f),
                        size = Size(w * (4f / 24f), h)
                    )

                    // 수면 구간 블록
                    dateLogs.filter { it.category == "sleep" }.forEach { log ->
                        val startTime = runCatching { Instant.parse(log.startedAt).atZone(zone) }.getOrNull() ?: return@forEach
                        val startMin = (startTime.hour * 60 + startTime.minute).toFloat()
                        val endMin = if (log.endedAt != null) {
                            val endZoned = runCatching { Instant.parse(log.endedAt).atZone(zone) }.getOrNull()
                            if (endZoned != null && endZoned.toLocalDate() == selectedDate) {
                                (endZoned.hour * 60 + endZoned.minute).toFloat()
                            } else 1440f
                        } else {
                            if (selectedDate == today) maxOf(startMin + 15f, nowMinute.toFloat()) else minOf(1440f, startMin + 60f)
                        }
                        val clampedEnd = endMin.coerceIn(startMin + 15f, 1440f)
                        val left = (startMin / 1440f) * w
                        val spanW = maxOf(6f, ((clampedEnd - startMin) / 1440f) * w)
                        drawRoundRect(
                            color = Color(0xFF6366F1).copy(alpha = if (log.endedAt == null) 0.65f else 0.45f),
                            topLeft = Offset(left, h * 0.18f),
                            size = Size(spanW, h * 0.64f),
                            cornerRadius = CornerRadius(8f, 8f)
                        )
                    }

                    // 수유/이유식/기저귀 포인트 마커
                    dateLogs.filter { it.category != "sleep" }.forEach { log ->
                        val t = runCatching { Instant.parse(log.startedAt).atZone(zone) }.getOrNull() ?: return@forEach
                        val minute = (t.hour * 60 + t.minute).toFloat()
                        val cx = ((minute / 1440f) * w).coerceIn(8f, w - 8f)
                        val color = when (log.category) {
                            "feed" -> Color(0xFF0EA5E9)
                            "food" -> Color(0xFF10B981)
                            "diaper" -> Color(0xFFF59E0B)
                            else -> Color(0xFFEF4444)
                        }
                        drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 8.5f, center = Offset(cx, h / 2f))
                        drawCircle(color = color, radius = 6.2f, center = Offset(cx, h / 2f))
                    }
                }
                if (dateLogs.isEmpty()) {
                    Text(
                        text = "기록이 쌓이면 하루 리듬이 채워져요",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("0시", "6시", "12시", "18시", "24시").forEach { tick ->
                    Text(
                        text = tick,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 10.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun RhythmLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun BabyBenchmarkSection(
    bracketLabel: String,
    totalFeedMl: Int,
    feedMinMl: Int,
    feedMaxMl: Int,
    feedEval: BabyRangeEvalKo,
    totalSleepMins: Int,
    sleepMinMinutes: Int,
    sleepMaxMinutes: Int,
    sleepEval: BabyRangeEvalKo,
) {
    val sleepRangeText = remember(sleepMinMinutes, sleepMaxMinutes) {
        fun fmtH(m: Int): String = if (m % 60 == 0) "${m / 60}" else String.format("%.1f", m / 60.0)
        "평균 ${fmtH(sleepMinMinutes)}~${fmtH(sleepMaxMinutes)}시간"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "또래 평균과 비교",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = bracketLabel,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            BabyRangeComparisonRow(
                iconRes = R.drawable.ic_baby_bottle,
                title = "하루 수유량",
                rangeHint = "평균 ${feedMinMl}~${feedMaxMl}ml",
                valueText = "${totalFeedMl}ml",
                barColor = Color(0xFF0EA5E9),
                eval = feedEval
            )

            BabyRangeComparisonRow(
                iconRes = R.drawable.ic_baby_moon,
                title = "하루 수면",
                rangeHint = sleepRangeText,
                valueText = formatMinutesKo(totalSleepMins.toLong()),
                barColor = Color(0xFF6366F1),
                eval = sleepEval
            )

            Text(
                text = "※ 일반적인 월령별 참고 평균이며 아이마다 차이가 있을 수 있어요.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun BabyRangeComparisonRow(
    iconRes: Int,
    title: String,
    rangeHint: String,
    valueText: String,
    barColor: Color,
    eval: BabyRangeEvalKo,
) {
    val (pillBg, pillFg) = when (eval.status) {
        BabyMetricStatusKo.NONE -> Color(0xFF94A3B8).copy(alpha = 0.16f) to MaterialTheme.colorScheme.onSurfaceVariant
        BabyMetricStatusKo.LOW -> Color(0xFFF59E0B).copy(alpha = 0.16f) to Color(0xFFD97706)
        BabyMetricStatusKo.NORMAL -> Color(0xFF10B981).copy(alpha = 0.16f) to Color(0xFF059669)
        BabyMetricStatusKo.HIGH -> Color(0xFF0EA5E9).copy(alpha = 0.16f) to Color(0xFF0284C7)
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    painter = painterResource(id = iconRes),
                    contentDescription = title,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = "($rangeHint)",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold
                )
                Surface(shape = RoundedCornerShape(999.dp), color = pillBg) {
                    Text(
                        text = eval.statusLabel,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = pillFg,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    )
                }
            }
        }

        val trackBg = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
        ) {
            val w = size.width
            val h = size.height
            val radius = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(color = trackBg, cornerRadius = radius)

            // 또래 평균 범위 밴드
            val rangeLeft = eval.minRatio * w
            val rangeWidth = ((eval.maxRatio - eval.minRatio) * w).coerceAtLeast(4f)
            drawRect(
                color = Color(0xFF10B981).copy(alpha = 0.24f),
                topLeft = Offset(rangeLeft, 0f),
                size = Size(rangeWidth, h)
            )

            // 평균 중앙 점선
            val midX = eval.midRatio * w
            drawLine(
                color = Color(0xFF059669).copy(alpha = 0.75f),
                start = Offset(midX, 0f),
                end = Offset(midX, h),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
            )

            // 우리 아기 실제 기록 바
            if (eval.valueRatio > 0f) {
                val fillW = (eval.valueRatio * w).coerceAtLeast(h)
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset.Zero,
                    size = Size(fillW, h),
                    cornerRadius = radius
                )
            }
        }
    }
}
