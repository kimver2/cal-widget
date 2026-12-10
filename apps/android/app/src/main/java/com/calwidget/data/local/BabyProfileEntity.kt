package com.calwidget.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "baby_profiles")
data class BabyProfileEntity(
    @PrimaryKey val id: String,
    val name: String = "신유하",
    @SerialName("birth_date") val birthDate: String,
    val gender: String = "female",
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)
