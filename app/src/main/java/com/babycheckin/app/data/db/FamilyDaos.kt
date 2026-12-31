package com.babycheckin.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SpaceDao {
    @Query("SELECT * FROM spaces ORDER BY createdAtMillis ASC, id ASC")
    fun observeAll(): Flow<List<SpaceEntity>>

    @Query("SELECT * FROM spaces ORDER BY createdAtMillis ASC, id ASC")
    suspend fun getAll(): List<SpaceEntity>

    @Query("SELECT * FROM spaces WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SpaceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: SpaceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<SpaceEntity>)
}

@Dao
interface CategoryDao {
    @Query(
        "SELECT * FROM categories " +
            "WHERE spaceId = :spaceId AND deletedAtMillis IS NULL AND archived = 0 " +
            "ORDER BY sort ASC, name ASC",
    )
    fun observeBySpace(spaceId: String): Flow<List<CategoryEntity>>

    @Query(
        "SELECT * FROM categories " +
            "WHERE spaceId = :spaceId AND deletedAtMillis IS NULL " +
            "ORDER BY sort ASC, name ASC",
    )
    suspend fun getBySpace(spaceId: String): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE serverId = :serverId LIMIT 1")
    suspend fun getByServerId(serverId: Int): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CategoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CategoryEntity>)

    @Query("DELETE FROM categories WHERE uuid = :uuid")
    suspend fun deleteByUuid(uuid: String)

    @Query(
        "UPDATE categories SET deletedAtMillis = :deletedAtMillis, updatedAtMillis = :updatedAtMillis " +
            "WHERE uuid = :uuid",
    )
    suspend fun softDelete(uuid: String, deletedAtMillis: Long, updatedAtMillis: Long)
}

@Dao
interface ChannelDao {
    @Query("SELECT * FROM channels ORDER BY sort ASC, id ASC")
    fun observeAll(): Flow<List<ChannelEntity>>

    @Query("SELECT * FROM channels ORDER BY sort ASC, id ASC")
    suspend fun getAll(): List<ChannelEntity>

    @Query("SELECT * FROM channels WHERE id = :id LIMIT 1")
    suspend fun getById(id: Int): ChannelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ChannelEntity>)
}

@Dao
interface TxnDao {
    @Query(
        "SELECT * FROM txns " +
            "WHERE spaceId = :spaceId AND deletedAtMillis IS NULL " +
            "AND occurredAtMillis >= :startMillis AND occurredAtMillis < :endMillis " +
            "ORDER BY occurredAtMillis DESC, createdAtMillis DESC",
    )
    fun observeBySpaceAndRange(
        spaceId: String,
        startMillis: Long,
        endMillis: Long,
    ): Flow<List<TxnEntity>>

    @Query("SELECT * FROM txns WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): TxnEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: TxnEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<TxnEntity>)

    @Query(
        "UPDATE txns SET deletedAtMillis = :deletedAtMillis, updatedAtMillis = :updatedAtMillis " +
            "WHERE uuid = :uuid",
    )
    suspend fun softDelete(uuid: String, deletedAtMillis: Long, updatedAtMillis: Long)

    @Query("UPDATE txns SET hasConflict = :hasConflict, conflictNote = :conflictNote WHERE uuid = :uuid")
    suspend fun markConflict(uuid: String, hasConflict: Boolean, conflictNote: String)

    @Query(
        "UPDATE txns SET categoryUuid = :newUuid, categoryServerId = :newServerId, " +
            "categoryName = :newName WHERE categoryUuid = :oldUuid",
    )
    suspend fun remapCategoryTxn(
        oldUuid: String,
        newUuid: String,
        newServerId: Int?,
        newName: String,
    )
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM pending_ops ORDER BY createdAtMillis ASC LIMIT :limit")
    suspend fun getPendingOps(limit: Int = 50): List<PendingOpEntity>

    @Query("SELECT COUNT(*) FROM pending_ops")
    fun observePendingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueOp(op: PendingOpEntity)

    @Query("DELETE FROM pending_ops WHERE clientOpId = :clientOpId")
    suspend fun deleteOp(clientOpId: String)

    @Query(
        "UPDATE pending_ops SET retryCount = retryCount + 1, lastError = :lastError " +
            "WHERE clientOpId = :clientOpId",
    )
    suspend fun recordOpError(clientOpId: String, lastError: String)

    @Query("SELECT * FROM sync_cursors WHERE spaceId = :spaceId LIMIT 1")
    suspend fun getCursor(spaceId: String): SyncCursorEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCursor(cursor: SyncCursorEntity)
}
