package com.calwidget.data.remote

import android.content.Context
import android.content.Intent
import android.os.Build
import com.calwidget.BuildConfig
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.DayHighlightEntity
import com.calwidget.data.local.EventEntity
import com.google.firebase.messaging.FirebaseMessaging
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.Realtime
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.resume

@Serializable
data class DeviceTokenPayload(
    @SerialName("user_id") val userId: String,
    val platform: String = "android",
    @SerialName("fcm_token") val fcmToken: String,
    @SerialName("device_name") val deviceName: String? = null,
)

@Serializable
private data class DayHighlightUpsertPayload(
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("date_key") val dateKey: String,
    @SerialName("bg_color") val bgColor: String,
    @SerialName("updated_by") val updatedBy: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

class SupabaseSyncRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = CalDatabase.getInstance(appContext)
    private val dao = db.eventDao()
    private val calendarDao = db.calendarDao()
    private val highlightDao = db.dayHighlightDao()
    private val prefs = appContext.getSharedPreferences("calwidget_sync", Context.MODE_PRIVATE)

    val client: SupabaseClient? = getOrCreateClient()

    val sessionStatus: StateFlow<SessionStatus>?
        get() = client?.auth?.sessionStatus

    fun currentUserId(): String? = client?.auth?.currentUserOrNull()?.id

    fun currentUserEmail(): String? = client?.auth?.currentUserOrNull()?.email

    fun handleDeeplinks(intent: Intent) {
        client?.handleDeeplinks(intent)
    }

    suspend fun signInWithEmail(email: String, password: String): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.auth.signInWith(Email) {
                this.email = email
                this.password = password
            }
            Unit
        }
    }

    suspend fun signUpWithEmail(email: String, password: String): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.auth.signUpWith(Email) {
                this.email = email
                this.password = password
            }
            Unit
        }
    }

    suspend fun signInWithGoogle(): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.auth.signInWith(Google)
            Unit
        }
    }

    suspend fun signOut() {
        runCatching { client?.auth?.signOut() }
        dao.clearAll()
        calendarDao.clearAll()
        highlightDao.clearAll()
    }

    suspend fun registerFcmToken(fcmToken: String, deviceName: String?) {
        val c = client ?: return
        val uid = currentUserId() ?: return
        runCatching {
            c.postgrest["device_tokens"].upsert(
                DeviceTokenPayload(userId = uid, fcmToken = fcmToken, deviceName = deviceName)
            )
        }
    }

    suspend fun registerCurrentFcmToken() {
        if (currentUserId() == null) return
        val token = suspendCancellableCoroutine<String?> { cont ->
            runCatching {
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { t -> if (cont.isActive) cont.resume(t) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        } ?: return
        registerFcmToken(token, Build.MODEL)
    }

    fun getOrCreateLocalCalendarId(): String {
        val existing = prefs.getString("local_calendar_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("local_calendar_id", created).apply()
        return created
    }

    suspend fun ensureDefaultLocalCalendar(): CalendarEntity {
        val active = calendarDao.getActiveCalendarsSnapshot()
        if (active.isNotEmpty()) return active.first()

        val nowIso = Instant.now().toString()
        val created = CalendarEntity(
            id = getOrCreateLocalCalendarId(),
            userId = currentUserId() ?: "local",
            name = "내 일정",
            color = "#4F8EF7",
            kind = "personal",
            isDefault = true,
            isVisible = true,
            sortOrder = 0,
            createdAt = nowIso,
            updatedAt = nowIso,
        )
        calendarDao.upsert(created)
        return created
    }

    suspend fun syncDelta() {
        val c = client ?: return
        c.auth.awaitInitialization()
        val uid = currentUserId() ?: return

        val lastCalUpdated = calendarDao.getLastUpdatedAt()
        val remoteCals = c.postgrest["calendars"].select {
            if (lastCalUpdated != null) {
                filter { gt("updated_at", lastCalUpdated) }
            }
        }.decodeList<CalendarEntity>()
        calendarDao.mergeDeltaLww(remoteCals)

        var activeCals = calendarDao.getActiveCalendarsSnapshot()
        if (activeCals.isEmpty()) {
            val nowIso = Instant.now().toString()
            val createdCal = CalendarEntity(
                id = UUID.randomUUID().toString(),
                userId = uid,
                name = "내 일정",
                color = "#4F8EF7",
                kind = "personal",
                isDefault = true,
                isVisible = true,
                sortOrder = 0,
                createdAt = nowIso,
                updatedAt = nowIso,
            )
            runCatching { c.postgrest["calendars"].upsert(createdCal) }
            calendarDao.upsert(createdCal)
            activeCals = listOf(createdCal)
        }

        val primaryCal = activeCals.first()
        val localDrafts = dao.getLocalDraftEvents()
        for (draft in localDrafts) {
            val remapped = draft.copy(
                calendarId = primaryCal.id,
                userId = uid,
                createdBy = uid,
                updatedBy = uid,
                updatedAt = Instant.now().toString(),
            )
            upsertLocalAndPush(remapped)
        }

        val lastUpdated = dao.getLastUpdatedAt()
        val remoteEvents = c.postgrest["events"].select {
            if (lastUpdated != null) {
                filter { gt("updated_at", lastUpdated) }
            }
        }.decodeList<EventEntity>()
        dao.mergeDeltaLww(remoteEvents)

        val lastHlUpdated = highlightDao.getLastUpdatedAt()
        val remoteHighlights = runCatching {
            c.postgrest["calendar_day_highlights"].select {
                if (lastHlUpdated != null) {
                    filter { gt("updated_at", lastHlUpdated) }
                }
            }.decodeList<DayHighlightEntity>()
        }.getOrDefault(emptyList())
        if (remoteHighlights.isNotEmpty()) {
            highlightDao.mergeDeltaLww(remoteHighlights)
        }
    }

    suspend fun upsertLocalAndPush(event: EventEntity) {
        dao.upsert(event)
        val c = client ?: return
        c.auth.awaitInitialization()
        if (currentUserId() == null) return
        runCatching {
            c.postgrest["events"].upsert(event)
        }
    }

    suspend fun toggleEventCompleted(eventId: String): EventEntity? {
        val existing = dao.getById(eventId) ?: return null
        val updated = existing.copy(
            isCompleted = !existing.isCompleted,
            updatedBy = currentUserId() ?: existing.updatedBy,
            version = existing.version + 1,
            updatedAt = Instant.now().toString(),
        )
        upsertLocalAndPush(updated)
        return updated
    }

    suspend fun softDeleteEvent(event: EventEntity) {
        val nowIso = Instant.now().toString()
        val deleted = event.copy(
            deletedAt = nowIso,
            updatedBy = currentUserId() ?: event.updatedBy,
            version = event.version + 1,
            updatedAt = nowIso,
        )
        upsertLocalAndPush(deleted)
    }

    suspend fun createCalendar(name: String, color: String, kind: String): CalendarEntity {
        val nowIso = Instant.now().toString()
        val uid = currentUserId() ?: "local"
        val existing = calendarDao.getActiveCalendarsSnapshot()
        val cal = CalendarEntity(
            id = UUID.randomUUID().toString(),
            userId = uid,
            name = name.trim(),
            color = color,
            kind = kind,
            isDefault = existing.isEmpty(),
            isVisible = true,
            sortOrder = existing.size,
            createdAt = nowIso,
            updatedAt = nowIso,
        )
        calendarDao.upsert(cal)
        val c = client
        if (c != null && currentUserId() != null) {
            runCatching { c.postgrest["calendars"].upsert(cal) }
        }
        return cal
    }

    suspend fun toggleCalendarVisibility(calendar: CalendarEntity) {
        val updated = calendar.copy(
            isVisible = !calendar.isVisible,
            updatedAt = Instant.now().toString(),
        )
        calendarDao.upsert(updated)
        val c = client ?: return
        c.auth.awaitInitialization()
        if (currentUserId() == null) return
        runCatching {
            c.postgrest["calendars"].upsert(updated)
        }
    }

    suspend fun upsertDayHighlight(calendarId: String, dateKey: String, bgColor: String) {
        val existing = highlightDao.getByCalendarAndDate(calendarId, dateKey)
        val nowIso = Instant.now().toString()
        val uid = currentUserId() ?: "local"
        val entity = DayHighlightEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            calendarId = calendarId,
            dateKey = dateKey,
            bgColor = bgColor,
            updatedBy = uid,
            createdAt = existing?.createdAt ?: nowIso,
            updatedAt = nowIso,
            deletedAt = null,
        )
        highlightDao.upsert(entity)
        val c = client ?: return
        if (currentUserId() == null) return
        runCatching {
            c.postgrest["calendar_day_highlights"].upsert(
                DayHighlightUpsertPayload(
                    calendarId = calendarId,
                    dateKey = dateKey,
                    bgColor = bgColor,
                    updatedBy = uid,
                    deletedAt = null,
                )
            ) {
                onConflict = "calendar_id,date_key"
            }
        }
    }

    suspend fun clearDayHighlight(highlight: DayHighlightEntity) {
        val nowIso = Instant.now().toString()
        val uid = currentUserId() ?: highlight.updatedBy
        val deleted = highlight.copy(
            updatedBy = uid,
            updatedAt = nowIso,
            deletedAt = nowIso,
        )
        highlightDao.upsert(deleted)
        val c = client ?: return
        if (currentUserId() == null) return
        runCatching {
            c.postgrest["calendar_day_highlights"].upsert(
                DayHighlightUpsertPayload(
                    calendarId = highlight.calendarId,
                    dateKey = highlight.dateKey,
                    bgColor = highlight.bgColor,
                    updatedBy = uid,
                    deletedAt = nowIso,
                )
            ) {
                onConflict = "calendar_id,date_key"
            }
        }
    }

    suspend fun acceptCalendarInvitation(token: String): Result<String> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        val cleanToken = extractInviteToken(token)
            ?: return Result.failure(IllegalArgumentException("유효한 초대 토큰이나 링크를 입력해 주세요."))
        return runCatching {
            c.auth.awaitInitialization()
            val result = c.postgrest.rpc(
                "accept_calendar_invitation",
                buildJsonObject { put("p_token", cleanToken) }
            ).decodeAs<String>()
            syncDelta()
            result
        }
    }

    private fun extractInviteToken(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return runCatching {
                android.net.Uri.parse(trimmed).getQueryParameter("invite")?.trim()?.ifEmpty { null }
            }.getOrNull()
        }
        return trimmed
    }

    companion object {
        @Volatile
        private var cachedClient: SupabaseClient? = null

        private fun getOrCreateClient(): SupabaseClient? {
            if (BuildConfig.SUPABASE_URL.isBlank() || BuildConfig.SUPABASE_ANON_KEY.isBlank()) {
                return null
            }
            return cachedClient ?: synchronized(this) {
                cachedClient ?: createSupabaseClient(
                    supabaseUrl = BuildConfig.SUPABASE_URL,
                    supabaseKey = BuildConfig.SUPABASE_ANON_KEY
                ) {
                    install(Auth) {
                        scheme = "com.calwidget"
                        host = "login-callback"
                    }
                    install(Postgrest)
                    install(Realtime)
                }.also { cachedClient = it }
            }
        }
    }
}
