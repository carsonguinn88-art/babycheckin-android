package com.babycheckin.app.data.repository

import com.babycheckin.app.data.db.AppSettingsDao
import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinDao
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.domain.CheckinStore
import com.babycheckin.app.export.BackupMergeTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class CheckinRepository(
    private val settingsDao: AppSettingsDao,
    private val checkinDao: CheckinDao,
) : CheckinStore, BackupMergeTarget {

    fun observeSettings(): Flow<AppSettingsEntity> =
        settingsDao.observe().map { it ?: AppSettingsEntity() }

    suspend fun getOrCreateSettings(): AppSettingsEntity {
        val existing = settingsDao.get()
        if (existing != null) return existing
        val defaults = AppSettingsEntity()
        settingsDao.insertIgnore(defaults)
        return settingsDao.get() ?: defaults
    }

    override suspend fun saveSettings(settings: AppSettingsEntity) {
        settingsDao.upsert(settings.copy(id = AppSettingsEntity.SINGLETON_ID))
    }

    override suspend fun insertIdempotent(entity: CheckinEntity): Pair<CheckinEntity, Boolean> {
        return checkinDao.insertIdempotent(entity)
    }

    override suspend fun getByDate(localDate: String): List<CheckinEntity> {
        return checkinDao.getByDate(localDate)
    }

    fun observeByDate(localDate: String): Flow<List<CheckinEntity>> {
        return checkinDao.observeByDate(localDate)
    }

    suspend fun getByMonth(monthPrefix: String): List<CheckinEntity> {
        return checkinDao.getByMonthPrefix("$monthPrefix%")
    }

    fun observeByMonth(monthPrefix: String): Flow<List<CheckinEntity>> {
        return checkinDao.observeByMonthPrefix("$monthPrefix%")
    }

    suspend fun getAllCheckins(): List<CheckinEntity> {
        return checkinDao.getAll()
    }

    override suspend fun importCheckinsIdempotent(entities: List<CheckinEntity>): Pair<Int, Int> {
        return checkinDao.importBatchIgnore(entities)
    }

    suspend fun updateCheckin(entity: CheckinEntity): Int {
        return checkinDao.update(entity)
    }

    suspend fun deleteCheckin(id: Long): Int {
        return checkinDao.deleteById(id)
    }
}
