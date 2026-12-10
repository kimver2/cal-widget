package com.calwidget.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import com.calwidget.data.remote.PendingInvitationRemote
import com.calwidget.data.remote.SupabaseSyncRepository
import com.calwidget.sync.SyncWorker
import com.calwidget.widget.CalGlanceWidget
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

private val CalLightColors = lightColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
)

private val CalDarkColors = darkColorScheme(
    primary = Color(0xFF60A5FA),
    onPrimary = Color(0xFF0B1120),
    background = Color(0xFF0F141D),
    surface = Color(0xFF151B26),
)

class MainActivity : ComponentActivity() {
    private lateinit var repo: SupabaseSyncRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        SyncWorker.schedulePeriodic(applicationContext)

        val db = CalDatabase.getInstance(applicationContext)
        repo = SupabaseSyncRepository(applicationContext)
        repo.handleDeeplinks(intent)

        setContent {
            CalWidgetApp(db = db, repo = repo) {
                CalGlanceWidget().updateAll(applicationContext)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::repo.isInitialized) {
            repo.handleDeeplinks(intent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalWidgetApp(
    db: CalDatabase,
    repo: SupabaseSyncRepository,
    onWidgetRefresh: suspend () -> Unit,
) {
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences("calwidget_ui_prefs", Context.MODE_PRIVATE) }

    var themeMode by remember { mutableStateOf(uiPrefs.getString("theme_mode", "system") ?: "system") }
    var firstDayOfWeek by remember { mutableIntStateOf(uiPrefs.getInt("first_day_of_week", 0)) }
    var showHolidays by remember { mutableStateOf(uiPrefs.getBoolean("show_holidays", true)) }
    var showLunar by remember { mutableStateOf(uiPrefs.getBoolean("show_lunar", false)) }

    val useDark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }

    MaterialTheme(colorScheme = if (useDark) CalDarkColors else CalLightColors) {
        CalCompanionScreen(
            db = db,
            repo = repo,
            themeMode = themeMode,
            firstDayOfWeek = firstDayOfWeek,
            showHolidays = showHolidays,
            showLunar = showLunar,
            onChangeThemeMode = {
                themeMode = it
                uiPrefs.edit().putString("theme_mode", it).apply()
            },
            onChangeFirstDayOfWeek = {
                firstDayOfWeek = it
                uiPrefs.edit().putInt("first_day_of_week", it).apply()
            },
            onChangeShowHolidays = {
                showHolidays = it
                uiPrefs.edit().putBoolean("show_holidays", it).apply()
            },
            onChangeShowLunar = {
                showLunar = it
                uiPrefs.edit().putBoolean("show_lunar", it).apply()
            },
            onWidgetRefresh = onWidgetRefresh,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalCompanionScreen(
    db: CalDatabase,
    repo: SupabaseSyncRepository,
    themeMode: String,
    firstDayOfWeek: Int,
    showHolidays: Boolean,
    showLunar: Boolean,
    onChangeThemeMode: (String) -> Unit,
    onChangeFirstDayOfWeek: (Int) -> Unit,
    onChangeShowHolidays: (Boolean) -> Unit,
    onChangeShowLunar: (Boolean) -> Unit,
    onWidgetRefresh: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val calendars by db.calendarDao().observeActiveCalendars().collectAsState(initial = emptyList())
    val events by db.eventDao().observeActiveEvents().collectAsState(initial = emptyList())
    val highlights by db.dayHighlightDao().observeActiveHighlights().collectAsState(initial = emptyList())

    val sessionStatusFlow = repo.sessionStatus
    val sessionStatus by (sessionStatusFlow?.collectAsState() ?: remember { mutableStateOf<SessionStatus?>(null) })

    var activeTab by remember { mutableIntStateOf(0) } // 0=캘린더, 1=일정, 2=설정
    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }

    var editingEvent by remember { mutableStateOf<EventEntity?>(null) }
    var createForDate by remember { mutableStateOf<LocalDate?>(null) }
    var sharingCalendar by remember { mutableStateOf<CalendarEntity?>(null) }
    var pendingInvitations by remember { mutableStateOf<List<PendingInvitationRemote>>(emptyList()) }
    var isAuthBusy by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        repo.ensureDefaultLocalCalendar()
    }

    LaunchedEffect(sessionStatus) {
        if (sessionStatus is SessionStatus.Authenticated) {
            authErrorMessage = null
            runCatching {
                repo.registerCurrentFcmToken()
                repo.syncDelta()
                pendingInvitations = repo.listMyPendingInvitations()
                onWidgetRefresh()
            }.onFailure {
                authErrorMessage = SupabaseSyncRepository.formatAuthError(it)
            }
        } else {
            pendingInvitations = emptyList()
        }
    }

    val defaultCalendarId = calendars.firstOrNull()?.id ?: repo.getOrCreateLocalCalendarId()

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (activeTab) {
                            0 -> "CalWidget"
                            1 -> "전체 일정"
                            else -> "설정 및 동기화"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (sessionStatus is SessionStatus.Authenticated) {
                        TextButton(onClick = {
                            scope.launch {
                                isAuthBusy = true
                                runCatching {
                                    repo.syncDelta()
                                    onWidgetRefresh()
                                    snackbarHostState.showSnackbar("동기화를 완료했습니다.")
                                }.onFailure {
                                    snackbarHostState.showSnackbar(it.message ?: "동기화 실패")
                                }
                                isAuthBusy = false
                            }
                        }) {
                            Text("동기화")
                        }
                    } else {
                        TextButton(onClick = { activeTab = 2 }) {
                            Text("로그인")
                        }
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Text("📅", fontSize = 18.sp) },
                    label = { Text("캘린더") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Text("📝", fontSize = 18.sp) },
                    label = { Text("일정") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Text("⚙", fontSize = 18.sp) },
                    label = { Text("설정") }
                )
            }
        },
        floatingActionButton = {
            if (activeTab != 2) {
                FloatingActionButton(
                    onClick = {
                        editingEvent = null
                        createForDate = selectedDate
                    }
                ) {
                    Text("+", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            when (activeTab) {
                0 -> MonthCalendarTab(
                    currentMonth = currentMonth,
                    selectedDate = selectedDate,
                    firstDayOfWeek = firstDayOfWeek,
                    showHolidays = showHolidays,
                    showLunar = showLunar,
                    calendars = calendars,
                    events = events,
                    highlights = highlights,
                    onChangeMonth = { currentMonth = it },
                    onSelectDate = { date ->
                        selectedDate = date
                        if (date.year != currentMonth.year || date.monthValue != currentMonth.monthValue) {
                            currentMonth = YearMonth.from(date)
                        }
                    },
                    onToggleCalendarVisibility = { cal ->
                        scope.launch {
                            repo.toggleCalendarVisibility(cal)
                            onWidgetRefresh()
                        }
                    },
                    onCreateCalendar = { name, color, kind ->
                        scope.launch {
                            repo.createCalendar(name, color, kind)
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar("'$name' 캘린더를 만들었습니다.")
                        }
                    },
                    onOpenShareCalendar = { cal ->
                        sharingCalendar = cal
                    },
                    onToggleEventComplete = { ev, checked ->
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
                    },
                    onOpenCreateEvent = { date ->
                        editingEvent = null
                        createForDate = date
                    },
                    onOpenEditEvent = { ev ->
                        createForDate = null
                        editingEvent = ev
                    },
                    onSelectDayHighlight = { dateKey, bgColor ->
                        scope.launch {
                            repo.upsertDayHighlight(defaultCalendarId, dateKey, bgColor)
                        }
                    },
                    onClearDayHighlight = { hl ->
                        scope.launch {
                            repo.clearDayHighlight(hl)
                        }
                    }
                )

                1 -> AgendaTab(
                    calendars = calendars,
                    events = events,
                    onToggleComplete = { ev, checked ->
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
                    },
                    onOpenEditEvent = { ev ->
                        createForDate = null
                        editingEvent = ev
                    }
                )

                else -> SettingsAccountTab(
                    sessionStatus = sessionStatus,
                    userEmail = repo.currentUserEmail(),
                    isAuthBusy = isAuthBusy,
                    authErrorMessage = authErrorMessage,
                    calendars = calendars,
                    pendingInvitations = pendingInvitations,
                    themeMode = themeMode,
                    firstDayOfWeek = firstDayOfWeek,
                    showHolidays = showHolidays,
                    showLunar = showLunar,
                    onSignInEmail = { mail, pw ->
                        scope.launch {
                            isAuthBusy = true
                            authErrorMessage = null
                            repo.signInWithEmail(mail, pw).onFailure {
                                authErrorMessage = SupabaseSyncRepository.formatAuthError(it)
                            }
                            isAuthBusy = false
                        }
                    },
                    onSignUpEmail = { mail, pw ->
                        scope.launch {
                            isAuthBusy = true
                            authErrorMessage = null
                            repo.signUpWithEmail(mail, pw).onSuccess {
                                snackbarHostState.showSnackbar("회원가입 요청이 완료되었습니다. 메일함을 확인해 주세요.")
                            }.onFailure {
                                authErrorMessage = SupabaseSyncRepository.formatAuthError(it)
                            }
                            isAuthBusy = false
                        }
                    },
                    onSignInGoogle = {
                        scope.launch {
                            isAuthBusy = true
                            authErrorMessage = null
                            repo.signInWithGoogle().onFailure {
                                authErrorMessage = SupabaseSyncRepository.formatAuthError(it)
                            }
                            isAuthBusy = false
                        }
                    },
                    onSyncNow = {
                        scope.launch {
                            isAuthBusy = true
                            runCatching {
                                repo.registerCurrentFcmToken()
                                repo.syncDelta()
                                onWidgetRefresh()
                                snackbarHostState.showSnackbar("동기화를 완료했습니다.")
                            }.onFailure {
                                authErrorMessage = SupabaseSyncRepository.formatAuthError(it)
                            }
                            isAuthBusy = false
                        }
                    },
                    onSignOut = {
                        scope.launch {
                            isAuthBusy = true
                            repo.signOut()
                            repo.ensureDefaultLocalCalendar()
                            onWidgetRefresh()
                            isAuthBusy = false
                            snackbarHostState.showSnackbar("로그아웃되었습니다.")
                        }
                    },
                    onAcceptInvitation = { token ->
                        scope.launch {
                            repo.acceptCalendarInvitation(token).onSuccess {
                                pendingInvitations = repo.listMyPendingInvitations()
                                onWidgetRefresh()
                                snackbarHostState.showSnackbar("공유 캘린더에 참여했습니다.")
                            }.onFailure {
                                snackbarHostState.showSnackbar(it.message ?: "초대 수락에 실패했습니다.")
                            }
                        }
                    },
                    onOpenShareCalendar = { cal ->
                        sharingCalendar = cal
                    },
                    onToggleCalendarVisibility = { cal ->
                        scope.launch {
                            repo.toggleCalendarVisibility(cal)
                            onWidgetRefresh()
                        }
                    },
                    onChangeThemeMode = onChangeThemeMode,
                    onChangeFirstDayOfWeek = onChangeFirstDayOfWeek,
                    onChangeShowHolidays = onChangeShowHolidays,
                    onChangeShowLunar = onChangeShowLunar,
                )
            }
        }
    }

    if (createForDate != null || editingEvent != null) {
        EventEditorDialog(
            initialEvent = editingEvent,
            initialDate = createForDate ?: selectedDate,
            calendars = calendars,
            defaultCalendarId = defaultCalendarId,
            userId = repo.currentUserId(),
            onSave = { saved ->
                createForDate = null
                editingEvent = null
                scope.launch {
                    repo.upsertLocalAndPush(saved)
                    onWidgetRefresh()
                }
            },
            onDelete = { target ->
                createForDate = null
                editingEvent = null
                scope.launch {
                    repo.softDeleteEvent(target)
                    onWidgetRefresh()
                }
            },
            onDismiss = {
                createForDate = null
                editingEvent = null
            }
        )
    }

    val targetShareCal = sharingCalendar
    if (targetShareCal != null) {
        ShareCalendarDialog(
            calendar = targetShareCal,
            repo = repo,
            onOpenLoginTab = { activeTab = 2 },
            onDismiss = { sharingCalendar = null }
        )
    }
}
