package com.calwidget.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "baby_logs")
data class BabyLogEntity(
    @PrimaryKey val id: String,
    @SerialName("baby_id") val babyId: String? = null,
    val category: String, // feed | food | sleep | diaper | temp | medicine | memo | bath | growth | photo
    @SerialName("started_at") val startedAt: String,
    @SerialName("ended_at") val endedAt: String? = null,
    @SerialName("amount_ml") val amountMl: Int? = null,
    val temperature: Double? = null,
    @SerialName("food_text") val foodText: String? = null,
    @SerialName("diaper_kind") val diaperKind: String? = null,
    @SerialName("weight_kg") val weightKg: Double? = null,
    @SerialName("height_cm") val heightCm: Double? = null,
    @SerialName("head_cm") val headCm: Double? = null,
    @SerialName("is_new_food") val isNewFood: Boolean = false,
    @SerialName("allergy_reaction") val allergyReaction: String? = null,
    @SerialName("photo_storage_path") val photoStoragePath: String? = null,
    val memo: String = "",
    @SerialName("recorded_by") val recordedBy: String = "local",
    @SerialName("recorded_by_name") val recordedByName: String = "",
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("deleted_at") val deletedAt: String? = null,
)
