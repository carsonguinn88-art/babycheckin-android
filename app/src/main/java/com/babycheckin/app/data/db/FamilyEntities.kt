package com.babycheckin.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "spaces")
data class SpaceEntity(
    @PrimaryKey
    val id: String,
    val kind: String,
    val name: String,
    val ownerMemberId: Int? = null,
    val createdAtMillis: Long = 0L,
)

@Entity(
    tableName = "categories",
    indices = [
        Index(value = ["spaceId", "type", "sort"]),
    ],
)
data class CategoryEntity(
    @PrimaryKey
    val uuid: String,
    val serverId: Int? = null,
    val spaceId: String,
    val name: String,
    val type: String,
    val sort: Int = 0,
    val archived: Boolean = false,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val deletedAtMillis: Long? = null,
    val version: Int = 1,
    val serverSeq: Long = 0L,
)

@Entity(tableName = "channels")
data class ChannelEntity(
    @PrimaryKey
    val id: Int,
    val code: String,
    val name: String,
    val inStats: Boolean = true,
    val isDefault: Boolean = false,
    val sort: Int = 0,
)

@Entity(
    tableName = "txns",
    indices = [
        Index(value = ["spaceId", "occurredAtMillis"]),
    ],
)
data class TxnEntity(
    @PrimaryKey
    val uuid: String,
    val serverId: Int? = null,
    val spaceId: String,
    val memberId: Int = 0,
    val memberName: String = "",
    val type: String,
    val amountCents: Long,
    val categoryUuid: String = "",
    val categoryServerId: Int? = null,
    val categoryName: String = "",
    val channelId: Int = 1,
    val channelCode: String = "wechat",
    val channelName: String = "微信",
    val channelInStats: Boolean = true,
    val occurredAtMillis: Long,
    val note: String = "",
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
    val deletedAtMillis: Long? = null,
    val version: Int = 1,
    val serverSeq: Long = 0L,
    val hasConflict: Boolean = false,
    val conflictNote: String = "",
)

@Entity(tableName = "pending_ops")
data class PendingOpEntity(
    @PrimaryKey
    val clientOpId: String,
    val spaceId: String,
    val entityType: String,
    val entityUuid: String,
    val op: String,
    val baseVersion: Int = 0,
    val payloadJson: String,
    val createdAtMillis: Long,
    val retryCount: Int = 0,
    val lastError: String = "",
)

@Entity(tableName = "sync_cursors")
data class SyncCursorEntity(
    @PrimaryKey
    val spaceId: String,
    val lastSeq: Long = 0L,
    val updatedAtMillis: Long = 0L,
)
