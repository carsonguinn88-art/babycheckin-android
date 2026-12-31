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
import com.babycheckin.app.data.db.ChannelEntity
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
            refreshMeta(serverUrl, token, spaceId)
            reconcileLocalCategories(spaceId)
            val pushedCount = pushPendingOps(serverUrl, token)
            val (pulledCount, latestSeq) = pullIncremental(serverUrl, token, spaceId)
            reconcileLocalCategories(spaceId)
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
            put(
                "categoryId",
                txn.categoryServerId ?: JSONObject.NULL,
            )
            put("categoryName", txn.categoryName)
            put("channelId", txn.channelId)
            put("channelCode", txn.channelCode)
            put("channelName", txn.channelName)
            put("channelInStats", txn.channelInStats)
            put("occurredAt", txn.occurredAtMillis)
            put("note", txn.note)
            put("createdAt", txn.createdAtMillis)
            put("updatedAt", txn.updatedAtMillis)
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
        ensureReferencedCategoriesOnServer(serverUrl, token)
        var totalHandled = 0
        while (true) {
            val ops = db.syncDao().getPendingOps(limit = 50)
            if (ops.isEmpty()) break

            val opsArray = JSONArray()
            for (op in ops) {
                opsArray.put(buildPushOp(op))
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
                        val local = db.txnDao().getByUuid(op.entityUuid)
                        val serverTxn = res.serverTxn?.let { enrichTxnDto(it, local) }?.toEntity()
                        if (serverTxn != null) {
                            db.txnDao().upsert(SyncMergeLogic.resolveConflictTxn(serverTxn, conflictNote))
                        }
                        db.txnDao().markConflict(op.entityUuid, true, conflictNote)
                        db.syncDao().deleteOp(res.clientOpId)
                        totalHandled++
                        batchProgressed = true
                    }
                    "not_found" -> {
                        if (op.op == "delete") {
                            // 服务端本来就没有这条记录，墓碑无需再推
                            db.syncDao().deleteOp(res.clientOpId)
                            totalHandled++
                            batchProgressed = true
                        } else {
                            db.syncDao().recordOpError(res.clientOpId, "not_found")
                        }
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

    /**
     * 服务端 push 契约：op 只接受 upsert/delete，txn 字段是 occurredAt/createdAt/categoryId。
     * 老的待推 op 里存的还是客户端的驼峰字段，这里统一在发送前翻译。
     */
    private suspend fun buildPushOp(op: PendingOpEntity): JSONObject {
        val payload = buildServerPayload(op)
        val baseVersion: Any = when (op.op) {
            "delete" -> op.baseVersion
            "create" -> JSONObject.NULL
            // 客户端编辑时已把本地 version +1，baseVersion 应回到编辑前的版本
            else -> (op.baseVersion - 1).coerceAtLeast(0)
        }
        return JSONObject().apply {
            put("clientOpId", op.clientOpId)
            put("spaceId", op.spaceId)
            put("entityType", op.entityType)
            put("entityUuid", op.entityUuid)
            put("op", if (op.op == "delete") "delete" else "upsert")
            put("baseVersion", baseVersion)
            put("payload", payload)
        }
    }

    private suspend fun buildServerPayload(op: PendingOpEntity): JSONObject {
        val payload = JSONObject(op.payloadJson)
        if (op.entityType != "txn" || op.op == "delete") return payload

        val txn = db.txnDao().getByUuid(op.entityUuid)
        val localCategoryUuid = txn?.categoryUuid?.takeIf { it.isNotBlank() }
            ?: payload.optString("categoryUuid", "")
        var categoryUuid = localCategoryUuid
        var categoryId: Int? = txn?.categoryServerId

        val category = localCategoryUuid.takeIf { it.isNotBlank() }?.let { db.categoryDao().getByUuid(it) }
        if (category != null) {
            if (category.serverId != null) {
                categoryId = category.serverId
                categoryUuid = category.uuid
            } else {
                val match = findServerCategoryMatch(category)
                if (match != null) {
                    categoryId = match.serverId
                    categoryUuid = match.uuid
                    if (txn != null) {
                        db.txnDao().upsert(
                            txn.copy(
                                categoryUuid = match.uuid,
                                categoryServerId = match.serverId,
                                categoryName = match.name,
                            ),
                        )
                    }
                } else {
                    // 分类刚刚或将要由 ensureReferencedCategoriesOnServer 推到服务端，
                    // 用 uuid 让服务端自行解析 id。
                    categoryUuid = category.uuid
                    categoryId = null
                }
            }
        } else if (categoryUuid.isBlank()) {
            // 兜底：历史记录分类 uuid 为空时，用服务端同类型的第一个分类
            val txnType = txn?.type ?: payload.optString("type", "expense")
            val fallback = db.categoryDao().getBySpace(txn?.spaceId ?: op.spaceId)
                .firstOrNull { it.serverId != null && it.type == txnType }
            if (fallback != null && fallback.serverId != null) {
                categoryUuid = fallback.uuid
                categoryId = fallback.serverId
            }
        }

        if (categoryUuid.isNotBlank()) payload.put("categoryUuid", categoryUuid)
        if (categoryId != null) payload.put("categoryId", categoryId) else payload.remove("categoryId")

        if (txn != null) {
            payload.put("type", txn.type)
            payload.put("amountCents", txn.amountCents)
            payload.put("channelId", txn.channelId)
            payload.put("channelCode", txn.channelCode)
            payload.put("occurredAt", txn.occurredAtMillis)
            payload.put("note", txn.note)
            payload.put("createdAt", txn.createdAtMillis)
        } else {
            if (!payload.has("occurredAt")) {
                payload.put("occurredAt", payload.optLong("occurredAtMillis", 0L))
            }
            if (!payload.has("createdAt")) {
                payload.put("createdAt", payload.optLong("createdAtMillis", 0L))
            }
        }
        return payload
    }

    private suspend fun findServerCategoryMatch(category: CategoryEntity): CategoryEntity? {
        if (category.serverId != null) return category
        return db.categoryDao().getBySpace(category.spaceId).firstOrNull {
            it.serverId != null &&
                it.uuid != category.uuid &&
                it.name == category.name &&
                it.type == category.type
        }
    }

    /**
     * 本地自建分类（离线时种子生成的随机 uuid）先推到服务端，txn 才能引用到它。
     */
    private suspend fun ensureReferencedCategoriesOnServer(serverUrl: String, token: String) {
        val ops = db.syncDao().getPendingOps(limit = 500)
        val toPush = mutableListOf<JSONObject>()
        val seen = mutableSetOf<String>()
        for (op in ops) {
            if (op.entityType != "txn" || op.op == "delete") continue
            val txn = db.txnDao().getByUuid(op.entityUuid) ?: continue
            val category = db.categoryDao().getByUuid(txn.categoryUuid) ?: continue
            if (category.serverId != null) continue
            if (findServerCategoryMatch(category) != null) continue
            if (!seen.add(category.uuid)) continue
            toPush.add(
                JSONObject().apply {
                    put("clientOpId", "cat-upsert-${category.uuid}")
                    put("spaceId", category.spaceId)
                    put("entityType", "category")
                    put("entityUuid", category.uuid)
                    put("op", "upsert")
                    put("baseVersion", JSONObject.NULL)
                    put(
                        "payload",
                        JSONObject().apply {
                            put("name", category.name)
                            put("type", category.type)
                            put("sort", category.sort)
                            put("archived", if (category.archived) 1 else 0)
                            put("createdAt", category.createdAtMillis)
                        },
                    )
                },
            )
        }
        if (toPush.isEmpty()) return
        for (batch in toPush.chunked(50)) {
            val results = api.pushOps(serverUrl, token, JSONArray(batch))
            val failed = results.firstOrNull {
                it.status != "applied" && it.status != "duplicate" && it.status != "conflict"
            }
            if (failed != null) {
                throw SyncApiException(
                    400,
                    "category_sync_failed",
                    "分类同步失败：${failed.error.ifBlank { failed.status }}",
                )
            }
        }
    }

    /**
     * 登录/同步后用 /api/meta 刷新分类与渠道，特别是把服务端分类的 id 落进 serverId，
     * 再把本地离线种子的同名分类合并到服务端分类上（避免列表里出现重复分类）。
     */
    private suspend fun refreshMeta(serverUrl: String, token: String, spaceId: String) {
        val meta = api.fetchMeta(serverUrl, token, spaceId)
        if (meta.categories.isNotEmpty()) {
            db.categoryDao().upsertAll(meta.categories.map { it.toEntity() })
        }
        if (meta.channels.isNotEmpty()) {
            db.channelDao().upsertAll(
                meta.channels.map {
                    ChannelEntity(
                        id = it.id,
                        code = it.code,
                        name = it.name,
                        inStats = it.inStats,
                        isDefault = it.isDefault,
                        sort = it.sort,
                    )
                },
            )
        }
    }

    private suspend fun reconcileLocalCategories(spaceId: String) {
        val categories = db.categoryDao().getBySpace(spaceId)
        val serverCategories = categories.filter { it.serverId != null }
        if (serverCategories.isEmpty()) return
        for (local in categories) {
            if (local.serverId != null) continue
            val match = serverCategories.firstOrNull {
                it.name == local.name && it.type == local.type
            } ?: continue
            val matchId = match.serverId ?: continue
            db.txnDao().remapCategoryTxn(local.uuid, match.uuid, matchId, match.name)
            db.categoryDao().deleteByUuid(local.uuid)
        }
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
                    "txn" -> {
                        val dto = change.txn ?: continue
                        val local = db.txnDao().getByUuid(dto.uuid)
                        val incoming = enrichTxnDto(dto, local).toEntity()
                        db.txnDao().upsert(SyncMergeLogic.mergePulledTxn(local, incoming))
                        pulledCount++
                    }
                    else -> Unit
                }
            }

            sinceSeq = page.latestSeq
            if (!page.hasMore) break
        }

        return pulledCount to sinceSeq
    }

    /**
     * 服务端 txn 只存 categoryId/channelId，客户端本地表冗余了分类 uuid/名字与渠道名，
     * 拉取回来时用本地表补全，避免详情页显示空分类/空渠道。
     */
    private suspend fun enrichTxnDto(dto: TxnDto, local: TxnEntity?): TxnDto {
        var out = dto
        val categoryId = dto.categoryServerId ?: local?.categoryServerId
        val category = categoryId?.let { db.categoryDao().getByServerId(it) }
        out = if (category != null) {
            out.copy(
                categoryUuid = category.uuid,
                categoryServerId = category.serverId,
                categoryName = category.name,
            )
        } else {
            out.copy(
                categoryUuid = out.categoryUuid.ifBlank { local?.categoryUuid.orEmpty() },
                categoryServerId = out.categoryServerId ?: local?.categoryServerId,
                categoryName = out.categoryName.ifBlank { local?.categoryName.orEmpty() },
            )
        }
        val channel = db.channelDao().getById(dto.channelId)
        if (channel != null) {
            out = out.copy(
                channelCode = channel.code,
                channelName = channel.name,
                channelInStats = channel.inStats,
            )
        } else if (local != null) {
            out = out.copy(
                channelCode = out.channelCode.ifBlank { local.channelCode },
                channelName = out.channelName.ifBlank { local.channelName },
            )
        }
        if (out.memberName.isBlank() && local != null) {
            out = out.copy(memberName = local.memberName)
        }
        return out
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
