package com.calwidget.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "calendar_day_highlights")
data class DayHighlightEntity(
    @PrimaryKey val id: String,
    @SerialName("calendar_id") val calendarId: String,
    @SerialName("date_key") val dateKey: String,
    @SerialName("bg_color") val bgColor: String,
    @SerialName("updated_by") val updatedBy: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)
