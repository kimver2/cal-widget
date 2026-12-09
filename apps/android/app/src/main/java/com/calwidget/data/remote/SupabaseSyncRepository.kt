package com.calwidget.data.remote

import android.content.Context
import com.calwidget.BuildConfig
import com.calwidget.data.local.CalDatabase
import com.calwidget.data.local.EventEntity
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.Realtime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class DeviceTokenPayload(
    @SerialName("user_id") val userId: String,
    val platform: String = "android",
    @SerialName("fcm_token") val fcmToken: String,
    @SerialName("device_name") val deviceName: String? = null,
)

class SupabaseSyncRepository(private val context: Context) {
    private val dao = CalDatabase.getInstance(context).eventDao()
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

    suspend fun signInWithGoogle() {
        client?.auth?.signInWith(Google)
    }

    suspend fun registerFcmToken(fcmToken: String, deviceName: String?) {
        val c = client ?: return
        val uid = currentUserId() ?: return
        c.postgrest["device_tokens"].upsert(
            DeviceTokenPayload(userId = uid, fcmToken = fcmToken, deviceName = deviceName)
        )
    }

    fun getOrCreateLocalCalendarId(): String {
        val existing = prefs.getString("local_calendar_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = java.util.UUID.randomUUID().toString()
        prefs.edit().putString("local_calendar_id", created).apply()
        return created
    }

    suspend fun syncDelta() {
        val c = client ?: return
        c.auth.awaitInitialization()
        if (currentUserId() == null) return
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
}
