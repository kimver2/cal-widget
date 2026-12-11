package com.calwidget.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.updateAll
import com.calwidget.BuildConfig
import com.calwidget.R
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import com.calwidget.data.remote.SupabaseSyncRepository
import com.calwidget.reminder.BabyReminderScheduler
import com.calwidget.reminder.EventReminderScheduler
import com.calwidget.sync.SyncWorker
import com.calwidget.update.AppUpdater
import com.calwidget.update.UpdateInfo
import com.calwidget.widget.BabyCareGlanceWidget
import com.calwidget.widget.CalGlanceWidget
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

private val CalLightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDBEAFE),
    onPrimaryContainer = Color(0xFF1D4ED8),
    secondary = Color(0xFF334155),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF2563EB),
    onSecondaryContainer = Color.White,
    background = Color(0xFFF3F6FB),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFF3F6FB),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    outline = Color(0xFF94A3B8),
    outlineVariant = Color(0xFFCBD5E1),
)

private val CalDarkColors = darkColorScheme(
    primary = Color(0xFF3B82F6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1E3A8A),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFF94A3B8),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF2563EB),
    onSecondaryContainer = Color.White,
    background = Color(0xFF0F172A),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF0F172A),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF1E293B),
    onSurfaceVariant = Color(0xFF94A3B8),
    surfaceContainerLowest = Color(0xFF1E293B),
    surfaceContainerLow = Color(0xFF1E293B),
    surfaceContainer = Color(0xFF1E293B),
    surfaceContainerHigh = Color(0xFF1E293B),
    outline = Color(0xFF64748B),
    outlineVariant = Color(0xFF334155),
)

class MainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SELECTED_DATE = "selected_date"
        const val EXTRA_OPEN_CREATE = "open_create_event"
        const val EXTRA_OPEN_TAB = "open_tab"
    }

    private lateinit var repo: SupabaseSyncRepository
    private val requestedDateState = mutableStateOf<String?>(null)
    private val requestedOpenCreateState = mutableStateOf(false)
    private val requestedTabState = mutableStateOf<Int?>(null)
    private val permissionVersionState = mutableIntStateOf(0)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        permissionVersionState.intValue += 1
    }

    fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !EventReminderScheduler.hasNotificationPermission(this)
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun handleWidgetLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val dataUri = intent.data
        val dateFromExtra = intent.getStringExtra(EXTRA_SELECTED_DATE)
        val dateFromUri = if (dataUri?.scheme == "calwidget" && (dataUri.host == "date" || dataUri.host == "create")) {
            dataUri.lastPathSegment
        } else {
            null
        }
        val resolvedDate = dateFromExtra ?: dateFromUri
        if (!resolvedDate.isNullOrBlank()) {
            requestedDateState.value = resolvedDate
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_CREATE, false) || dataUri?.host == "create") {
            requestedOpenCreateState.value = true
        }
        val tabExtra = intent.getIntExtra(EXTRA_OPEN_TAB, -1)
        if (tabExtra in 0..3) {
            requestedTabState.value = tabExtra
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        EventReminderScheduler.ensureChannel(applicationContext)
        requestNotificationPermissionIfNeeded()
        SyncWorker.schedulePeriodic(applicationContext)

        val db = CalDatabase.getInstance(applicationContext)
        repo = SupabaseSyncRepository(applicationContext)
        repo.handleDeeplinks(intent)
        handleWidgetLaunchIntent(intent)

        setContent {
            CalWidgetApp(
                db = db,
                repo = repo,
                requestedDateKey = requestedDateState.value,
                requestedOpenCreate = requestedOpenCreateState.value,
                requestedTab = requestedTabState.value,
                permissionRefreshKey = permissionVersionState.intValue,
                onRequestNotificationPermission = { requestNotificationPermissionIfNeeded() },
                onConsumeWidgetRequest = {
                    requestedDateState.value = null
                    requestedOpenCreateState.value = false
                    requestedTabState.value = null
                }
            ) {
                CalGlanceWidget().updateAll(applicationContext)
                BabyCareGlanceWidget().updateAll(applicationContext)
                BabyReminderScheduler.reschedule(applicationContext)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (::repo.isInitialized) {
            repo.handleDeeplinks(intent)
        }
        handleWidgetLaunchIntent(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalWidgetApp(
    db: CalDatabase,
    repo: SupabaseSyncRepository,
    requestedDateKey: String?,
    requestedOpenCreate: Boolean,
    requestedTab: Int? = null,
    permissionRefreshKey: Int = 0,
    onRequestNotificationPermission: () -> Unit = {},
    onConsumeWidgetRequest: () -> Unit,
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
            requestedDateKey = requestedDateKey,
            requestedOpenCreate = requestedOpenCreate,
            requestedTab = requestedTab,
            permissionRefreshKey = permissionRefreshKey,
            onRequestNotificationPermission = onRequestNotificationPermission,
            onConsumeWidgetRequest = onConsumeWidgetRequest,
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
    requestedDateKey: String?,
    requestedOpenCreate: Boolean,
    requestedTab: Int? = null,
    permissionRefreshKey: Int = 0,
    onRequestNotificationPermission: () -> Unit = {},
    onConsumeWidgetRequest: () -> Unit,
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val calendars by db.calendarDao().observeActiveCalendars().collectAsState(initial = emptyList())
    val events by db.eventDao().observeActiveEvents().collectAsState(initial = emptyList())
    val highlights by db.dayHighlightDao().observeActiveHighlights().collectAsState(initial = emptyList())
    val babyProfiles by db.babyProfileDao().observeActiveProfiles().collectAsState(initial = emptyList())
    val babyLogs by db.babyLogDao().observeActiveLogs().collectAsState(initial = emptyList())
    val activeBabyProfile = babyProfiles.firstOrNull()

    val sessionStatusFlow = repo.sessionStatus
    val sessionStatus by (sessionStatusFlow?.collectAsState() ?: remember { mutableStateOf<SessionStatus?>(null) })

    var activeTab by remember { mutableIntStateOf(0) } // 0=캘린더, 1=육아, 2=일정, 3=설정
    var currentMonth by remember { mutableStateOf(YearMonth.now()) }
    var selectedDate by remember { mutableStateOf(LocalDate.now()) }
    var babyTabInitialDate by remember { mutableStateOf<LocalDate?>(null) }

    var editingEvent by remember { mutableStateOf<EventEntity?>(null) }
    var createForDate by remember { mutableStateOf<LocalDate?>(null) }
    var createAnniversaryForDate by remember { mutableStateOf<LocalDate?>(null) }
    var sharingEvent by remember { mutableStateOf<EventEntity?>(null) }
    var isAuthBusy by remember { mutableStateOf(false) }
    var authErrorMessage by remember { mutableStateOf<String?>(null) }

    var pendingUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateDownloadProgress by remember { mutableStateOf<Int?>(null) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusMessage by remember { mutableStateOf<String?>(null) }
    var lastUpdateCheckMs by remember { mutableLongStateOf(0L) }
    var awaitingInstallPermission by remember { mutableStateOf(false) }
    var resumeTick by remember { mutableIntStateOf(0) }

    suspend fun runUpdateCheck(silentIfLatest: Boolean) {
        if (isCheckingUpdate) return
        lastUpdateCheckMs = System.currentTimeMillis()
        isCheckingUpdate = true
        updateError = null
        if (!silentIfLatest) {
            updateStatusMessage = "새 버전 확인 중..."
        }
        AppUpdater.checkForUpdate()
            .onSuccess { info ->
                if (info == null) {
                    if (!silentIfLatest) {
                        updateStatusMessage = "현재 최신 버전(v${BuildConfig.VERSION_NAME})을 사용 중입니다."
                    }
                } else {
                    pendingUpdate = info
                    downloadedApkFile = null
                    updateDownloadProgress = 0
                    updateStatusMessage = "새 버전 v${info.version} 다운로드 중..."
                    AppUpdater.downloadApk(context, info) { pct ->
                        updateDownloadProgress = pct
                    }.onSuccess { apkFile ->
                        updateDownloadProgress = null
                        downloadedApkFile = apkFile
                        updateStatusMessage = "새 버전 v${info.version} 다운로드 완료"
                        if (AppUpdater.canRequestPackageInstalls(context)) {
                            AppUpdater.launchApkInstaller(context, apkFile)
                        }
                    }.onFailure { err ->
                        updateDownloadProgress = null
                        updateError = err.message ?: "APK 다운로드에 실패했습니다."
                        updateStatusMessage = updateError
                    }
                }
            }
            .onFailure { err ->
                if (!silentIfLatest) {
                    updateStatusMessage = err.message ?: "업데이트 확인에 실패했습니다."
                }
            }
        isCheckingUpdate = false
    }

    LaunchedEffect(Unit) {
        repo.ensureDefaultLocalCalendar()
        repo.ensureDefaultBabyProfile()
        runUpdateCheck(silentIfLatest = true)
    }

    LaunchedEffect(events) {
        withContext(Dispatchers.IO) {
            EventReminderScheduler.rescheduleAll(context)
        }
    }

    DisposableEffect(context) {
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick += 1
                val readyApk = downloadedApkFile
                if (awaitingInstallPermission && readyApk != null && AppUpdater.canRequestPackageInstalls(context)) {
                    awaitingInstallPermission = false
                    AppUpdater.launchApkInstaller(context, readyApk)
                } else if (
                    pendingUpdate == null &&
                    !isCheckingUpdate &&
                    System.currentTimeMillis() - lastUpdateCheckMs > 60_000L
                ) {
                    scope.launch {
                        runUpdateCheck(silentIfLatest = true)
                    }
                }
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
        }
    }

    LaunchedEffect(activeTab, sessionStatus) {
        if (activeTab == 1 && sessionStatus is SessionStatus.Authenticated) {
            runCatching {
                repo.syncDelta()
                onWidgetRefresh()
            }
        }
    }

    LaunchedEffect(requestedDateKey, requestedOpenCreate, requestedTab) {
        if (requestedDateKey != null || requestedOpenCreate || requestedTab != null) {
            val parsedDate = requestedDateKey?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            }
            if (parsedDate != null) {
                selectedDate = parsedDate
                currentMonth = YearMonth.from(parsedDate)
            }
            activeTab = requestedTab ?: 0
            if (requestedOpenCreate) {
                editingEvent = null
                createForDate = parsedDate ?: selectedDate
            }
            onConsumeWidgetRequest()
        }
    }

    LaunchedEffect(sessionStatus) {
        if (sessionStatus is SessionStatus.Authenticated) {
            authErrorMessage = null
            runCatching {
                repo.registerCurrentFcmToken()
                repo.syncDelta()
                onWidgetRefresh()
            }.onFailure {
                authErrorMessage = SupabaseSyncRepository.formatAuthError(it)
            }
        }
    }

    val defaultCalendarId = calendars.firstOrNull()?.id ?: repo.getOrCreateLocalCalendarId()

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Text(
                        text = when (activeTab) {
                            0 -> "CalWidget"
                            1 -> "육아 일지"
                            2 -> "전체 일정"
                            else -> "설정 및 동기화"
                        },
                        fontWeight = FontWeight.SemiBold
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
                        TextButton(onClick = { activeTab = 3 }) {
                            Text("로그인")
                        }
                    }
                }
            )
        },
        bottomBar = {
            val navColors = NavigationBarItemDefaults.colors(
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    colors = navColors,
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_calendar),
                            contentDescription = "캘린더"
                        )
                    },
                    label = { Text("캘린더") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    colors = navColors,
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_baby),
                            contentDescription = "육아"
                        )
                    },
                    label = { Text("육아") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    colors = navColors,
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_agenda),
                            contentDescription = "일정"
                        )
                    },
                    label = { Text("일정") }
                )
                NavigationBarItem(
                    selected = activeTab == 3,
                    onClick = { activeTab = 3 },
                    colors = navColors,
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_nav_settings),
                            contentDescription = "설정"
                        )
                    },
                    label = { Text("설정") }
                )
            }
        },
        floatingActionButton = {
            if (activeTab == 0 || activeTab == 2) {
                FloatingActionButton(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = {
                        editingEvent = null
                        createForDate = selectedDate
                    }
                ) {
                    Text("+", fontSize = 22.sp, fontWeight = FontWeight.Medium)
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
                    babyProfile = activeBabyProfile,
                    babyLogs = babyLogs,
                    currentUserId = repo.currentUserId(),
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
                    onDeleteCalendar = { cal ->
                        scope.launch {
                            repo.softDeleteCalendar(cal)
                                .onSuccess {
                                    onWidgetRefresh()
                                    snackbarHostState.showSnackbar("'${cal.name}' 캘린더를 삭제했습니다.")
                                }
                                .onFailure { err ->
                                    snackbarHostState.showSnackbar(err.message ?: "캘린더 삭제에 실패했습니다.")
                                }
                        }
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
                    onOpenCreateAnniversary = { date ->
                        createAnniversaryForDate = date
                    },
                    onOpenEditEvent = { ev ->
                        createForDate = null
                        editingEvent = ev
                    },
                    onShareEvent = { ev ->
                        sharingEvent = ev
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
                    },
                    onOpenBabyTabForDate = { d ->
                        babyTabInitialDate = d
                        activeTab = 1
                    },
                    onQuickCreateEvent = { parsed ->
                        scope.launch {
                            val zone = ZoneId.systemDefault()
                            val nowIso = Instant.now().toString()
                            val uid = repo.currentUserId() ?: "local"
                            val startIso = if (parsed.isAllDay) {
                                parsed.date.atStartOfDay().toInstant(ZoneOffset.UTC).toString()
                            } else {
                                parsed.date.atTime(parsed.startTime!!).atZone(zone).toInstant().toString()
                            }
                            val endIso = if (parsed.isAllDay) {
                                parsed.date.atTime(23, 59, 59).toInstant(ZoneOffset.UTC).toString()
                            } else {
                                parsed.date.atTime(parsed.endTime!!).atZone(zone).toInstant().toString()
                            }
                            val entity = EventEntity(
                                id = UUID.randomUUID().toString(),
                                calendarId = defaultCalendarId,
                                userId = uid,
                                title = parsed.title,
                                startAt = startIso,
                                endAt = endIso,
                                isAllDay = parsed.isAllDay,
                                timezone = if (parsed.isAllDay) "UTC" else zone.id,
                                createdBy = uid,
                                updatedBy = uid,
                                createdAt = nowIso,
                                updatedAt = nowIso,
                            )
                            repo.upsertLocalAndPush(entity)
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar("'${parsed.title}' 일정을 추가했습니다.")
                        }
                    },
                    onShiftEvent = { ev, deltaDays ->
                        scope.launch {
                            val nowIso = Instant.now().toString()
                            val uid = repo.currentUserId() ?: ev.updatedBy
                            val deltaSec = deltaDays.toLong() * 86_400L
                            val newStart = runCatching { Instant.parse(ev.startAt).plusSeconds(deltaSec).toString() }.getOrDefault(ev.startAt)
                            val newEnd = runCatching { Instant.parse(ev.endAt).plusSeconds(deltaSec).toString() }.getOrDefault(ev.endAt)
                            val updated = ev.copy(
                                startAt = newStart,
                                endAt = newEnd,
                                updatedBy = uid,
                                version = ev.version + 1,
                                updatedAt = nowIso,
                            )
                            repo.upsertLocalAndPush(updated)
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar("일정을 내일(+1일)로 이동했습니다.")
                        }
                    },
                    onDuplicateEvent = { ev, deltaDays ->
                        scope.launch {
                            val nowIso = Instant.now().toString()
                            val uid = repo.currentUserId() ?: ev.createdBy
                            val deltaSec = deltaDays.toLong() * 86_400L
                            val newStart = runCatching { Instant.parse(ev.startAt).plusSeconds(deltaSec).toString() }.getOrDefault(ev.startAt)
                            val newEnd = runCatching { Instant.parse(ev.endAt).plusSeconds(deltaSec).toString() }.getOrDefault(ev.endAt)
                            val copied = ev.copy(
                                id = UUID.randomUUID().toString(),
                                startAt = newStart,
                                endAt = newEnd,
                                isCompleted = false,
                                rrule = null,
                                exdates = emptyList(),
                                recurrenceId = null,
                                originalStartAt = null,
                                createdBy = uid,
                                updatedBy = uid,
                                version = 1,
                                createdAt = nowIso,
                                updatedAt = nowIso,
                                deletedAt = null,
                            )
                            repo.upsertLocalAndPush(copied)
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar("일정을 다음 주(+7일)로 복사했습니다.")
                        }
                    }
                )

                1 -> BabyCareTab(
                    babyProfile = activeBabyProfile,
                    logs = babyLogs,
                    onSaveProfile = { name, birthDate, gender ->
                        scope.launch {
                            repo.upsertBabyProfile(activeBabyProfile, name, birthDate, gender)
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar("아기 프로필을 저장했습니다.")
                        }
                    },
                    onRegisterMilestones = { name, birthDate ->
                        scope.launch {
                            val count = repo.registerBabyMilestonesAndVaccines(defaultCalendarId, name, birthDate)
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar(
                                if (count > 0) "기념일·예방접종 ${count}건을 달력에 등록했습니다." else "이미 모든 기념일·예방접종이 등록되어 있습니다."
                            )
                        }
                    },
                    onSyncNow = {
                        scope.launch {
                            runCatching {
                                repo.syncDelta()
                                onWidgetRefresh()
                                snackbarHostState.showSnackbar("부부 육아 기록을 동기화했습니다.")
                            }.onFailure {
                                snackbarHostState.showSnackbar("동기화를 위해 설정 탭에서 로그인해 주세요.")
                            }
                        }
                    },
                    onAddFeed = { ml, memo ->
                        scope.launch {
                            repo.addBabyLog(
                                category = "feed",
                                babyId = activeBabyProfile?.id,
                                amountMl = ml,
                                memo = memo,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onAddFood = { food, memo, isNewFood, reaction ->
                        scope.launch {
                            repo.addBabyLog(
                                category = "food",
                                babyId = activeBabyProfile?.id,
                                foodText = food,
                                isNewFood = isNewFood,
                                allergyReaction = reaction,
                                memo = memo,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onStartSleep = {
                        scope.launch {
                            repo.addBabyLog(
                                category = "sleep",
                                babyId = activeBabyProfile?.id,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onEndSleep = { activeLog ->
                        scope.launch {
                            repo.endActiveSleep(activeLog)
                            onWidgetRefresh()
                        }
                    },
                    onAddDiaper = { kind ->
                        scope.launch {
                            repo.addBabyLog(
                                category = "diaper",
                                babyId = activeBabyProfile?.id,
                                diaperKind = kind,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onAddTempOrMed = { temp, memo ->
                        scope.launch {
                            repo.addBabyLog(
                                category = if (temp != null) "temp" else "medicine",
                                babyId = activeBabyProfile?.id,
                                temperature = temp,
                                memo = memo,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onAddBath = {
                        scope.launch {
                            repo.addBabyLog(
                                category = "bath",
                                babyId = activeBabyProfile?.id,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onAddMedicineQuick = { medName ->
                        scope.launch {
                            repo.addBabyLog(
                                category = "medicine",
                                babyId = activeBabyProfile?.id,
                                memo = medName,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onAddGrowth = { w, h, hd, memo ->
                        scope.launch {
                            repo.addBabyLog(
                                category = "growth",
                                babyId = activeBabyProfile?.id,
                                weightKg = w,
                                heightCm = h,
                                headCm = hd,
                                memo = memo,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onUploadPhoto = { bytes, memo ->
                        val uploaded = repo.uploadBabyPhoto(activeBabyProfile?.id, bytes)
                        uploaded.map { path ->
                            repo.addBabyLog(
                                category = "photo",
                                babyId = activeBabyProfile?.id,
                                photoStoragePath = path,
                                memo = memo,
                            )
                            onWidgetRefresh()
                        }
                    },
                    onLoadPhotoBytes = { path -> repo.downloadAttachmentBytes(path) },
                    onReminderSettingsChanged = {
                        scope.launch { onWidgetRefresh() }
                    },
                    onDeleteLog = { target ->
                        scope.launch {
                            repo.softDeleteBabyLog(target)
                            onWidgetRefresh()
                        }
                    },
                    initialSelectedDate = babyTabInitialDate,
                )

                2 -> AgendaTab(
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
                    },
                    onShareEvent = { ev ->
                        sharingEvent = ev
                    }
                )

                else -> SettingsAccountTab(
                    sessionStatus = sessionStatus,
                    userEmail = repo.currentUserEmail(),
                    isAuthBusy = isAuthBusy,
                    authErrorMessage = authErrorMessage,
                    calendars = calendars,
                    events = events,
                    currentUserId = repo.currentUserId(),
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
                    onImportIcsEvents = { parsedList ->
                        scope.launch {
                            val nowIso = Instant.now().toString()
                            val uid = repo.currentUserId() ?: "local"
                            val zoneId = ZoneId.systemDefault().id
                            for (p in parsedList) {
                                val entity = EventEntity(
                                    id = UUID.randomUUID().toString(),
                                    calendarId = defaultCalendarId,
                                    userId = uid,
                                    title = p.title,
                                    description = p.description,
                                    location = p.location,
                                    startAt = p.startAt,
                                    endAt = p.endAt,
                                    isAllDay = p.isAllDay,
                                    timezone = if (p.isAllDay) "UTC" else zoneId,
                                    rrule = p.rrule,
                                    createdBy = uid,
                                    updatedBy = uid,
                                    createdAt = nowIso,
                                    updatedAt = nowIso,
                                )
                                repo.upsertLocalAndPush(entity)
                            }
                            onWidgetRefresh()
                            snackbarHostState.showSnackbar("ICS 일정 ${parsedList.size}건을 가져왔습니다.")
                        }
                    },
                    onToggleCalendarVisibility = { cal ->
                        scope.launch {
                            repo.toggleCalendarVisibility(cal)
                            onWidgetRefresh()
                        }
                    },
                    onDeleteCalendar = { cal ->
                        scope.launch {
                            repo.softDeleteCalendar(cal)
                                .onSuccess {
                                    onWidgetRefresh()
                                    snackbarHostState.showSnackbar("'${cal.name}' 캘린더를 삭제했습니다.")
                                }
                                .onFailure { err ->
                                    snackbarHostState.showSnackbar(err.message ?: "캘린더 삭제에 실패했습니다.")
                                }
                        }
                    },
                    onChangeThemeMode = onChangeThemeMode,
                    onChangeFirstDayOfWeek = onChangeFirstDayOfWeek,
                    onChangeShowHolidays = onChangeShowHolidays,
                    onChangeShowLunar = onChangeShowLunar,
                    currentVersionLabel = "v${BuildConfig.VERSION_NAME} (빌드 #${BuildConfig.APP_BUILD_NUMBER})",
                    isCheckingUpdate = isCheckingUpdate,
                    updateStatusMessage = updateStatusMessage,
                    onCheckForUpdate = {
                        scope.launch {
                            runUpdateCheck(silentIfLatest = false)
                        }
                    },
                    hasNotificationPermission = remember(resumeTick, permissionRefreshKey) {
                        EventReminderScheduler.hasNotificationPermission(context)
                    },
                    canScheduleExactAlarms = remember(resumeTick, permissionRefreshKey) {
                        EventReminderScheduler.canScheduleExactAlarms(context)
                    },
                    onRequestNotificationPermission = onRequestNotificationPermission,
                    onOpenExactAlarmSettings = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val intent = Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}")
                            )
                            context.startActivity(intent)
                        }
                    },
                    onSendTestNotification = {
                        if (!EventReminderScheduler.hasNotificationPermission(context)) {
                            onRequestNotificationPermission()
                        } else {
                            EventReminderScheduler.showTestNotification(context)
                            scope.launch {
                                snackbarHostState.showSnackbar("테스트 알림을 발송했습니다. 상단 알림바를 확인하세요.")
                            }
                        }
                    },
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
            onSaveWithPhotos = { saved, pendingPhotos ->
                createForDate = null
                editingEvent = null
                scope.launch {
                    repo.upsertLocalAndPush(saved)
                    if (pendingPhotos.isNotEmpty() && repo.currentUserId() != null) {
                        var failedCount = 0
                        for ((bytes, name) in pendingPhotos) {
                            repo.uploadPhotoAttachment(saved.calendarId, saved.id, bytes, name)
                                .onFailure { failedCount += 1 }
                        }
                        if (failedCount > 0) {
                            snackbarHostState.showSnackbar("일정은 저장되었으나 사진 ${failedCount}건 업로드에 실패했습니다.")
                        }
                    }
                    onWidgetRefresh()
                }
            },
            onLoadAttachments = { eventId -> repo.fetchEventAttachments(eventId) },
            onDownloadAttachmentBytes = { storagePath -> repo.downloadAttachmentBytes(storagePath) },
            onUploadPhoto = { calendarId, eventId, bytes, title ->
                repo.uploadPhotoAttachment(calendarId, eventId, bytes, title)
            },
            onDeleteAttachment = { att -> repo.deleteAttachment(att) },
            onDelete = { target ->
                createForDate = null
                editingEvent = null
                scope.launch {
                    repo.softDeleteEvent(target)
                    onWidgetRefresh()
                }
            },
            onShare = { target ->
                createForDate = null
                editingEvent = null
                sharingEvent = target
            },
            onDismiss = {
                createForDate = null
                editingEvent = null
            }
        )
    }

    val annivDate = createAnniversaryForDate
    if (annivDate != null) {
        AnniversaryQuickDialog(
            initialDate = annivDate,
            calendars = calendars,
            defaultCalendarId = defaultCalendarId,
            userId = repo.currentUserId(),
            onSave = { saved ->
                createAnniversaryForDate = null
                scope.launch {
                    repo.upsertLocalAndPush(saved)
                    onWidgetRefresh()
                    snackbarHostState.showSnackbar("🎂 '${saved.title}' 기념일을 등록했습니다.")
                }
            },
            onDismiss = { createAnniversaryForDate = null }
        )
    }

    val targetShareEvent = sharingEvent
    if (targetShareEvent != null) {
        ShareEventDialog(
            event = targetShareEvent,
            repo = repo,
            onOpenLoginTab = { activeTab = 3 },
            onShared = { count ->
                sharingEvent = null
                scope.launch {
                    snackbarHostState.showSnackbar("${count}명의 공유 캘린더에 일정을 추가했습니다.")
                }
            },
            onDismiss = { sharingEvent = null }
        )
    }

    val activeUpdate = pendingUpdate
    if (activeUpdate != null) {
        val canInstall = remember(resumeTick, activeUpdate) {
            AppUpdater.canRequestPackageInstalls(context)
        }
        val apkReady = downloadedApkFile
        val progress = updateDownloadProgress
        AlertDialog(
            onDismissRequest = {
                if (progress == null) {
                    pendingUpdate = null
                }
            },
            title = { Text("새 업데이트 (v${activeUpdate.version})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeUpdate.notes.isNotBlank()) {
                        Text(activeUpdate.notes, style = MaterialTheme.typography.bodySmall)
                    }
                    when {
                        progress != null -> {
                            Text("업데이트 다운로드 중... ($progress%)")
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { progress / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        updateError != null -> {
                            Text(updateError ?: "", color = MaterialTheme.colorScheme.error)
                        }
                        apkReady != null && !canInstall -> {
                            Text("자동 설치를 위해 '출처를 알 수 없는 앱 설치' 권한을 허용해 주세요.")
                        }
                        apkReady != null -> {
                            Text("다운로드가 완료되었습니다. 설치 화면을 실행할 준비가 되었습니다.")
                        }
                    }
                }
            },
            confirmButton = {
                when {
                    progress != null -> {}
                    updateError != null -> {
                        Button(onClick = {
                            scope.launch {
                                pendingUpdate = null
                                runUpdateCheck(silentIfLatest = false)
                            }
                        }) {
                            Text("다시 시도")
                        }
                    }
                    apkReady != null && !canInstall -> {
                        Button(onClick = {
                            awaitingInstallPermission = true
                            AppUpdater.openInstallPermissionSettings(context)
                        }) {
                            Text("설치 권한 허용")
                        }
                    }
                    apkReady != null -> {
                        Button(onClick = { AppUpdater.launchApkInstaller(context, apkReady) }) {
                            Text("지금 업데이트 설치")
                        }
                    }
                }
            },
            dismissButton = {
                if (progress == null) {
                    TextButton(onClick = { pendingUpdate = null }) {
                        Text("나중에")
                    }
                }
            }
        )
    }
}
