package com.calwidget.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    onAddFood: (foodText: String, memo: String) -> Unit,
    onStartSleep: () -> Unit,
    onEndSleep: (BabyLogEntity) -> Unit,
    onAddDiaper: (kind: String) -> Unit,
    onAddTempOrMed: (temp: Double?, memo: String) -> Unit,
    onDeleteLog: (BabyLogEntity) -> Unit,
) {
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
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
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("50·100·200일·첫돌·예방접종 달력 자동 등록", fontSize = 12.sp)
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
                            Text("수유", fontSize = 13.sp)
                        }
                        Button(
                            onClick = { showFoodDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("밥/음식", fontSize = 13.sp)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (activeSleep != null) {
                            Button(
                                onClick = { onEndSleep(activeSleep) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("깸 기록", fontSize = 13.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onStartSleep,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("잠듦", fontSize = 13.sp)
                            }
                        }
                        OutlinedButton(
                            onClick = { showDiaperDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("기저귀", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { showTempDialog = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("체온/약", fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // 4. 날짜 선택 & 하루 요약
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
                        TextButton(onClick = { selectedDate = selectedDate.minusDays(1) }) { Text("‹ 어제") }
                        Text(
                            text = if (selectedDate == today) "오늘 요약 ($selectedDate)" else "$selectedDate 요약",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(onClick = { selectedDate = selectedDate.plusDays(1) }) { Text("내일 ›") }
                    }
                    Text(
                        text = "수유 ${feedCount}회 (${totalFeedMl}ml) · 수면 ${formatMinutesKo(totalSleepMins)} · 소변 ${peeCount} · 대변 ${poopCount}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                    )
                    if (foodList.isNotEmpty()) {
                        Text(
                            text = "먹은 음식: ${foodList.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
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
            onSave = { food, memo ->
                showFoodDialog = false
                onAddFood(food, memo)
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
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var foodText by remember { mutableStateOf("") }
    var memo by remember { mutableStateOf("") }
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
                onClick = { if (foodText.isNotBlank()) onSave(foodText.trim(), memo) },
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
    else -> "📝 육아 메모"
}
