package com.calwidget.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.remote.CalendarInvitationRemote
import com.calwidget.data.remote.CalendarMemberRemote
import com.calwidget.data.remote.ProfileRemote
import com.calwidget.data.remote.SupabaseSyncRepository
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareCalendarDialog(
    calendar: CalendarEntity,
    repo: SupabaseSyncRepository,
    onOpenLoginTab: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentUid = repo.currentUserId()

    var isLoading by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var members by remember { mutableStateOf<List<CalendarMemberRemote>>(emptyList()) }
    var profiles by remember { mutableStateOf<Map<String, ProfileRemote>>(emptyMap()) }
    var registeredUsers by remember { mutableStateOf<List<ProfileRemote>>(emptyList()) }
    var invitations by remember { mutableStateOf<List<CalendarInvitationRemote>>(emptyList()) }

    var directRole by remember { mutableStateOf("editor") }
    var inviteEmail by remember { mutableStateOf("") }
    var inviteRole by remember { mutableStateOf("editor") }
    var maxUses by remember { mutableIntStateOf(5) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val myMember = remember(members, currentUid) {
        currentUid?.let { uid -> members.find { it.userId == uid } }
    }
    val isOwner = currentUid != null && (myMember?.role == "owner" || calendar.userId == currentUid)
    val ownerCount = remember(members) { members.count { it.role == "owner" } }

    suspend fun reloadData() {
        if (currentUid == null) return
        isLoading = true
        errorMessage = null
        runCatching {
            val mList = repo.fetchCalendarMembers(calendar.id)
            val pList = repo.fetchProfilesByIds(mList.map { it.userId })
            val ownerFlag = mList.any { it.userId == currentUid && it.role == "owner" } || calendar.userId == currentUid
            val invList = if (ownerFlag) {
                repo.fetchCalendarInvitations(calendar.id)
            } else {
                emptyList()
            }
            val dirList = if (ownerFlag) {
                repo.listRegisteredUsers()
            } else {
                emptyList()
            }
            members = mList
            profiles = pList.associateBy { it.id }
            invitations = invList
            registeredUsers = dirList
        }.onFailure {
            errorMessage = SupabaseSyncRepository.formatAuthError(it)
        }
        isLoading = false
    }

    LaunchedEffect(calendar.id, currentUid) {
        if (currentUid != null) {
            reloadData()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "👥 캘린더 공유 · ${calendar.name}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (currentUid == null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "가족·공유 캘린더 초대 및 멤버 관리는 Supabase 계정 로그인 후 사용할 수 있습니다.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenLoginTab()
                        }
                    ) {
                        Text("로그인하러 가기")
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                            Text("공유 정보를 불러오는 중...", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    // 1. 참여 멤버 목록
                    Text(
                        text = "참여 멤버 (${members.size}명)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    members.forEach { member ->
                        val profile = profiles[member.userId]
                        val displayName = profile?.displayName?.ifBlank { null }
                            ?: profile?.email
                            ?: member.userId.take(8)
                        val isMe = member.userId == currentUid
                        val roleLabel = when (member.role) {
                            "owner" -> "소유자"
                            "editor" -> "편집자"
                            else -> "뷰어"
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "$displayName ${if (isMe) "(나)" else ""}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = buildString {
                                            append(roleLabel)
                                            if (!profile?.email.isNullOrBlank()) {
                                                append(" · ${profile?.email}")
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isOwner && !isMe) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        val nextRole = if (member.role == "editor") "viewer" else "editor"
                                        val toggleLabel = if (member.role == "editor") "뷰어로" else "편집자로"
                                        if (!(member.role == "owner" && ownerCount <= 1)) {
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        isBusy = true
                                                        repo.updateCalendarMemberRole(member.id, nextRole)
                                                            .onSuccess { reloadData() }
                                                            .onFailure { errorMessage = it.message }
                                                        isBusy = false
                                                    }
                                                },
                                                enabled = !isBusy
                                            ) {
                                                Text(toggleLabel, fontSize = 11.sp)
                                            }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        isBusy = true
                                                        repo.removeCalendarMember(member.id)
                                                            .onSuccess { reloadData() }
                                                            .onFailure { errorMessage = it.message }
                                                        isBusy = false
                                                    }
                                                },
                                                enabled = !isBusy
                                            ) {
                                                Text("내보내기", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. 가입된 사용자에서 바로 추가 (소유자 전용)
                    if (isOwner) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                        Text(
                            text = "가입된 사용자에서 바로 추가",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = directRole == "editor",
                                onClick = { directRole = "editor" },
                                label = { Text("편집자 (추가·수정)") }
                            )
                            FilterChip(
                                selected = directRole == "viewer",
                                onClick = { directRole = "viewer" },
                                label = { Text("뷰어 (읽기 전용)") }
                            )
                        }
                        val memberUserIds = members.map { it.userId }.toSet()
                        val availableUsers = registeredUsers.filter { it.id !in memberUserIds && it.id != currentUid }
                        if (availableUsers.isEmpty()) {
                            Text(
                                text = "아직 추가할 다른 가입자가 없습니다. 가족/지인이 CalWidget에 Google 로그인하면 여기에 자동으로 표시됩니다.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            availableUsers.forEach { user ->
                                val name = user.displayName.ifBlank { user.email ?: user.id.take(8) }
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            if (!user.email.isNullOrBlank()) {
                                                Text(
                                                    text = user.email,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    isBusy = true
                                                    errorMessage = null
                                                    statusMessage = null
                                                    repo.addCalendarMemberDirect(calendar.id, user.id, directRole)
                                                        .onSuccess {
                                                            reloadData()
                                                            statusMessage = "${name}님을 공유 멤버로 추가했습니다."
                                                        }
                                                        .onFailure {
                                                            errorMessage = SupabaseSyncRepository.formatAuthError(it)
                                                        }
                                                    isBusy = false
                                                }
                                            },
                                            enabled = !isBusy
                                        ) {
                                            Text("바로 추가", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }

                        // 3. 새 초대 만들기 (보조 수단: 링크/토큰)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                        Text(
                            text = "초대 링크/토큰으로 추가",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedTextField(
                            value = inviteEmail,
                            onValueChange = { inviteEmail = it },
                            label = { Text("특정 이메일만 허용 (비우면 누구나 참여)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = inviteRole == "editor",
                                onClick = { inviteRole = "editor" },
                                label = { Text("편집자 (추가·수정)") }
                            )
                            FilterChip(
                                selected = inviteRole == "viewer",
                                onClick = { inviteRole = "viewer" },
                                label = { Text("뷰어 (읽기 전용)") }
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to "1명", 5 to "5명", 10 to "10명").forEach { (count, label) ->
                                FilterChip(
                                    selected = maxUses == count,
                                    onClick = { maxUses = count },
                                    label = { Text(label) }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    isBusy = true
                                    errorMessage = null
                                    statusMessage = null
                                    repo.createCalendarInvitation(
                                        calendarId = calendar.id,
                                        role = inviteRole,
                                        invitedEmail = inviteEmail,
                                        maxUses = maxUses,
                                    ).onSuccess { created ->
                                        invitations = listOf(created) + invitations
                                        inviteEmail = ""
                                        statusMessage = "초대 토큰을 만들었습니다. 아래 '공유하기' 또는 '복사'를 눌러 전달하세요."
                                    }.onFailure {
                                        errorMessage = SupabaseSyncRepository.formatAuthError(it)
                                    }
                                    isBusy = false
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (isBusy) "생성 중..." else "초대 토큰 만들기")
                        }

                        // 3. 활성 초대 목록
                        if (invitations.isNotEmpty()) {
                            Text(
                                text = "활성 초대 (${invitations.size}건)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            invitations.forEach { inv ->
                                val roleText = if (inv.role == "editor") "편집자" else "뷰어"
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                    )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "${inv.invitedEmail ?: "링크/토큰 초대"} · $roleText (${inv.useCount}/${inv.maxUses})",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "만료: ${inv.expiresAt.take(10)} · 토큰: ${inv.inviteToken.take(12)}...",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Button(
                                                onClick = {
                                                    shareInviteToken(context, calendar.name, inv.inviteToken)
                                                }
                                            ) {
                                                Text("공유하기", fontSize = 12.sp)
                                            }
                                            OutlinedButton(
                                                onClick = {
                                                    copyToClipboard(context, inv.inviteToken)
                                                    statusMessage = "초대 토큰을 클립보드에 복사했습니다."
                                                }
                                            ) {
                                                Text("복사", fontSize = 12.sp)
                                            }
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        isBusy = true
                                                        repo.revokeCalendarInvitation(inv.id)
                                                            .onSuccess {
                                                                invitations = invitations.filterNot { it.id == inv.id }
                                                            }
                                                            .onFailure { errorMessage = it.message }
                                                        isBusy = false
                                                    }
                                                },
                                                enabled = !isBusy
                                            ) {
                                                Text("취소", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (!statusMessage.isNullOrBlank()) {
                        Text(
                            text = statusMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (!errorMessage.isNullOrBlank()) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("CalWidget Invite Token", text))
}

private fun shareInviteToken(context: Context, calendarName: String, token: String) {
    val body = "[CalWidget] '$calendarName' 캘린더에 초대합니다.\n" +
        "CalWidget 앱 또는 PC 프로그램의 '설정 → 공유 캘린더 초대 수락'에 아래 초대 토큰을 붙여넣어 참여하세요:\n\n$token"
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "[CalWidget] $calendarName 캘린더 초대")
        putExtra(Intent.EXTRA_TEXT, body)
    }
    context.startActivity(Intent.createChooser(intent, "캘린더 초대 공유"))
}
