package com.calwidget.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "calendars")
data class CalendarEntity(
    @PrimaryKey val id: String,
    @SerialName("user_id") val userId: String,
    val name: String,
    val color: String = "#4F8EF7",
    val kind: String = "personal",
    @SerialName("is_default") val isDefault: Boolean = false,
    @SerialName("is_visible") val isVisible: Boolean = true,
    @SerialName("sort_order") val sortOrder: Int = 0,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)
