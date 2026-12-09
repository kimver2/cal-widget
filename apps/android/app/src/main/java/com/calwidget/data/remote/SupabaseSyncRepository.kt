package com.calwidget.data.remote

import android.content.Context
import android.os.Build
import com.calwidget.BuildConfig
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.CalendarEntity
import com.calwidget.data.local.EventEntity
import com.google.firebase.messaging.FirebaseMessaging
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.Realtime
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

class SupabaseSyncRepository(private val context: Context) {
    private val db = CalDatabase.getInstance(context)
    private val dao = db.eventDao()
    private val calendarDao = db.calendarDao()
    private val prefs = context.getSharedPreferences("calwidget_sync", Context.MODE_PRIVATE)

    val client: SupabaseClient? = if (
        BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_ANON_KEY.isNotBlank()
    ) {
        createSupabaseClient(
            supabaseUrl = BuildConfig.SUPABASE_URL,
            supabaseKey = BuildConfig.SUPABASE_ANON_KEY
        ) {
            install(Auth)
            install(Postgrest)
            install(Realtime)
        }
    } else {
        null
    }

    fun currentUserId(): String? = client?.auth?.currentUserOrNull()?.id

    suspend fun signInWithEmail(email: String, password: String) {
        client?.auth?.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun signUpWithEmail(email: String, password: String) {
        client?.auth?.signUpWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun signInWithGoogle() {
        client?.auth?.signInWith(Google)
    }

    suspend fun signOut() {
        runCatching { client?.auth?.signOut() }
        dao.clearAll()
        calendarDao.clearAll()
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
                filter {
                    gt("updated_at", lastUpdated)
                }
            }
        }.decodeList<EventEntity>()

        dao.mergeDeltaLww(remoteEvents)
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

    suspend fun acceptCalendarInvitation(token: String): Result<String> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.auth.awaitInitialization()
            val result = c.postgrest.rpc(
                "accept_calendar_invitation",
                buildJsonObject { put("p_token", token.trim()) }
            ).decodeAs<String>()
            syncDelta()
            result
        }
    }
}
