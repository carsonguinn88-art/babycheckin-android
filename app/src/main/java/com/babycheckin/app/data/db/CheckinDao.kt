package com.babycheckin.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CheckinDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: CheckinEntity): Long

    @Query("SELECT * FROM checkins WHERE localDate = :localDate AND kind = :kind LIMIT 1")
    suspend fun getByDateAndKind(localDate: String, kind: String): CheckinEntity?

    @Query("SELECT * FROM checkins WHERE localDate = :localDate ORDER BY occurredAtMillis ASC")
    suspend fun getByDate(localDate: String): List<CheckinEntity>

    @Query("SELECT * FROM checkins WHERE localDate = :localDate ORDER BY occurredAtMillis ASC")
    fun observeByDate(localDate: String): Flow<List<CheckinEntity>>

    @Query("SELECT * FROM checkins WHERE localDate LIKE :monthPrefix ORDER BY localDate ASC, occurredAtMillis ASC")
    suspend fun getByMonthPrefix(monthPrefix: String): List<CheckinEntity>

    @Query("SELECT * FROM checkins WHERE localDate LIKE :monthPrefix ORDER BY localDate ASC, occurredAtMillis ASC")
    fun observeByMonthPrefix(monthPrefix: String): Flow<List<CheckinEntity>>

    @Query("SELECT * FROM checkins ORDER BY localDate ASC, occurredAtMillis ASC")
    suspend fun getAll(): List<CheckinEntity>

    @Query("SELECT * FROM checkins ORDER BY localDate DESC, occurredAtMillis DESC LIMIT :limit")
    suspend fun listRecent(limit: Int = 100): List<CheckinEntity>

    @Update
    suspend fun update(entity: CheckinEntity): Int

    @Query("DELETE FROM checkins WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Transaction
    suspend fun insertIdempotent(entity: CheckinEntity): Pair<CheckinEntity, Boolean> {
        val rowId = insertIgnore(entity)
        val saved = getByDateAndKind(entity.localDate, entity.kind)
            ?: error("Checkin row missing after insertIgnore for ${entity.localDate}/${entity.kind}")
        return saved to (rowId != -1L)
    }

    @Transaction
    suspend fun importBatchIgnore(entities: List<CheckinEntity>): Pair<Int, Int> {
        var inserted = 0
        var skipped = 0
        for (entity in entities) {
            val rowId = insertIgnore(entity.copy(id = 0L))
            if (rowId != -1L) {
                inserted++
            } else {
                skipped++
            }
        }
        return inserted to skipped
    }
}
