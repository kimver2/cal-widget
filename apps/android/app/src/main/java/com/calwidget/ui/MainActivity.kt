package com.calwidget.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.updateAll
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import com.calwidget.data.remote.SupabaseSyncRepository
import com.calwidget.sync.SyncWorker
import com.calwidget.widget.CalGlanceWidget
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SyncWorker.schedulePeriodic(applicationContext)

        val db = CalDatabase.getInstance(applicationContext)
        val repo = SupabaseSyncRepository(applicationContext)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CalCompanionScreen(db = db, repo = repo) {
                        CalGlanceWidget().updateAll(applicationContext)
                    }
                }
            }
        }
    }
}

@Composable
private fun CalCompanionScreen(
    db: CalDatabase,
    repo: SupabaseSyncRepository,
    onWidgetRefresh: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val events by db.eventDao().observeActiveEvents().collectAsState(initial = emptyList())
    var memoInput by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showAuth by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CalWidget", style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { showAuth = !showAuth }) {
                    Text(if (repo.currentUserId() != null) "동기화됨" else "로그인")
                }
                OutlinedButton(onClick = {
                    scope.launch {
                        repo.syncDelta()
                        onWidgetRefresh()
                    }
                }) {
                    Text("새로고침")
                }
            }
        }

        if (showAuth) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("이메일") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("비밀번호") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        scope.launch {
                            repo.signInWithEmail(email, password)
                            repo.syncDelta()
                            onWidgetRefresh()
                            showAuth = false
                        }
                    }) {
                        Text("이메일 로그인")
                    }
                    OutlinedButton(onClick = {
                        scope.launch { repo.signInWithGoogle() }
                    }) {
                        Text("Google 로그인")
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
                value = memoInput,
                onValueChange = { memoInput = it },
                label = { Text("오늘 빠른 메모 추가") },
                modifier = Modifier.weight(1f)
            )
            Button(onClick = {
                val title = memoInput.trim()
                if (title.isEmpty()) return@Button
                memoInput = ""
                scope.launch {
                    val today = LocalDate.now().toString()
                    val nowIso = Instant.now().toString()
                    val entity = EventEntity(
                        id = UUID.randomUUID().toString(),
                        calendarId = "00000000-0000-0000-0000-000000000001",
                        userId = repo.currentUserId() ?: "local",
                        title = title,
                        startAt = "${today}T00:00:00.000Z",
                        endAt = "${today}T23:59:59.999Z",
                        isAllDay = true,
                        createdAt = nowIso,
                        updatedAt = nowIso,
                    )
                    repo.upsertLocalAndPush(entity)
                    onWidgetRefresh()
                }
            }) {
                Text("추가")
            }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(events, key = { it.id }) { ev ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = ev.isCompleted,
                        onCheckedChange = { checked ->
                            scope.launch {
                                val updated = ev.copy(
                                    isCompleted = checked,
                                    version = ev.version + 1,
                                    updatedAt = Instant.now().toString()
                                )
                                repo.upsertLocalAndPush(updated)
                                onWidgetRefresh()
                            }
                        }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(ev.title, style = MaterialTheme.typography.bodyLarge)
                        Text(ev.startAt.take(10), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
