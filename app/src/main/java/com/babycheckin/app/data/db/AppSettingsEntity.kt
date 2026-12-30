package com.babycheckin.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    val childName: String = "宝宝",
    val childEmoji: String = "🧒",
    val schoolName: String = "学校",
    val schoolLat: Double? = null,
    val schoolLng: Double? = null,
    val fenceRadiusM: Int = 200,
    val dwellSeconds: Int = 120,
    val minAccuracyM: Int = 100,
    val lateThreshold: String = "08:00",
    val arriveStart: String = "07:00",
    val arriveEnd: String = "09:45",
    val leaveStart: String = "16:00",
    val leaveEnd: String = "20:00",
    val autoArriveEnabled: Boolean = true,
    val autoLeaveEnabled: Boolean = true,
    val serverUrl: String = "",
    val authToken: String = "",
    val memberId: Int = 0,
    val memberName: String = "",
    val activeSpaceId: String = "family",
    val lastSyncAtMillis: Long = 0L,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
