package com.calwidget.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        SyncWorker.schedulePeriodic(applicationContext)

        val db = CalDatabase.getInstance(applicationContext)
        val repo = SupabaseSyncRepository(applicationContext)

        setContent {
            MaterialTheme {
                CalCompanionScreen(db = db, repo = repo) {
                    CalGlanceWidget().updateAll(applicationContext)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalCompanionScreen(
    db: CalDatabase,
    repo: SupabaseSyncRepository,
    onWidgetRefresh: suspend () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val calendars by db.calendarDao().observeActiveCalendars().collectAsState(initial = emptyList())
    val events by db.eventDao().observeActiveEvents().collectAsState(initial = emptyList())

    var memoInput by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showAuth by remember { mutableStateOf(false) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var inviteTokenInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var editingEvent by remember { mutableStateOf<EventEntity?>(null) }
    var isCreatingEvent by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        repo.ensureDefaultLocalCalendar()
    }

    val visibleCalendarIds = remember(calendars) {
        calendars.filter { it.isVisible }.map { it.id }.toSet()
    }
    val filteredEvents = remember(events, visibleCalendarIds, calendars) {
        if (calendars.isEmpty()) events
        else events.filter { it.calendarId in visibleCalendarIds }
    }
    val defaultCalendarId = calendars.firstOrNull()?.id ?: repo.getOrCreateLocalCalendarId()

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("CalWidget") },
                actions = {
                    TextButton(onClick = { showInviteDialog = true }) {
                        Text("초대")
                    }
                    TextButton(onClick = { showAuth = !showAuth }) {
                        Text(if (repo.currentUserId() != null) "계정" else "로그인")
                    }
                    TextButton(onClick = {
                        scope.launch {
                            repo.syncDelta()
                            onWidgetRefresh()
                        }
                    }) {
                        Text("동기화")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingEvent = null
                    isCreatingEvent = true
                }
            ) {
                Text("+")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (calendars.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    calendars.forEach { cal ->
                        FilterChip(
                            selected = cal.isVisible,
                            onClick = {
                                scope.launch {
                                    repo.toggleCalendarVisibility(cal)
                                    onWidgetRefresh()
                                }
                            },
                            label = { Text(cal.name) }
                        )
                    }
                }
            }

            statusMessage?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            if (showAuth) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (repo.currentUserId() != null) {
                            Text("Supabase 동기화 연결됨", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        repo.signOut()
                                        repo.ensureDefaultLocalCalendar()
                                        onWidgetRefresh()
                                        showAuth = false
                                    }
                                }) {
                                    Text("로그아웃")
                                }
                                TextButton(onClick = { showAuth = false }) {
                                    Text("닫기")
                                }
                            }
                        } else {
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
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    scope.launch {
                                        runCatching {
                                            repo.signInWithEmail(email.trim(), password)
                                            repo.registerCurrentFcmToken()
                                            repo.syncDelta()
                                            onWidgetRefresh()
                                            showAuth = false
                                        }.onFailure {
                                            statusMessage = it.message ?: "로그인에 실패했습니다."
                                        }
                                    }
                                }) {
                                    Text("이메일 로그인")
                                }
                                OutlinedButton(onClick = {
                                    scope.launch {
                                        runCatching { repo.signInWithGoogle() }
                                            .onFailure { statusMessage = it.message }
                                    }
                                }) {
                                    Text("Google")
                                }
                            }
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
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    val title = memoInput.trim()
                    if (title.isEmpty()) return@Button
                    memoInput = ""
                    scope.launch {
                        val cal = repo.ensureDefaultLocalCalendar()
                        val today = LocalDate.now().toString()
                        val nowIso = Instant.now().toString()
                        val uid = repo.currentUserId() ?: "local"
                        val entity = EventEntity(
                            id = UUID.randomUUID().toString(),
                            calendarId = cal.id,
                            userId = uid,
                            title = title,
                            startAt = "${today}T00:00:00.000Z",
                            endAt = "${today}T23:59:59.999Z",
                            isAllDay = true,
                            createdBy = uid,
                            updatedBy = uid,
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

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredEvents, key = { it.id }) { ev ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                editingEvent = ev
                                isCreatingEvent = false
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = ev.isCompleted,
                                onCheckedChange = { checked ->
                                    scope.launch {
                                        val updated = ev.copy(
                                            isCompleted = checked,
                                            updatedBy = repo.currentUserId() ?: ev.updatedBy,
                                            version = ev.version + 1,
                                            updatedAt = Instant.now().toString()
                                        )
                                        repo.upsertLocalAndPush(updated)
                                        onWidgetRefresh()
                                    }
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ev.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    textDecoration = if (ev.isCompleted) TextDecoration.LineThrough else null
                                )
                                Text(
                                    text = formatEventSubtitle(ev),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (!ev.location.isNullOrBlank()) {
                                    Text(
                                        text = "📍 ${ev.location} (지도 열기)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.clickable {
                                            openGoogleMaps(context, ev.location)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (isCreatingEvent || editingEvent != null) {
        EventEditorDialog(
            initialEvent = editingEvent,
            calendars = calendars,
            defaultCalendarId = defaultCalendarId,
            userId = repo.currentUserId(),
            onSave = { saved ->
                isCreatingEvent = false
                editingEvent = null
                scope.launch {
                    repo.upsertLocalAndPush(saved)
                    onWidgetRefresh()
                }
            },
            onDelete = { target ->
                isCreatingEvent = false
                editingEvent = null
                scope.launch {
                    repo.softDeleteEvent(target)
                    onWidgetRefresh()
                }
            },
            onDismiss = {
                isCreatingEvent = false
                editingEvent = null
            }
        )
    }

    if (showInviteDialog) {
        AlertDialog(
            onDismissRequest = { showInviteDialog = false },
            title = { Text("공유 캘린더 초대 수락") },
            text = {
                OutlinedTextField(
                    value = inviteTokenInput,
                    onValueChange = { inviteTokenInput = it },
                    label = { Text("초대 토큰 입력") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val token = inviteTokenInput.trim()
                    if (token.isEmpty()) return@TextButton
                    scope.launch {
                        val res = repo.acceptCalendarInvitation(token)
                        res.onSuccess {
                            statusMessage = "공유 캘린더에 참여했습니다."
                            inviteTokenInput = ""
                            showInviteDialog = false
                            onWidgetRefresh()
                        }.onFailure {
                            statusMessage = it.message ?: "초대 수락에 실패했습니다."
                        }
                    }
                }) {
                    Text("참여")
                }
            },
            dismissButton = {
                TextButton(onClick = { showInviteDialog = false }) {
                    Text("닫기")
                }
            }
        )
    }
}

private fun formatEventSubtitle(ev: EventEntity): String {
    val datePart = if (ev.isAllDay) {
        "${ev.startAt.take(10)} · 종일"
    } else {
        runCatching {
            val local = Instant.parse(ev.startAt).atZone(ZoneId.systemDefault())
            local.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        }.getOrDefault(ev.startAt.take(10))
    }
    val reminderPart = if (ev.reminderMinutes.isNotEmpty()) " · 🔔" else ""
    val rrulePart = if (!ev.rrule.isNullOrBlank()) " · ↻" else ""
    return "$datePart$reminderPart$rrulePart"
}
