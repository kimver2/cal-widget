package com.calwidget.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "events")
data class EventEntity(
    @PrimaryKey val id: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("user_id") val userId: String,
    val title: String,
    val description: String = "",
    val location: String? = null,
    @SerialName("location_address") val locationAddress: String? = null,
    @SerialName("location_lat") val locationLat: Double? = null,
    @SerialName("location_lng") val locationLng: Double? = null,
    @SerialName("location_url") val locationUrl: String? = null,
    @SerialName("start_at") val startAt: String,
    @SerialName("end_at") val endAt: String,
    @SerialName("is_all_day") val isAllDay: Boolean = true,
    val timezone: String = "UTC",
    @SerialName("color_override") val colorOverride: String? = null,
    @SerialName("is_completed") val isCompleted: Boolean = false,
    @SerialName("reminder_minutes") val reminderMinutes: List<Int> = emptyList(),
    @SerialName("is_lunar") val isLunar: Boolean = false,
    val rrule: String? = null,
    val exdates: List<String> = emptyList(),
    @SerialName("recurrence_id") val recurrenceId: String? = null,
    @SerialName("original_start_at") val originalStartAt: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("updated_by") val updatedBy: String? = null,
    val version: Int = 1,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)
