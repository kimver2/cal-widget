package com.calwidget.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.calwidget.data.CalendarFeatures
import com.calwidget.data.ParsedIcsEvent
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import com.calwidget.data.remote.PendingInvitationRemote
import io.github.jan.supabase.auth.status.SessionStatus
import java.io.File
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAccountTab(
    sessionStatus: SessionStatus?,
    userEmail: String?,
    isAuthBusy: Boolean,
    authErrorMessage: String?,
    calendars: List<CalendarEntity>,
    currentUserId: String? = null,
    themeMode: String,
    firstDayOfWeek: Int,
    showHolidays: Boolean,
    showLunar: Boolean,
    onSignInEmail: (String, String) -> Unit,
    onSignUpEmail: (String, String) -> Unit,
    onSignInGoogle: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onToggleCalendarVisibility: (CalendarEntity) -> Unit,
    onDeleteCalendar: (CalendarEntity) -> Unit = {},
    onChangeThemeMode: (String) -> Unit,
    onChangeFirstDayOfWeek: (Int) -> Unit,
    onChangeShowHolidays: (Boolean) -> Unit,
    onChangeShowLunar: (Boolean) -> Unit,
    currentVersionLabel: String = "",
    isCheckingUpdate: Boolean = false,
    updateStatusMessage: String? = null,
    onCheckForUpdate: () -> Unit = {},
    hasNotificationPermission: Boolean = true,
    canScheduleExactAlarms: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    onOpenExactAlarmSettings: () -> Unit = {},
    onSendTestNotification: () -> Unit = {},
    events: List<EventEntity> = emptyList(),
    onImportIcsEvents: (List<ParsedIcsEvent>) -> Unit = {},
) {
    val context = LocalContext.current
    val icsOpenLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()?.let { text ->
            val parsed = CalendarFeatures.parseIcsEvents(text)
            if (parsed.isNotEmpty()) {
                onImportIcsEvents(parsed)
            }
        }
    }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var inviteInput by remember { mutableStateOf("") }
    var pendingDeleteCalendar by remember { mutableStateOf<CalendarEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 계정 및 실시간 동기화 카드
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Supabase 계정 및 동기화", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                when (sessionStatus) {
                    is SessionStatus.Authenticated -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF10B981))
                            )
                            Text(
                                text = "동기화 연결됨 (${userEmail ?: "계정 로그인됨"})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onSyncNow, enabled = !isAuthBusy) {
                                Text("지금 동기화")
                            }
                            OutlinedButton(onClick = onSignOut, enabled = !isAuthBusy) {
                                Text("로그아웃")
                            }
                        }
                    }

                    is SessionStatus.Initializing -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("세션 확인 중...", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    else -> {
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("이메일") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("비밀번호") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSignInEmail(email.trim(), password) },
                                enabled = !isAuthBusy && email.isNotBlank() && password.isNotBlank()
                            ) {
                                Text("로그인")
                            }
                            OutlinedButton(
                                onClick = { onSignUpEmail(email.trim(), password) },
                                enabled = !isAuthBusy && email.isNotBlank() && password.isNotBlank()
                            ) {
                                Text("회원가입")
                            }
                            OutlinedButton(
                                onClick = onSignInGoogle,
                                enabled = !isAuthBusy
                            ) {
                                Text("Google")
                            }
                        }
                        Text(
                            text = "처음 이용 시 이메일·비밀번호 입력 후 '회원가입'을 먼저 진행해 주세요. (Google 로그인은 Supabase 대시보드에서 활성화 후 사용 가능합니다.)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!authErrorMessage.isNullOrBlank()) {
                    Text(
                        text = authErrorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // 2. 캘린더 표시 및 삭제 관리
        if (calendars.isNotEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                colors = androidx.compose.material3.CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                ),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("내 캘린더 관리", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    calendars.forEach { cal ->
                        val (canDelete, deleteReason) = checkCanDeleteCalendar(cal, calendars, currentUserId)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(parseColorHex(cal.color))
                                )
                                Text(cal.name, style = MaterialTheme.typography.bodyMedium)
                                if (cal.isDefault || (deleteReason?.contains("기본") == true)) {
                                    Text(
                                        text = "기본",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (canDelete) {
                                    TextButton(onClick = { pendingDeleteCalendar = cal }) {
                                        Text(
                                            text = "삭제",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                Switch(
                                    checked = cal.isVisible,
                                    onCheckedChange = { onToggleCalendarVisibility(cal) }
                                )
                            }
                        }
                    }
                }
            }
        }

        val deleteTarget = pendingDeleteCalendar
        if (deleteTarget != null) {
            AlertDialog(
                onDismissRequest = { pendingDeleteCalendar = null },
                title = { Text("캘린더 삭제") },
                text = {
                    Text("'${deleteTarget.name}' 캘린더를 삭제하시겠습니까?\n이 캘린더에 포함된 일정도 달력과 알림에서 숨겨집니다.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            onDeleteCalendar(deleteTarget)
                            pendingDeleteCalendar = null
                        }
                    ) {
                        Text("삭제", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteCalendar = null }) {
                        Text("취소")
                    }
                }
            )
        }

        // 4. 표시 설정
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("달력 표시 설정", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                Text("테마", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "시스템", "dark" to "다크", "light" to "라이트").forEach { (mode, label) ->
                        FilterChip(
                            selected = themeMode == mode,
                            onClick = { onChangeThemeMode(mode) },
                            label = { Text(label) }
                        )
                    }
                }

                Text("주 시작 요일", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = firstDayOfWeek == 0,
                        onClick = { onChangeFirstDayOfWeek(0) },
                        label = { Text("일요일") }
                    )
                    FilterChip(
                        selected = firstDayOfWeek == 1,
                        onClick = { onChangeFirstDayOfWeek(1) },
                        label = { Text("월요일") }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("한국 공휴일 표시")
                    Switch(checked = showHolidays, onCheckedChange = onChangeShowHolidays)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("음력 날짜 표시")
                    Switch(checked = showLunar, onCheckedChange = onChangeShowLunar)
                }
            }
        }

        // 5. 앱 업데이트
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("앱 버전 및 자동 업데이트", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (currentVersionLabel.isNotBlank()) {
                    Text("현재 버전: $currentVersionLabel", style = MaterialTheme.typography.bodyMedium)
                }
                if (!updateStatusMessage.isNullOrBlank()) {
                    Text(
                        updateStatusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Button(
                    onClick = onCheckForUpdate,
                    enabled = !isCheckingUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isCheckingUpdate) "업데이트 확인 중..." else "업데이트 확인 및 설치")
                }
            }
        }

        // 6. 일정 알림 설정 및 테스트
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("일정 알림", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = if (hasNotificationPermission) {
                        "알림 권한: 허용됨"
                    } else {
                        "알림 권한: 허용 필요 (미허용 시 알림이 표시되지 않습니다)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasNotificationPermission) Color(0xFF059669) else MaterialTheme.colorScheme.error
                )
                Text(
                    text = if (canScheduleExactAlarms) {
                        "정확한 시각 알람: 허용됨"
                    } else {
                        "정확한 시각 알람: 제한됨 (배터리 절전 영향 가능)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!hasNotificationPermission) {
                        Button(
                            onClick = onRequestNotificationPermission,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("알림 권한 허용")
                        }
                    }
                    if (!canScheduleExactAlarms) {
                        OutlinedButton(
                            onClick = onOpenExactAlarmSettings,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("정확한 알람 설정")
                        }
                    }
                }
                OutlinedButton(
                    onClick = onSendTestNotification,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("테스트 알림 보내기")
                }
            }
        }

        // 7. 캘린더 데이터 (ICS 내보내기 / 가져오기)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("캘린더 데이터 (ICS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = "다른 캘린더 앱과 .ics 파일로 일정을 주고받을 수 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val ics = CalendarFeatures.exportEventsToIcs(events, "CalWidget")
                                val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
                                val file = File(exportDir, "calwidget-${LocalDate.now()}.ics")
                                file.writeText(ics, Charsets.UTF_8)
                                val uri = FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    file
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/calendar"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "ICS 일정 내보내기"))
                            }
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text("📤 ICS 내보내기", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(
                        onClick = { icsOpenLauncher.launch(arrayOf("text/calendar", "*/*")) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        Text("📥 ICS 가져오기", fontSize = 12.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(72.dp))
    }
}
