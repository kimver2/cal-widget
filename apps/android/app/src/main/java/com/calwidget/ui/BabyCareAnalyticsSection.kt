package com.calwidget.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.calwidget.data.BabyCareAnalytics
import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.BabyProfileEntity
import com.calwidget.reminder.BabyReminderScheduler
import com.calwidget.reminder.BabyReminderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BabyPredictionAndReminderCard(
    babyProfile: BabyProfileEntity?,
    logs: List<BabyLogEntity>,
    onSettingsChanged: () -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val hmFmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var settings by remember { mutableStateOf(BabyReminderScheduler.getSettings(context)) }
    var showConfig by remember { mutableStateOf(false) }

    val predictions = remember(logs, babyProfile?.birthDate, settings) {
        BabyCareAnalytics.computePredictions(
            logs = logs,
            birthDateStr = babyProfile?.birthDate ?: "2026-02-11",
            customFeedIntervalMins = settings.feedIntervalMins,
            customWakeWindowMins = settings.wakeWindowMins,
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "다음 수유 · 낮잠 예상 (Wake Window)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { showConfig = !showConfig }) {
                    Text(
                        if (showConfig) "접기" else "알림 설정",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val feedText = predictions.nextFeedAtMs?.let { ms ->
                val hm = Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().format(hmFmt)
                val rem = predictions.feedRemainingMins ?: 0
                val remStr = if (predictions.isFeedOverdue) "${abs(rem)}분 경과" else "${rem}분 후"
                "🍼 다음 수유 예상: $hm ($remStr)"
            } ?: "🍼 수유 기록 후 다음 예상 시각이 계산됩니다."

            val napText = when {
                predictions.isSleeping -> "😴 현재 수면 중 (기상 후 낮잠 예상 계산)"
                predictions.nextNapAtMs != null -> {
                    val hm = Instant.ofEpochMilli(predictions.nextNapAtMs).atZone(zone).toLocalTime().format(hmFmt)
                    val rem = predictions.napRemainingMins ?: 0
                    val remStr = if (predictions.isNapOverdue) "${abs(rem)}분 경과" else "${rem}분 후"
                    "😴 다음 낮잠 예상: $hm ($remStr · 깨시 ${predictions.wakeWindowMinMins}~${predictions.wakeWindowMaxMins}분)"
                }
                else -> "😴 수면 기록 후 낮잠 예상 시각이 계산됩니다."
            }

            Text(text = feedText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text(text = napText, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)

            if (showConfig) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("수유 간격 알림", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = settings.feedEnabled,
                        onCheckedChange = { checked ->
                            settings = settings.copy(feedEnabled = checked)
                            BabyReminderScheduler.saveSettings(context, settings)
                            onSettingsChanged()
                        },
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(150 to "2.5시간", 180 to "3시간", 210 to "3.5시간", 240 to "4시간").forEach { (mins, label) ->
                        FilterChip(
                            selected = settings.feedIntervalMins == mins,
                            onClick = {
                                settings = settings.copy(feedIntervalMins = mins)
                                BabyReminderScheduler.saveSettings(context, settings)
                                onSettingsChanged()
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("낮잠(Wake Window) 알림", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = settings.napEnabled,
                        onCheckedChange = { checked ->
                            settings = settings.copy(napEnabled = checked)
                            BabyReminderScheduler.saveSettings(context, settings)
                            onSettingsChanged()
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun BabyTrendAndCsvSection(
    logs: List<BabyLogEntity>,
    selectedDate: LocalDate,
    babyName: String,
) {
    val context = LocalContext.current
    var days by remember { mutableStateOf(7) }
    var shareMsg by remember { mutableStateOf<String?>(null) }

    val series = remember(logs, selectedDate, days) {
        BabyCareAnalytics.buildTrendSeries(logs, selectedDate, days)
    }
    val maxFeed = remember(series) { (series.maxOfOrNull { it.totalFeedMl } ?: 0).coerceAtLeast(800) }
    val maxSleep = remember(series) { (series.maxOfOrNull { it.totalSleepMins } ?: 0L).coerceAtLeast(720L) }
    val avgFeed = remember(series) { series.map { it.totalFeedMl }.average().toInt() }
    val avgSleepH = remember(series) {
        String.format("%.1f", series.map { it.totalSleepMins }.average() / 60.0)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            "수유·수면 추세 (${days}일)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "일평균 수유 ${avgFeed}ml · 수면 ${avgSleepH}시간",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = days == 7, onClick = { days = 7 }, label = { Text("7일") })
                        FilterChip(selected = days == 30, onClick = { days = 30 }, label = { Text("30일") })
                    }
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                ) {
                    val w = size.width
                    val h = size.height - 16f
                    val slotW = w / series.size.coerceAtLeast(1)
                    val barW = (slotW * 0.55f).coerceAtLeast(4f)
                    val sleepPath = Path()

                    series.forEachIndexed { idx, item ->
                        val x = idx * slotW + (slotW - barW) / 2f
                        val barH = (item.totalFeedMl.toFloat() / maxFeed.toFloat()) * (h - 12f)
                        drawRoundRect(
                            color = Color(0xFF2563EB).copy(alpha = 0.78f),
                            topLeft = Offset(x, h - barH),
                            size = Size(barW, barH.coerceAtLeast(2f)),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                        val cx = idx * slotW + slotW / 2f
                        val cy = h - (item.totalSleepMins.toFloat() / maxSleep.toFloat()) * (h - 12f)
                        if (idx == 0) sleepPath.moveTo(cx, cy) else sleepPath.lineTo(cx, cy)
                    }
                    drawPath(
                        path = sleepPath,
                        color = Color(0xFF6366F1),
                        style = Stroke(width = 4f),
                    )
                }
                Text(
                    "■ 파랑 막대: 수유량(ml)   ━ 보라 선: 수면시간(h)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "병원 제출용 CSV 내보내기",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "수유·이유식·수면·체온·성장·기저귀 기록 전체를 CSV 파일로 내보내 공유합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = {
                        runCatching {
                            val csv = BabyCareAnalytics.buildBabyLogsCsv(logs, babyName)
                            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                            val file = File(dir, "baby_care_${selectedDate}.csv")
                            file.writeText(csv, Charsets.UTF_8)
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file,
                            )
                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/csv"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_SUBJECT, "${babyName} 육아 기록 (${selectedDate})")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(shareIntent, "육아 기록 CSV 공유"))
                            shareMsg = "CSV 공유 시트를 열었습니다."
                        }.onFailure {
                            shareMsg = "CSV 내보내기 실패: ${it.message}"
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("병원 제출용 CSV 내보내기 · 공유")
                }
                shareMsg?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

@Composable
fun BabyGrowthSection(
    babyProfile: BabyProfileEntity?,
    logs: List<BabyLogEntity>,
    onSaveGrowth: (weightKg: Double?, heightCm: Double?, headCm: Double?, memo: String) -> Unit,
) {
    var weightText by remember { mutableStateOf("") }
    var heightText by remember { mutableStateOf("") }
    var headText by remember { mutableStateOf("") }
    var memoText by remember { mutableStateOf("") }

    val series = remember(logs, babyProfile?.birthDate) {
        BabyCareAnalytics.extractGrowthSeries(logs, babyProfile?.birthDate)
    }
    val gender = babyProfile?.gender ?: "female"
    val weightPoints = remember(series) { series.filter { it.weightKg != null } }
    val latest = series.lastOrNull()
    val whoLatest = remember(latest, gender) {
        BabyCareAnalytics.getWhoGrowthReference(latest?.monthsOld ?: 9.0, gender)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("성장 측정 입력", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = weightText,
                        onValueChange = { weightText = it },
                        label = { Text("몸무게(kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { heightText = it },
                        label = { Text("키(cm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = headText,
                        onValueChange = { headText = it },
                        label = { Text("머리(cm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = memoText,
                    onValueChange = { memoText = it },
                    label = { Text("메모 (영유아검진 등)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        val w = weightText.toDoubleOrNull()
                        val h = heightText.toDoubleOrNull()
                        val hd = headText.toDoubleOrNull()
                        if (w != null || h != null || hd != null) {
                            onSaveGrowth(w, h, hd, memoText)
                            weightText = ""
                            heightText = ""
                            headText = ""
                            memoText = ""
                        }
                    },
                    enabled = weightText.toDoubleOrNull() != null || heightText.toDoubleOrNull() != null || headText.toDoubleOrNull() != null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("성장 기록 저장")
                }
                if (latest != null) {
                    Text(
                        "최근(${latest.date} · ${latest.monthsOld}개월): ${latest.weightKg ?: "-"}kg / ${latest.heightCm ?: "-"}cm / 머리 ${latest.headCm ?: "-"}cm (WHO 50%: ${whoLatest.weightKgP50}kg · ${whoLatest.heightCmP50}cm)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("체중 성장 곡선 (WHO 50% 점선 포함)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (weightPoints.isEmpty()) {
                    Text("몸무게를 기록하면 성장 곡선이 표시됩니다.", style = MaterialTheme.typography.bodySmall)
                } else {
                    val maxW = (weightPoints.maxOfOrNull { it.weightKg ?: 0.0 } ?: 10.0)
                        .coerceAtLeast(whoLatest.weightKgP50 + 2.0)
                        .toFloat()
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                    ) {
                        val actualPath = Path()
                        val whoPath = Path()
                        val count = weightPoints.size
                        weightPoints.forEachIndexed { idx, p ->
                            val x = if (count == 1) size.width / 2f else 24f + (idx.toFloat() / (count - 1)) * (size.width - 48f)
                            val y = size.height - 16f - (((p.weightKg ?: 0.0).toFloat() / maxW) * (size.height - 32f))
                            val whoW = BabyCareAnalytics.getWhoGrowthReference(p.monthsOld, gender).weightKgP50.toFloat()
                            val wy = size.height - 16f - ((whoW / maxW) * (size.height - 32f))
                            if (idx == 0) {
                                actualPath.moveTo(x, y)
                                whoPath.moveTo(x, wy)
                            } else {
                                actualPath.lineTo(x, y)
                                whoPath.lineTo(x, wy)
                            }
                        }
                        drawPath(
                            path = whoPath,
                            color = Color(0xFF94A3B8),
                            style = Stroke(width = 3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                        )
                        drawPath(
                            path = actualPath,
                            color = Color(0xFF10B981),
                            style = Stroke(width = 5f),
                        )
                        weightPoints.forEachIndexed { idx, p ->
                            val x = if (count == 1) size.width / 2f else 24f + (idx.toFloat() / (count - 1)) * (size.width - 48f)
                            val y = size.height - 16f - (((p.weightKg ?: 0.0).toFloat() / maxW) * (size.height - 32f))
                            drawCircle(color = Color(0xFF10B981), radius = 8f, center = Offset(x, y))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BabyFoodChecklistSection(logs: List<BabyLogEntity>) {
    val items = remember(logs) { BabyCareAnalytics.extractNewFoodChecklist(logs) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("이유식 식재료 · 알레르기 체크리스트", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("총 ${items.size}종", style = MaterialTheme.typography.labelSmall)
            }
            if (items.isEmpty()) {
                Text(
                    "이유식 기록 시 '새 식재료'와 알레르기 반응을 체크하면 자동 누적됩니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items.forEach { item ->
                    val (label, color) = when (item.latestReaction) {
                        "severe" -> "주의 필요" to Color(0xFFDC2626)
                        "mild" -> "경미 반응" to Color(0xFFD97706)
                        "none" -> "이상 없음" to Color(0xFF059669)
                        else -> "미체크" to Color(0xFF64748B)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${item.foodName}${if (item.isNewFood) " 🆕" else ""}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "첫 시도 ${item.firstDate} · ${item.tryCount}회",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, color),
                            color = color.copy(alpha = 0.1f),
                        ) {
                            Text(
                                text = label,
                                color = color,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BabyPhotoDiarySection(
    logs: List<BabyLogEntity>,
    onUploadPhoto: suspend (jpegBytes: ByteArray, memo: String) -> Result<Unit>,
    onLoadPhotoBytes: suspend (storagePath: String) -> ByteArray?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var memo by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    val bitmapCache = remember { mutableStateMapOf<String, Bitmap>() }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val photoLogs = remember(logs) {
        logs.filter { it.deletedAt == null && it.category == "photo" && !it.photoStoragePath.isNullOrBlank() }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            uploading = true
            statusMsg = null
            val result = runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val original = BitmapFactory.decodeStream(stream) ?: error("이미지를 디코딩할 수 없습니다.")
                        val maxDim = 1440
                        val scale = minOf(1f, maxDim.toFloat() / maxOf(original.width, original.height))
                        val scaled = if (scale < 1f) {
                            Bitmap.createScaledBitmap(
                                original,
                                (original.width * scale).toInt().coerceAtLeast(1),
                                (original.height * scale).toInt().coerceAtLeast(1),
                                true,
                            )
                        } else {
                            original
                        }
                        ByteArrayOutputStream().use { out ->
                            scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            out.toByteArray()
                        }
                    } ?: error("이미지 파일을 열 수 없습니다.")
                }
                onUploadPhoto(bytes, memo).getOrThrow()
            }
            uploading = false
            result.onSuccess {
                memo = ""
                statusMsg = "사진 일기를 저장했습니다."
            }.onFailure {
                statusMsg = "업로드 실패: ${it.message}"
            }
        }
    }

    LaunchedEffect(photoLogs) {
        for (log in photoLogs.take(24)) {
            val path = log.photoStoragePath ?: continue
            if (bitmapCache.containsKey(log.id)) continue
            val bytes = withContext(Dispatchers.IO) { onLoadPhotoBytes(path) } ?: continue
            val bmp = withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
            if (bmp != null) bitmapCache[log.id] = bmp
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("아기 사진 일기", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = memo,
                    onValueChange = { memo = it },
                    label = { Text("오늘의 한 줄 일기") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = { launcher.launch("image/*") },
                    enabled = !uploading,
                ) {
                    Text(if (uploading) "업로드..." else "사진 선택")
                }
            }
            statusMsg?.let { Text(it, style = MaterialTheme.typography.labelSmall) }

            if (photoLogs.isEmpty()) {
                Text(
                    "아직 등록된 사진 일기가 없습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                photoLogs.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        rowItems.forEach { log ->
                            val bmp = bitmapCache[log.id]
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .clickable(enabled = bmp != null) { previewBitmap = bmp },
                            ) {
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = log.memo,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("로딩", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Text(
                                    text = log.memo.ifBlank { log.startedAt.take(10) },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(4.dp),
                                )
                            }
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }

    previewBitmap?.let { bmp ->
        Dialog(onDismissRequest = { previewBitmap = null }) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "확대 사진",
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { previewBitmap = null },
            )
        }
    }
}
