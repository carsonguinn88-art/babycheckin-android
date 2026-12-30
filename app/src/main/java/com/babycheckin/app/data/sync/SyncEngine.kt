package com.babycheckin.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.babycheckin.app.data.db.AppDatabase
import com.babycheckin.app.data.db.CategoryEntity
import com.babycheckin.app.data.db.PendingOpEntity
import com.babycheckin.app.data.db.SyncCursorEntity
import com.babycheckin.app.data.db.TxnEntity
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

object UuidV7 {
    private val random = SecureRandom()

    fun generate(nowMillis: Long = System.currentTimeMillis()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)

        // 48-bit big-endian Unix timestamp in milliseconds
        bytes[0] = ((nowMillis ushr 40) and 0xFF).toByte()
        bytes[1] = ((nowMillis ushr 32) and 0xFF).toByte()
        bytes[2] = ((nowMillis ushr 24) and 0xFF).toByte()
        bytes[3] = ((nowMillis ushr 16) and 0xFF).toByte()
        bytes[4] = ((nowMillis ushr 8) and 0xFF).toByte()
        bytes[5] = (nowMillis and 0xFF).toByte()

        // Version 7 (0111)
        bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x70).toByte()
        // Variant RFC 4122 (10xx)
        bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte()

        val hex = CharArray(36)
        val digits = "0123456789abcdef"
        var out = 0
        for (i in 0 until 16) {
            if (i == 4 || i == 6 || i == 8 || i == 10) {
                hex[out++] = '-'
            }
            val v = bytes[i].toInt() and 0xFF
            hex[out++] = digits[v ushr 4]
            hex[out++] = digits[v and 0x0F]
        }
        return String(hex)
    }
}

object SyncMergeLogic {
    fun resolveConflictTxn(
        serverLatest: TxnEntity,
        conflictNote: String = "服务端已更新，已保留最新记录",
    ): TxnEntity = serverLatest.copy(
        hasConflict = true,
        conflictNote = conflictNote,
    )

    fun mergePulledTxn(
        local: TxnEntity?,
        incoming: TxnEntity,
    ): TxnEntity {
        // Server tombstone (deletedAtMillis != null) always overrides local alive state
        if (incoming.deletedAtMillis != null) {
            return incoming.copy(
                hasConflict = local?.hasConflict ?: false,
                conflictNote = local?.conflictNote.orEmpty(),
            )
        }
        return incoming.copy(
            hasConflict = local?.hasConflict ?: false,
            conflictNote = local?.conflictNote.orEmpty(),
        )
    }
}

sealed interface SyncResult {
    data object NotConfigured : SyncResult
    data class Success(val pushedCount: Int, val pulledCount: Int, val latestSeq: Long) : SyncResult
    data class Failure(val error: String) : SyncResult
}

class SyncEngine(
    private val db: AppDatabase,
    private val api: SyncApiClient = SyncApiClient(),
) {
    suspend fun syncNow(spaceId: String): SyncResult {
        val settings = db.appSettingsDao().get()
        val serverUrl = settings?.serverUrl?.trim().orEmpty()
        val token = settings?.authToken?.trim().orEmpty()
        if (serverUrl.isEmpty() || token.isEmpty()) {
            return SyncResult.NotConfigured
        }

        return try {
            val pushedCount = pushPendingOps(serverUrl, token)
            val (pulledCount, latestSeq) = pullIncremental(serverUrl, token, spaceId)
            val now = System.currentTimeMillis()
            db.syncDao().upsertCursor(
                SyncCursorEntity(
                    spaceId = spaceId,
                    lastSeq = latestSeq,
                    updatedAtMillis = now,
                ),
            )
            if (settings != null) {
                db.appSettingsDao().upsert(settings.copy(lastSyncAtMillis = now))
            }
            SyncResult.Success(
                pushedCount = pushedCount,
                pulledCount = pulledCount,
                latestSeq = latestSeq,
            )
        } catch (e: Exception) {
            SyncResult.Failure(e.message ?: "Sync failed")
        }
    }

    suspend fun enqueueLocalTxnUpsert(txn: TxnEntity, isNew: Boolean) {
        db.txnDao().upsert(txn)
        val payload = JSONObject().apply {
            put("uuid", txn.uuid)
            put("spaceId", txn.spaceId)
            put("memberId", txn.memberId)
            put("memberName", txn.memberName)
            put("type", txn.type)
            put("amountCents", txn.amountCents)
            put("categoryUuid", txn.categoryUuid)
            put("categoryServerId", txn.categoryServerId ?: JSONObject.NULL)
            put("categoryName", txn.categoryName)
            put("channelId", txn.channelId)
            put("channelCode", txn.channelCode)
            put("channelName", txn.channelName)
            put("channelInStats", txn.channelInStats)
            put("occurredAtMillis", txn.occurredAtMillis)
            put("note", txn.note)
            put("createdAtMillis", txn.createdAtMillis)
            put("updatedAtMillis", txn.updatedAtMillis)
            put("version", txn.version)
        }
        db.syncDao().enqueueOp(
            PendingOpEntity(
                clientOpId = UuidV7.generate(),
                spaceId = txn.spaceId,
                entityType = "txn",
                entityUuid = txn.uuid,
                op = if (isNew) "create" else "update",
                baseVersion = txn.version,
                payloadJson = payload.toString(),
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun enqueueLocalTxnDelete(
        txn: TxnEntity,
        deletedAtMillis: Long = System.currentTimeMillis(),
    ) {
        db.txnDao().softDelete(
            uuid = txn.uuid,
            deletedAtMillis = deletedAtMillis,
            updatedAtMillis = deletedAtMillis,
        )
        val payload = JSONObject().apply {
            put("uuid", txn.uuid)
            put("spaceId", txn.spaceId)
            put("deletedAtMillis", deletedAtMillis)
            put("updatedAtMillis", deletedAtMillis)
            put("version", txn.version)
        }
        db.syncDao().enqueueOp(
            PendingOpEntity(
                clientOpId = UuidV7.generate(),
                spaceId = txn.spaceId,
                entityType = "txn",
                entityUuid = txn.uuid,
                op = "delete",
                baseVersion = txn.version,
                payloadJson = payload.toString(),
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private suspend fun pushPendingOps(serverUrl: String, token: String): Int {
        var totalHandled = 0
        while (true) {
            val ops = db.syncDao().getPendingOps(limit = 50)
            if (ops.isEmpty()) break

            val opsArray = JSONArray()
            for (op in ops) {
                opsArray.put(
                    JSONObject().apply {
                        put("clientOpId", op.clientOpId)
                        put("spaceId", op.spaceId)
                        put("entityType", op.entityType)
                        put("entityUuid", op.entityUuid)
                        put("op", op.op)
                        put("baseVersion", op.baseVersion)
                        put("payload", JSONObject(op.payloadJson))
                    },
                )
            }

            val results = api.pushOps(serverUrl, token, opsArray)
            val opById = ops.associateBy { it.clientOpId }
            var batchProgressed = false

            for (res in results) {
                val op = opById[res.clientOpId] ?: continue
                when (res.status) {
                    "applied", "duplicate" -> {
                        db.syncDao().deleteOp(res.clientOpId)
                        totalHandled++
                        batchProgressed = true
                    }
                    "conflict" -> {
                        val conflictNote = res.error.ifBlank { "服务端已更新，已保留最新记录" }
                        val serverTxn = res.serverTxn?.toEntity()
                        if (serverTxn != null) {
                            db.txnDao().upsert(SyncMergeLogic.resolveConflictTxn(serverTxn, conflictNote))
                        }
                        db.txnDao().markConflict(op.entityUuid, true, conflictNote)
                        db.syncDao().deleteOp(res.clientOpId)
                        totalHandled++
                        batchProgressed = true
                    }
                    else -> {
                        db.syncDao().recordOpError(res.clientOpId, res.error.ifBlank { res.status })
                    }
                }
            }

            if (!batchProgressed) break
        }
        return totalHandled
    }

    private suspend fun pullIncremental(
        serverUrl: String,
        token: String,
        spaceId: String,
    ): Pair<Int, Long> {
        var sinceSeq = db.syncDao().getCursor(spaceId)?.lastSeq ?: 0L
        var pulledCount = 0
        var resyncAttempted = false

        while (true) {
            val page = api.pullChanges(serverUrl, token, spaceId, sinceSeq, limit = 100)
            if (page.resyncRequired) {
                if (resyncAttempted) break
                resyncAttempted = true
                sinceSeq = 0L
                continue
            }

            for (change in page.changes) {
                when (change.entityType) {
                    "category" -> {
                        val cat = change.category?.toEntity() ?: continue
                        db.categoryDao().upsert(cat)
                        pulledCount++
                    }
                    else -> {
                        val incoming = change.txn?.toEntity() ?: continue
                        val local = db.txnDao().getByUuid(incoming.uuid)
                        db.txnDao().upsert(SyncMergeLogic.mergePulledTxn(local, incoming))
                        pulledCount++
                    }
                }
            }

            sinceSeq = page.latestSeq
            if (!page.hasMore) break
        }

        return pulledCount to sinceSeq
    }

    private fun TxnDto.toEntity(): TxnEntity = TxnEntity(
        uuid = uuid,
        serverId = serverId,
        spaceId = spaceId,
        memberId = memberId,
        memberName = memberName,
        type = type,
        amountCents = amountCents,
        categoryUuid = categoryUuid,
        categoryServerId = categoryServerId,
        categoryName = categoryName,
        channelId = channelId,
        channelCode = channelCode,
        channelName = channelName,
        channelInStats = channelInStats,
        occurredAtMillis = occurredAtMillis,
        note = note,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis,
        deletedAtMillis = deletedAtMillis,
        version = version,
        serverSeq = serverSeq,
        hasConflict = false,
        conflictNote = "",
    )

    private fun CategoryDto.toEntity(): CategoryEntity = CategoryEntity(
        uuid = uuid,
        serverId = serverId,
        spaceId = spaceId,
        name = name,
        type = type,
        sort = sort,
        archived = archived,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis,
        deletedAtMillis = deletedAtMillis,
        version = version,
        serverSeq = serverSeq,
    )
}

class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val db = AppDatabase.getInstance(applicationContext)
        val settings = db.appSettingsDao().get()
        val spaceId = settings?.activeSpaceId?.ifBlank { "family" } ?: "family"
        return when (SyncEngine(db).syncNow(spaceId)) {
            is SyncResult.Success, SyncResult.NotConfigured -> Result.success()
            is SyncResult.Failure -> Result.retry()
        }
    }
}

object SyncScheduler {
    private const val ONE_TIME_WORK_NAME = "babycheckin_sync_once"
    private const val PERIODIC_WORK_NAME = "babycheckin_sync_periodic"

    private fun connectedConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun scheduleOneTime(context: Context) {
        val req = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(connectedConstraints())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_TIME_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            req,
        )
    }

    fun schedulePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(connectedConstraints())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
    }
}
