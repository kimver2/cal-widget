package com.calwidget.data.remote

import android.content.Context
import android.content.Intent
import android.os.Build
import com.calwidget.BuildConfig
import com.calwidget.reminder.EventReminderScheduler
import com.calwidget.data.local.BabyLogEntity
import com.calwidget.data.local.BabyProfileEntity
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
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
data class CalendarMemberRemote(
    val id: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("user_id") val userId: String,
    val role: String = "viewer",
    @SerialName("is_visible") val isVisible: Boolean = true,
    @SerialName("color_override") val colorOverride: String? = null,
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("notify_on_change") val notifyOnChange: Boolean = true,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class ProfileRemote(
    val id: String,
    val email: String? = null,
    @SerialName("display_name") val displayName: String = "",
    @SerialName("avatar_url") val avatarUrl: String? = null,
)

@Serializable
data class CalendarInvitationRemote(
    val id: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("invited_by") val invitedBy: String,
    @SerialName("invited_email") val invitedEmail: String? = null,
    @SerialName("invite_token") val inviteToken: String,
    val role: String = "editor",
    @SerialName("max_uses") val maxUses: Int = 1,
    @SerialName("use_count") val useCount: Int = 0,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("revoked_at") val revokedAt: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class PendingInvitationRemote(
    val id: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("calendar_name") val calendarName: String,
    @SerialName("calendar_kind") val calendarKind: String = "shared",
    @SerialName("inviter_name") val inviterName: String = "가족 멤버",
    val role: String = "editor",
    @SerialName("invite_token") val inviteToken: String,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
private data class CreateInvitationPayload(
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("invited_by") val invitedBy: String,
    @SerialName("invited_email") val invitedEmail: String? = null,
    val role: String,
    @SerialName("max_uses") val maxUses: Int,
    @SerialName("expires_at") val expiresAt: String,
)

@Serializable
private data class DayHighlightUpsertPayload(
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("date_key") val dateKey: String,
    @SerialName("bg_color") val bgColor: String,
    @SerialName("updated_by") val updatedBy: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
data class EventAttachmentRemote(
    val id: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("uploaded_by") val uploadedBy: String,
    val kind: String = "photo",
    @SerialName("storage_path") val storagePath: String? = null,
    @SerialName("external_url") val externalUrl: String? = null,
    val title: String? = null,
    @SerialName("mime_type") val mimeType: String? = null,
    @SerialName("file_size_bytes") val fileSizeBytes: Long? = null,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("deleted_at") val deletedAt: String? = null,
)

@Serializable
private data class EventAttachmentInsertPayload(
    val id: String,
    @SerialName("event_id") val eventId: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("uploaded_by") val uploadedBy: String,
    val kind: String = "photo",
    @SerialName("storage_path") val storagePath: String,
    @SerialName("external_url") val externalUrl: String? = null,
    val title: String,
    @SerialName("mime_type") val mimeType: String,
    @SerialName("file_size_bytes") val fileSizeBytes: Long,
    @SerialName("expires_at") val expiresAt: String? = null,
    @SerialName("deleted_at") val deletedAt: String? = null,
)

class SupabaseSyncRepository(context: Context) {
    private val appContext = context.applicationContext
    private val db = CalDatabase.getInstance(appContext)
    private val dao = db.eventDao()
    private val calendarDao = db.calendarDao()
    private val highlightDao = db.dayHighlightDao()
    private val babyProfileDao = db.babyProfileDao()
    private val babyLogDao = db.babyLogDao()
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

    private suspend fun checkGoogleProviderEnabled(): Boolean = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        val key = BuildConfig.SUPABASE_ANON_KEY
        if (baseUrl.isBlank() || key.isBlank()) return@withContext false

        runCatching {
            val conn = (URL("$baseUrl/auth/v1/settings").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("apikey", key)
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching true
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val external = json.optJSONObject("external")
                external?.optBoolean("google", false) ?: true
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(true)
    }

    suspend fun signInWithGoogle(): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        if (!checkGoogleProviderEnabled()) {
            return Result.failure(
                IllegalStateException("Supabase 대시보드에서 Google 로그인이 아직 활성화되지 않았습니다. 지금은 이메일 회원가입/로그인을 이용해 주세요.")
            )
        }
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
        babyProfileDao.clearAll()
        babyLogDao.clearAll()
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

        val hadSyncedCalendarsBefore = calendarDao.getSyncedActiveCalendarsSnapshot().isNotEmpty()
        runCatching { c.postgrest.rpc("ensure_user_default_calendars") }

        val lastCalUpdated = calendarDao.getLastUpdatedAt()
        val remoteCals = c.postgrest["calendars"].select {
            if (lastCalUpdated != null) {
                filter { gt("updated_at", lastCalUpdated) }
            }
        }.decodeList<CalendarEntity>()
        val normalizedCals = if (!hadSyncedCalendarsBefore) {
            remoteCals.map { it.copy(isVisible = true) }
        } else {
            remoteCals
        }
        calendarDao.mergeDeltaLww(normalizedCals)

        var activeCals = calendarDao.getSyncedActiveCalendarsSnapshot()
        if (activeCals.isEmpty()) {
            val nowIso = Instant.now().toString()
            val personalCal = CalendarEntity(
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
            val sharedCal = CalendarEntity(
                id = UUID.randomUUID().toString(),
                userId = uid,
                name = "공유 캘린더",
                color = "#10B981",
                kind = "shared",
                isDefault = false,
                isVisible = true,
                sortOrder = 1,
                createdAt = nowIso,
                updatedAt = nowIso,
            )
            runCatching { c.postgrest["calendars"].upsert(listOf(personalCal, sharedCal)) }
            calendarDao.upsert(personalCal)
            calendarDao.upsert(sharedCal)
            activeCals = listOf(personalCal, sharedCal)
        }

        val primaryCal = activeCals.firstOrNull { it.isDefault } ?: activeCals.first()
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
        calendarDao.deleteLocalPlaceholders()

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

        val lastBabyProfileUpdated = babyProfileDao.getLastUpdatedAt()
        val remoteBabyProfiles = runCatching {
            c.postgrest["baby_profiles"].select {
                if (lastBabyProfileUpdated != null) {
                    filter { gt("updated_at", lastBabyProfileUpdated) }
                }
            }.decodeList<BabyProfileEntity>()
        }.getOrDefault(emptyList())
        if (remoteBabyProfiles.isNotEmpty()) {
            babyProfileDao.deleteLocalPlaceholders()
            babyProfileDao.mergeDeltaLww(remoteBabyProfiles)
        }

        val lastBabyLogUpdated = babyLogDao.getLastUpdatedAt()
        val remoteBabyLogs = runCatching {
            c.postgrest["baby_logs"].select {
                if (lastBabyLogUpdated != null) {
                    filter { gt("updated_at", lastBabyLogUpdated) }
                }
            }.decodeList<BabyLogEntity>()
        }.getOrDefault(emptyList())
        if (remoteBabyLogs.isNotEmpty()) {
            babyLogDao.mergeDeltaLww(remoteBabyLogs)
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

    fun canDeleteCalendar(
        calendar: CalendarEntity,
        activeCalendars: List<CalendarEntity>,
    ): Pair<Boolean, String?> {
        val uid = currentUserId()
        val isOwner = uid == null || calendar.userId == "local" || calendar.userId == uid
        if (!isOwner) {
            return false to "캘린더 소유자만 삭제할 수 있습니다."
        }
        if (activeCalendars.size <= 1) {
            return false to "최소 1개의 캘린더는 유지해야 합니다."
        }
        if (calendar.isDefault) {
            return false to "기본 캘린더는 삭제할 수 없습니다."
        }
        val ownerId = uid ?: calendar.userId
        if (calendar.kind == "personal" && calendar.name == "내 일정") {
            val hasOtherPersonal = activeCalendars.any {
                it.id != calendar.id && it.userId == ownerId && it.kind == "personal"
            }
            if (!hasOtherPersonal) {
                return false to "기본 개인 캘린더는 삭제할 수 없습니다."
            }
        }
        if (calendar.kind == "shared" && calendar.name == "공유 캘린더") {
            val hasOtherShared = activeCalendars.any {
                it.id != calendar.id && it.userId == ownerId && it.kind == "shared"
            }
            if (!hasOtherShared) {
                return false to "기본 공유 캘린더는 삭제할 수 없습니다."
            }
        }
        return true to null
    }

    suspend fun softDeleteCalendar(calendar: CalendarEntity): Result<CalendarEntity> {
        val activeCalendars = calendarDao.getActiveCalendarsSnapshot()
        val (allowed, reason) = canDeleteCalendar(calendar, activeCalendars)
        if (!allowed) {
            return Result.failure(IllegalStateException(reason ?: "이 캘린더는 삭제할 수 없습니다."))
        }

        val nowIso = Instant.now().toString()
        val deleted = calendar.copy(
            deletedAt = nowIso,
            updatedAt = nowIso,
        )

        val c = client
        val uid = currentUserId()
        if (c != null && uid != null && calendar.userId != "local") {
            val remoteResult = runCatching {
                c.auth.awaitInitialization()
                c.postgrest["calendars"].update({
                    set("deleted_at", nowIso)
                    set("updated_at", nowIso)
                }) {
                    filter { eq("id", calendar.id) }
                }
            }
            if (remoteResult.isFailure) {
                return Result.failure(
                    remoteResult.exceptionOrNull()
                        ?: IllegalStateException("캘린더 삭제 동기화에 실패했습니다.")
                )
            }
        }

        calendarDao.upsert(deleted)
        runCatching { EventReminderScheduler.rescheduleAll(appContext) }
        return Result.success(deleted)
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

    suspend fun ensureDefaultBabyProfile(): BabyProfileEntity {
        val active = babyProfileDao.getActiveProfilesSnapshot()
        if (active.isNotEmpty()) return active.first()

        val nowIso = Instant.now().toString()
        val created = BabyProfileEntity(
            id = UUID.randomUUID().toString(),
            name = "신유하",
            birthDate = "2026-02-11",
            gender = "female",
            createdBy = currentUserId() ?: "local",
            createdAt = nowIso,
            updatedAt = nowIso,
            deletedAt = null,
        )
        babyProfileDao.upsert(created)
        return created
    }

    suspend fun upsertBabyProfile(
        existing: BabyProfileEntity?,
        name: String,
        birthDate: String,
        gender: String = existing?.gender ?: "female",
    ): BabyProfileEntity {
        val nowIso = Instant.now().toString()
        val uid = currentUserId()
        val cleanName = name.trim().ifEmpty { "신유하" }
        val entity = existing?.copy(
            name = cleanName,
            birthDate = birthDate,
            gender = gender,
            updatedAt = nowIso,
            deletedAt = null,
        ) ?: BabyProfileEntity(
            id = UUID.randomUUID().toString(),
            name = cleanName,
            birthDate = birthDate,
            gender = gender,
            createdBy = uid ?: "local",
            createdAt = nowIso,
            updatedAt = nowIso,
            deletedAt = null,
        )
        babyProfileDao.upsert(entity)
        val c = client
        if (c != null && uid != null) {
            runCatching { c.postgrest["baby_profiles"].upsert(entity) }
        }
        return entity
    }

    suspend fun addBabyLog(
        category: String,
        babyId: String?,
        startedAtIso: String = Instant.now().toString(),
        endedAtIso: String? = null,
        amountMl: Int? = null,
        temperature: Double? = null,
        foodText: String? = null,
        diaperKind: String? = null,
        weightKg: Double? = null,
        heightCm: Double? = null,
        headCm: Double? = null,
        isNewFood: Boolean = false,
        allergyReaction: String? = null,
        photoStoragePath: String? = null,
        memo: String = "",
        syncRemote: Boolean = true,
    ): BabyLogEntity {
        val nowIso = Instant.now().toString()
        val uid = currentUserId()
        val displayAuthor = currentUserEmail()?.substringBefore('@') ?: "부모"
        val entity = BabyLogEntity(
            id = UUID.randomUUID().toString(),
            babyId = babyId,
            category = category,
            startedAt = startedAtIso,
            endedAt = endedAtIso,
            amountMl = amountMl,
            temperature = temperature,
            foodText = foodText?.trim()?.ifEmpty { null },
            diaperKind = diaperKind,
            weightKg = weightKg,
            heightCm = heightCm,
            headCm = headCm,
            isNewFood = isNewFood,
            allergyReaction = allergyReaction,
            photoStoragePath = photoStoragePath,
            memo = memo.trim(),
            recordedBy = uid ?: "local",
            recordedByName = displayAuthor,
            createdAt = nowIso,
            updatedAt = nowIso,
            deletedAt = null,
        )
        babyLogDao.upsert(entity)
        if (syncRemote) {
            pushBabyLogRemote(entity)
        }
        return entity
    }

    suspend fun pushBabyLogRemote(entity: BabyLogEntity) {
        val c = client
        val uid = currentUserId()
        if (c != null && uid != null) {
            runCatching { c.postgrest["baby_logs"].upsert(entity) }
        }
    }

    suspend fun endActiveSleep(log: BabyLogEntity, syncRemote: Boolean = true): BabyLogEntity {
        val nowIso = Instant.now().toString()
        val updated = log.copy(
            endedAt = nowIso,
            updatedAt = nowIso,
        )
        babyLogDao.upsert(updated)
        if (syncRemote) {
            pushBabyLogRemote(updated)
        }
        return updated
    }

    suspend fun softDeleteBabyLog(log: BabyLogEntity) {
        val nowIso = Instant.now().toString()
        val deleted = log.copy(
            deletedAt = nowIso,
            updatedAt = nowIso,
        )
        babyLogDao.upsert(deleted)
        val c = client
        if (c != null && currentUserId() != null) {
            runCatching { c.postgrest["baby_logs"].upsert(deleted) }
        }
    }

    suspend fun uploadBabyPhoto(
        babyId: String?,
        jpegBytes: ByteArray,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val c = client ?: error("Supabase 클라이언트가 초기화되지 않았습니다.")
            c.auth.awaitInitialization()
            val token = c.auth.currentAccessTokenOrNull() ?: error("로그인 후 사진을 업로드할 수 있습니다.")
            val folder = babyId?.takeIf { isValidUuid(it) } ?: "default"
            val storagePath = "baby-photos/$folder/${UUID.randomUUID()}.jpg"
            val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
            val uploadUrl = "$baseUrl/storage/v1/object/calendar-media/$storagePath"

            val conn = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("x-upsert", "false")
            }
            try {
                conn.outputStream.use { it.write(jpegBytes) }
                if (conn.responseCode !in 200..299) {
                    val errText = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    error("사진 업로드 실패 (${conn.responseCode}): $errText")
                }
            } finally {
                conn.disconnect()
            }
            storagePath
        }
    }

    suspend fun registerBabyMilestonesAndVaccines(
        calendarId: String,
        babyName: String,
        birthDate: LocalDate,
    ): Int {
        val cleanName = babyName.trim().ifEmpty { "우리 아기" }
        val existingEvents = dao.getActiveEventsSnapshot(limit = 500)
        val existingKeys = existingEvents.map { "${it.title}::${it.startAt.take(10)}" }.toSet()

        data class Spec(val date: LocalDate, val title: String, val rrule: String?, val color: String, val desc: String)
        val specs = listOf(
            Spec(birthDate.plusDays(49), "🎉 $cleanName 50일", null, "#EC4899", "생후 50일 기념일"),
            Spec(birthDate.plusDays(99), "🎉 $cleanName 백일 (100일)", null, "#EC4899", "생후 100일 기념일"),
            Spec(birthDate.plusDays(199), "🎉 $cleanName 200일", null, "#EC4899", "생후 200일 기념일"),
            Spec(birthDate.plusDays(299), "🎉 $cleanName 300일", null, "#EC4899", "생후 300일 기념일"),
            Spec(birthDate.plusMonths(12), "🎂 $cleanName 생일 (첫돌)", "FREQ=YEARLY", "#EC4899", "매년 반복 생일"),
            Spec(birthDate.plusMonths(1), "💉 $cleanName 1개월 예방접종 (B형간염 2차)", null, "#10B981", "국가필수 예방접종"),
            Spec(birthDate.plusMonths(2), "💉 $cleanName 2개월 예방접종 (DTaP·폴리오·폐렴구균 1차)", null, "#10B981", "국가필수 예방접종"),
            Spec(birthDate.plusMonths(4), "💉 $cleanName 4개월 예방접종 & 영유아 검진 1차", null, "#10B981", "국가필수 예방접종 및 건강검진"),
            Spec(birthDate.plusMonths(6), "💉 $cleanName 6개월 예방접종 (DTaP·B형간염 3차 등)", null, "#10B981", "국가필수 예방접종"),
            Spec(birthDate.plusMonths(9), "🩺 $cleanName 영유아 건강검진 2차", null, "#10B981", "생후 9~12개월 영유아 건강검진"),
            Spec(birthDate.plusMonths(12), "💉 $cleanName 돌(12개월) 예방접종 (MMR·수두 등)", null, "#10B981", "국가필수 예방접종"),
        )

        var added = 0
        val nowIso = Instant.now().toString()
        val uid = currentUserId() ?: "local"
        for (spec in specs) {
            val dateStr = spec.date.toString()
            if ("${spec.title}::$dateStr" in existingKeys) continue
            val entity = EventEntity(
                id = UUID.randomUUID().toString(),
                calendarId = calendarId,
                userId = uid,
                title = spec.title,
                description = spec.desc,
                startAt = "${dateStr}T00:00:00.000Z",
                endAt = "${dateStr}T23:59:59.999Z",
                isAllDay = true,
                timezone = "UTC",
                colorOverride = spec.color,
                reminderMinutes = listOf(0, 1440),
                rrule = spec.rrule,
                createdBy = uid,
                updatedBy = uid,
                createdAt = nowIso,
                updatedAt = nowIso,
            )
            upsertLocalAndPush(entity)
            added++
        }
        return added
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

    suspend fun fetchCalendarMembers(calendarId: String): List<CalendarMemberRemote> {
        val c = client ?: return emptyList()
        if (currentUserId() == null) return emptyList()
        return c.postgrest["calendar_members"].select {
            filter {
                eq("calendar_id", calendarId)
                exact("deleted_at", null)
            }
        }.decodeList()
    }

    suspend fun fetchProfilesByIds(userIds: List<String>): List<ProfileRemote> {
        val c = client ?: return emptyList()
        val distinctIds = userIds.distinct().filter { it.isNotBlank() }
        if (distinctIds.isEmpty()) return emptyList()
        return c.postgrest["profiles"].select {
            filter {
                isIn("id", distinctIds)
            }
        }.decodeList()
    }

    suspend fun fetchCalendarInvitations(calendarId: String): List<CalendarInvitationRemote> {
        val c = client ?: return emptyList()
        if (currentUserId() == null) return emptyList()
        return c.postgrest["calendar_invitations"].select {
            filter {
                eq("calendar_id", calendarId)
                exact("revoked_at", null)
            }
        }.decodeList()
    }

    suspend fun createCalendarInvitation(
        calendarId: String,
        role: String,
        invitedEmail: String? = null,
        maxUses: Int = 5,
        expiresInDays: Int = 7,
    ): Result<CalendarInvitationRemote> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        val uid = currentUserId() ?: return Result.failure(IllegalStateException("로그인이 필요합니다."))
        val cleanEmail = invitedEmail?.trim()?.lowercase()?.ifBlank { null }
        val expiresAt = Instant.now().plusSeconds(expiresInDays.toLong() * 86_400L).toString()

        return runCatching {
            c.postgrest["calendar_invitations"].insert(
                CreateInvitationPayload(
                    calendarId = calendarId,
                    invitedBy = uid,
                    invitedEmail = cleanEmail,
                    role = role,
                    maxUses = maxUses.coerceAtLeast(1),
                    expiresAt = expiresAt,
                )
            ) {
                select()
            }.decodeSingle<CalendarInvitationRemote>()
        }
    }

    suspend fun revokeCalendarInvitation(invitationId: String): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.postgrest["calendar_invitations"].update(
                buildJsonObject { put("revoked_at", Instant.now().toString()) }
            ) {
                filter { eq("id", invitationId) }
            }
            Unit
        }
    }

    suspend fun updateCalendarMemberRole(memberId: String, role: String): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.postgrest["calendar_members"].update(
                buildJsonObject { put("role", role) }
            ) {
                filter { eq("id", memberId) }
            }
            Unit
        }
    }

    suspend fun removeCalendarMember(memberId: String): Result<Unit> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        return runCatching {
            c.postgrest["calendar_members"].update(
                buildJsonObject { put("deleted_at", Instant.now().toString()) }
            ) {
                filter { eq("id", memberId) }
            }
            Unit
        }
    }

    suspend fun listMyPendingInvitations(): List<PendingInvitationRemote> {
        val c = client ?: return emptyList()
        if (currentUserId() == null) return emptyList()
        return runCatching {
            c.postgrest.rpc("list_my_pending_invitations").decodeList<PendingInvitationRemote>()
        }.getOrDefault(emptyList())
    }

    suspend fun shareEventToUsers(eventId: String, targetUserIds: List<String>): Result<Int> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        val uid = currentUserId() ?: return Result.failure(IllegalStateException("로그인이 필요합니다."))
        val cleanIds = targetUserIds.distinct().filter { it.isNotBlank() && it != uid }
        if (cleanIds.isEmpty()) {
            return Result.failure(IllegalArgumentException("공유할 사람을 선택해 주세요."))
        }
        return runCatching {
            c.auth.awaitInitialization()
            val localEvent = dao.getById(eventId)
            if (localEvent != null) {
                runCatching { c.postgrest["events"].upsert(localEvent) }
            }
            c.postgrest.rpc(
                "share_event_to_users",
                buildJsonObject {
                    put("p_event_id", eventId)
                    put("p_target_user_ids", JsonArray(cleanIds.map { JsonPrimitive(it) }))
                }
            ).decodeAs<Int>()
        }
    }

    suspend fun listRegisteredUsers(): List<ProfileRemote> {
        val c = client ?: return emptyList()
        if (currentUserId() == null) return emptyList()
        return runCatching {
            c.postgrest.rpc("list_registered_users").decodeList<ProfileRemote>()
        }.getOrDefault(emptyList())
    }

    suspend fun addCalendarMemberDirect(
        calendarId: String,
        targetUserId: String,
        role: String,
    ): Result<String> {
        val c = client ?: return Result.failure(IllegalStateException("Supabase 환경 변수가 설정되지 않았습니다."))
        if (currentUserId() == null) return Result.failure(IllegalStateException("로그인이 필요합니다."))
        return runCatching {
            c.postgrest.rpc(
                "add_calendar_member_direct",
                buildJsonObject {
                    put("p_calendar_id", calendarId)
                    put("p_target_user_id", targetUserId)
                    put("p_role", role)
                }
            ).decodeAs<String>()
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

    private fun isSafeStoragePath(path: String): Boolean {
        if (path.isBlank() || path.contains("..") || path.contains('?') || path.contains('#')) return false
        val segments = path.split('/')
        return segments.size == 3 && segments.all { it.isNotBlank() && !it.startsWith('.') }
    }

    private fun isValidUuid(value: String): Boolean =
        Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
            .matches(value.trim())

    suspend fun fetchEventAttachments(eventId: String): List<EventAttachmentRemote> = withContext(Dispatchers.IO) {
        val c = client ?: return@withContext emptyList()
        c.auth.awaitInitialization()
        if (currentUserId() == null) return@withContext emptyList()
        runCatching {
            val rows = c.postgrest.from("event_attachments").select {
                filter {
                    eq("event_id", eventId)
                }
            }.decodeList<EventAttachmentRemote>()
            val now = Instant.now()
            rows.filter { att ->
                att.deletedAt == null && (att.expiresAt == null || runCatching {
                    Instant.parse(att.expiresAt).isAfter(now)
                }.getOrDefault(true))
            }.sortedBy { it.createdAt }
        }.getOrDefault(emptyList())
    }

    suspend fun downloadAttachmentBytes(storagePath: String): ByteArray? = withContext(Dispatchers.IO) {
        val c = client ?: return@withContext null
        c.auth.awaitInitialization()
        val token = c.auth.currentAccessTokenOrNull() ?: return@withContext null
        if (!isSafeStoragePath(storagePath)) return@withContext null
        val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
        if (baseUrl.isBlank()) return@withContext null

        runCatching {
            val conn = (URL("$baseUrl/storage/v1/object/authenticated/calendar-media/$storagePath")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
            }
            try {
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.readBytes()
                    if (bytes.size <= 15 * 1024 * 1024) bytes else null
                } else {
                    null
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    suspend fun uploadPhotoAttachment(
        calendarId: String,
        eventId: String,
        jpegBytes: ByteArray,
        title: String,
        retentionDays: Int = 90,
    ): Result<EventAttachmentRemote> = withContext(Dispatchers.IO) {
        runCatching {
            val c = client ?: error("Supabase 클라이언트가 초기화되지 않았습니다.")
            c.auth.awaitInitialization()
            val uid = currentUserId() ?: error("로그인 후 사진을 첨부할 수 있습니다.")
            val token = c.auth.currentAccessTokenOrNull() ?: error("인증 토큰을 확인할 수 없습니다.")
            require(isValidUuid(calendarId) && isValidUuid(eventId)) {
                "로컬 전용 일정이나 잘못된 ID에는 사진을 업로드할 수 없습니다."
            }

            val attachmentId = UUID.randomUUID().toString()
            val storagePath = "${calendarId.trim()}/${eventId.trim()}/$attachmentId.jpg"
            val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
            val uploadUrl = "$baseUrl/storage/v1/object/calendar-media/$storagePath"

            val conn = (URL(uploadUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
                setRequestProperty("Content-Type", "image/jpeg")
                setRequestProperty("x-upsert", "false")
            }
            try {
                conn.outputStream.use { it.write(jpegBytes) }
                if (conn.responseCode !in 200..299) {
                    val errText = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                    error("사진 업로드 실패 (${conn.responseCode}): $errText")
                }
            } finally {
                conn.disconnect()
            }

            val expiresAt = if (retentionDays > 0) {
                Instant.now().plusSeconds(retentionDays.toLong() * 86_400L).toString()
            } else {
                null
            }
            val payload = EventAttachmentInsertPayload(
                id = attachmentId,
                eventId = eventId,
                calendarId = calendarId,
                uploadedBy = uid,
                kind = "photo",
                storagePath = storagePath,
                externalUrl = null,
                title = title.ifBlank { "사진" },
                mimeType = "image/jpeg",
                fileSizeBytes = jpegBytes.size.toLong(),
                expiresAt = expiresAt,
                deletedAt = null,
            )

            try {
                c.postgrest.from("event_attachments").insert(payload) {
                    select()
                }.decodeSingle<EventAttachmentRemote>()
            } catch (e: Throwable) {
                deleteStorageObjectSilent(baseUrl, token, storagePath)
                throw e
            }
        }
    }

    suspend fun deleteAttachment(attachment: EventAttachmentRemote): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val c = client ?: error("Supabase 클라이언트가 초기화되지 않았습니다.")
            c.auth.awaitInitialization()
            val token = c.auth.currentAccessTokenOrNull()
            val nowIso = Instant.now().toString()
            c.postgrest.from("event_attachments").update({
                set("deleted_at", nowIso)
            }) {
                filter {
                    eq("id", attachment.id)
                }
            }
            val path = attachment.storagePath
            val baseUrl = BuildConfig.SUPABASE_URL.trimEnd('/')
            if (attachment.kind == "photo" && !path.isNullOrBlank() && token != null && isSafeStoragePath(path)) {
                deleteStorageObjectSilent(baseUrl, token, path)
            }
        }
    }

    private fun deleteStorageObjectSilent(baseUrl: String, token: String, storagePath: String) {
        runCatching {
            val conn = (URL("$baseUrl/storage/v1/object/calendar-media/$storagePath")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
            }
            try {
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }

    companion object {
        @Volatile
        private var cachedClient: SupabaseClient? = null

        fun formatAuthError(throwable: Throwable): String {
            val raw = throwable.message?.trim().orEmpty()
            val lower = raw.lowercase()
            return when {
                lower.contains("unsupported provider") || lower.contains("provider is not enabled") ->
                    "Supabase 대시보드에서 Google 로그인이 아직 활성화되지 않았습니다. 지금은 이메일 회원가입/로그인을 이용해 주세요."
                lower.contains("invalid login credentials") || lower.contains("invalid_credentials") ->
                    "이메일 또는 비밀번호가 올바르지 않습니다. 계정이 없다면 '회원가입'을 먼저 눌러 주세요."
                lower.contains("email not confirmed") ->
                    "이메일 인증이 완료되지 않았습니다. 메일함의 인증 링크를 클릭한 뒤 다시 로그인해 주세요."
                lower.contains("user already registered") || lower.contains("already been registered") ->
                    "이미 가입된 이메일입니다. '로그인' 버튼을 눌러 주세요."
                lower.contains("password should be at least") || lower.contains("weak_password") ->
                    "비밀번호는 6자 이상 입력해 주세요."
                lower.contains("unable to validate email") || lower.contains("invalid format") ->
                    "올바른 이메일 주소 형식으로 입력해 주세요."
                lower.contains("unknownhost") || lower.contains("failed to connect") ||
                    lower.contains("timeout") || lower.contains("connect") ->
                    "네트워크 연결을 확인한 뒤 다시 시도해 주세요."
                raw.isNotBlank() -> {
                    val sanitized = raw
                        .lineSequence()
                        .firstOrNull()
                        ?.replace(Regex("https?://\\S+"), "[server]")
                        ?.trim()
                        .orEmpty()
                    if (sanitized.isNotBlank()) sanitized else "인증 요청 중 오류가 발생했습니다."
                }
                else -> "인증 요청 중 오류가 발생했습니다."
            }
        }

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
