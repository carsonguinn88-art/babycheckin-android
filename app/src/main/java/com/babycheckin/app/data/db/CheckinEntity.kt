package com.babycheckin.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "checkins",
    indices = [
        Index(value = ["localDate", "kind"], unique = true),
        Index(value = ["localDate"]),
    ],
)
data class CheckinEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val kind: String, // "arrive" | "leave"
    val localDate: String, // YYYY-MM-DD
    val occurredAtMillis: Long, // UTC epoch millis
    val localTime: String, // HH:mm
    val lat: Double? = null,
    val lng: Double? = null,
    val accuracy: Float? = null,
    val source: String = SOURCE_AUTO, // "auto" | "manual"
    val note: String? = null,
    val createdAtMillis: Long,
    val uuid: String = "",
    val spaceId: String = "family",
    val version: Int = 1,
    val deletedAtMillis: Long? = null,
    val serverSeq: Long = 0L,
) {
    companion object {
        const val KIND_ARRIVE = "arrive"
        const val KIND_LEAVE = "leave"
        const val SOURCE_AUTO = "auto"
        const val SOURCE_MANUAL = "manual"
    }
}
