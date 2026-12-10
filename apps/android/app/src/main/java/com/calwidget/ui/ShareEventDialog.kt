package com.calwidget.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.calwidget.data.local.EventEntity
import com.calwidget.data.remote.ProfileRemote
import com.calwidget.data.remote.SupabaseSyncRepository
import kotlinx.coroutines.launch

@Composable
fun ShareEventDialog(
    event: EventEntity,
    repo: SupabaseSyncRepository,
    onOpenLoginTab: () -> Unit,
    onShared: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val currentUid = repo.currentUserId()

    var isLoading by remember { mutableStateOf(false) }
    var isSharing by remember { mutableStateOf(false) }
    var users by remember { mutableStateOf<List<ProfileRemote>>(emptyList()) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(event.id, currentUid) {
        if (currentUid != null) {
            isLoading = true
            errorMessage = null
            runCatching {
                repo.listRegisteredUsers().filter { it.id != currentUid }
            }.onSuccess {
                users = it
            }.onFailure {
                errorMessage = SupabaseSyncRepository.formatAuthError(it)
            }
            isLoading = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "👥 일정 공유",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (currentUid == null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Google(또는 이메일) 로그인 후 일정을 다른 사용자의 공유 캘린더로 바로 보낼 수 있습니다.",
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
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "'${event.title}' (${event.startAt.take(10)})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "공유할 사람을 선택하면 상대방의 '공유 캘린더'에 자동으로 추가됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (isLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.padding(4.dp))
                            Text("가입된 사용자 목록 불러오는 중...", style = MaterialTheme.typography.bodySmall)
                        }
                    } else if (users.isEmpty()) {
                        Text(
                            text = "아직 다른 가입자가 없습니다. 가족/지인이 CalWidget에 Google 로그인하면 여기에 자동으로 표시됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        users.forEach { user ->
                            val checked = user.id in selectedIds
                            val displayName = user.displayName.ifBlank { user.email ?: user.id.take(8) }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedIds = if (checked) selectedIds - user.id else selectedIds + user.id
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (checked) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { next ->
                                            selectedIds = if (next) selectedIds + user.id else selectedIds - user.id
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = displayName,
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
                                }
                            }
                        }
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
            if (currentUid != null && users.isNotEmpty()) {
                Button(
                    onClick = {
                        scope.launch {
                            isSharing = true
                            errorMessage = null
                            repo.shareEventToUsers(event.id, selectedIds.toList())
                                .onSuccess { count ->
                                    onShared(count)
                                }
                                .onFailure {
                                    errorMessage = SupabaseSyncRepository.formatAuthError(it)
                                }
                            isSharing = false
                        }
                    },
                    enabled = !isSharing && selectedIds.isNotEmpty()
                ) {
                    Text(if (isSharing) "공유 중..." else "공유하기 (${selectedIds.size}명)")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("닫기") }
        }
    )
}
