package com.calwidget.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.remote.PendingInvitationRemote
import io.github.jan.supabase.auth.status.SessionStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAccountTab(
    sessionStatus: SessionStatus?,
    userEmail: String?,
    isAuthBusy: Boolean,
    authErrorMessage: String?,
    calendars: List<CalendarEntity>,
    pendingInvitations: List<PendingInvitationRemote>,
    themeMode: String,
    firstDayOfWeek: Int,
    showHolidays: Boolean,
    showLunar: Boolean,
    onSignInEmail: (String, String) -> Unit,
    onSignUpEmail: (String, String) -> Unit,
    onSignInGoogle: () -> Unit,
    onSyncNow: () -> Unit,
    onSignOut: () -> Unit,
    onAcceptInvitation: (String) -> Unit,
    onOpenShareCalendar: (CalendarEntity) -> Unit,
    onToggleCalendarVisibility: (CalendarEntity) -> Unit,
    onChangeThemeMode: (String) -> Unit,
    onChangeFirstDayOfWeek: (Int) -> Unit,
    onChangeShowHolidays: (Boolean) -> Unit,
    onChangeShowLunar: (Boolean) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var inviteInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 계정 및 실시간 동기화 카드
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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

        // 2. 공유 캘린더 초대 수락
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("공유 캘린더 초대 수락", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                if (pendingInvitations.isNotEmpty()) {
                    pendingInvitations.forEach { inv ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(inv.calendarName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = "${inv.inviterName} 초대 · ${if (inv.role == "editor") "편집자" else "뷰어"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = { onAcceptInvitation(inv.inviteToken) }) {
                                Text("수락", fontSize = 12.sp)
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = inviteInput,
                        onValueChange = { inviteInput = it },
                        label = { Text("초대 링크 또는 토큰") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (inviteInput.isNotBlank()) {
                                onAcceptInvitation(inviteInput)
                                inviteInput = ""
                            }
                        },
                        enabled = sessionStatus is SessionStatus.Authenticated && inviteInput.isNotBlank()
                    ) {
                        Text("참여")
                    }
                }
            }
        }

        // 3. 캘린더 표시 관리
        if (calendars.isNotEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("내 캘린더 표시 및 공유", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    calendars.forEach { cal ->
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
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = { onOpenShareCalendar(cal) }) {
                                    Text("공유", fontSize = 12.sp)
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

        // 4. 표시 설정
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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

        Spacer(modifier = Modifier.height(72.dp))
    }
}
