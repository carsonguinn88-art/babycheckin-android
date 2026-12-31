package com.babycheckin.app.data.sync

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LoginResult(
    val token: String,
    val memberId: Int,
    val memberName: String,
)

data class SpaceDto(
    val id: String,
    val kind: String,
    val name: String,
    val ownerMemberId: Int?,
    val createdAtMillis: Long,
)

data class CategoryDto(
    val uuid: String,
    val serverId: Int?,
    val spaceId: String,
    val name: String,
    val type: String,
    val sort: Int,
    val archived: Boolean,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val deletedAtMillis: Long?,
    val version: Int,
    val serverSeq: Long,
)

data class ChannelDto(
    val id: Int,
    val code: String,
    val name: String,
    val inStats: Boolean,
    val isDefault: Boolean,
    val sort: Int,
)

data class MetaResult(
    val categories: List<CategoryDto>,
    val channels: List<ChannelDto>,
)

data class TxnDto(
    val uuid: String,
    val serverId: Int?,
    val spaceId: String,
    val memberId: Int,
    val memberName: String,
    val type: String,
    val amountCents: Long,
    val categoryUuid: String,
    val categoryServerId: Int?,
    val categoryName: String,
    val channelId: Int,
    val channelCode: String,
    val channelName: String,
    val channelInStats: Boolean,
    val occurredAtMillis: Long,
    val note: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
    val deletedAtMillis: Long?,
    val version: Int,
    val serverSeq: Long,
)

data class PushOpResult(
    val clientOpId: String,
    val status: String, // "applied" | "duplicate" | "conflict" | "error"
    val error: String = "",
    val serverTxn: TxnDto? = null,
)

data class PullChange(
    val entityType: String, // "txn" | "category"
    val seq: Long,
    val txn: TxnDto? = null,
    val category: CategoryDto? = null,
)

data class PullResult(
    val changes: List<PullChange>,
    val latestSeq: Long,
    val hasMore: Boolean,
    val resyncRequired: Boolean = false,
)

data class StatsResult(
    val rawJson: String,
)

class SyncApiException(
    val code: Int,
    val errorCode: String,
    override val message: String,
) : Exception(message)

class SyncApiClient {
    companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
    }

    fun login(
        baseUrl: String,
        name: String,
        password: String,
        device: String,
    ): LoginResult {
        val body = JSONObject().apply {
            put("name", name)
            put("password", password)
            put("device", device)
        }
        val json = requestJson(
            method = "POST",
            url = "${baseUrl.trimEnd('/')}/api/login",
            token = null,
            body = body.toString(),
        )
        val member = json.optJSONObject("member")
        return LoginResult(
            token = json.getString("token"),
            memberId = member?.optInt("id", 0) ?: json.optInt("memberId", 0),
            memberName = member?.optString("name", name) ?: json.optString("memberName", name),
        )
    }

    fun changePassword(
        baseUrl: String,
        token: String,
        currentPassword: String,
        newPassword: String,
    ) {
        val body = JSONObject().apply {
            put("currentPassword", currentPassword)
            put("newPassword", newPassword)
        }
        requestJson(
            method = "POST",
            url = "${baseUrl.trimEnd('/')}/api/password",
            token = token,
            body = body.toString(),
        )
    }

    fun fetchSpaces(baseUrl: String, token: String): List<SpaceDto> {
        val json = requestJson(
            method = "GET",
            url = "${baseUrl.trimEnd('/')}/api/spaces",
            token = token,
            body = null,
        )
        val arr = json.optJSONArray("spaces") ?: JSONArray()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(
                    SpaceDto(
                        id = obj.getString("id"),
                        kind = obj.optString("kind", "family"),
                        name = obj.optString("name", ""),
                        ownerMemberId = if (obj.isNull("ownerMemberId")) null else obj.optInt("ownerMemberId"),
                        createdAtMillis = obj.optLong("createdAtMillis", 0L),
                    ),
                )
            }
        }
    }

    fun fetchMeta(baseUrl: String, token: String, spaceId: String): MetaResult {
        val encodedSpace = URLEncoder.encode(spaceId, "UTF-8")
        val json = requestJson(
            method = "GET",
            url = "${baseUrl.trimEnd('/')}/api/meta?spaceId=$encodedSpace",
            token = token,
            body = null,
        )
        val catArr = json.optJSONArray("categories") ?: JSONArray()
        val categories = buildList(catArr.length()) {
            for (i in 0 until catArr.length()) {
                add(parseCategory(catArr.getJSONObject(i)))
            }
        }
        val chArr = json.optJSONArray("channels") ?: JSONArray()
        val channels = buildList(chArr.length()) {
            for (i in 0 until chArr.length()) {
                val obj = chArr.getJSONObject(i)
                add(
                    ChannelDto(
                        id = obj.getInt("id"),
                        code = obj.optString("code", ""),
                        name = obj.optString("name", ""),
                        inStats = obj.optBoolean("inStats", true),
                        isDefault = obj.optBoolean("isDefault", false),
                        sort = obj.optInt("sort", 0),
                    ),
                )
            }
        }
        return MetaResult(categories = categories, channels = channels)
    }

    fun pushOps(baseUrl: String, token: String, opsJson: JSONArray): List<PushOpResult> {
        val body = JSONObject().apply {
            put("ops", opsJson)
        }
        val json = requestJson(
            method = "POST",
            url = "${baseUrl.trimEnd('/')}/api/sync/push",
            token = token,
            body = body.toString(),
        )
        val results = json.optJSONArray("results") ?: JSONArray()
        return buildList(results.length()) {
            for (i in 0 until results.length()) {
                val obj = results.getJSONObject(i)
                val serverObj = obj.optJSONObject("serverRecord") ?: obj.optJSONObject("serverTxn")
                add(
                    PushOpResult(
                        clientOpId = obj.getString("clientOpId"),
                        status = obj.getString("status"),
                        error = obj.optString("error", ""),
                        serverTxn = serverObj?.let(::parseTxn),
                    ),
                )
            }
        }
    }

    fun pullChanges(
        baseUrl: String,
        token: String,
        spaceId: String,
        sinceSeq: Long,
        limit: Int = 100,
    ): PullResult {
        val encodedSpace = URLEncoder.encode(spaceId, "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/api/sync/pull?spaceId=$encodedSpace&sinceSeq=$sinceSeq&limit=$limit"
        return try {
            val json = requestJson(
                method = "GET",
                url = url,
                token = token,
                body = null,
            )
            if (json.optString("status") == "RESYNC_REQUIRED" ||
                json.optString("code") == "RESYNC_REQUIRED" ||
                json.optBoolean("resyncRequired", false)
            ) {
                return PullResult(
                    changes = emptyList(),
                    latestSeq = 0L,
                    hasMore = false,
                    resyncRequired = true,
                )
            }
            val arr = json.optJSONArray("changes") ?: JSONArray()
            val changes = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val item = arr.getJSONObject(i)
                    val entityType = item.optString("entityType", "txn")
                    val seq = item.optLong("serverSeq", item.optLong("seq", 0L))
                    when (entityType) {
                        "category" -> add(PullChange(entityType = "category", seq = seq, category = parseCategory(item)))
                        "txn" -> add(PullChange(entityType = "txn", seq = seq, txn = parseTxn(item)))
                        // checkin / baby_event 暂不在客户端结算范围内，跳过
                        else -> Unit
                    }
                }
            }
            PullResult(
                changes = changes,
                latestSeq = json.optLong("nextSeq", json.optLong("latestSeq", sinceSeq)),
                hasMore = json.optBoolean("hasMore", false),
                resyncRequired = false,
            )
        } catch (e: SyncApiException) {
            if (e.errorCode == "RESYNC_REQUIRED") {
                PullResult(
                    changes = emptyList(),
                    latestSeq = 0L,
                    hasMore = false,
                    resyncRequired = true,
                )
            } else {
                throw e
            }
        }
    }

    fun fetchStats(
        baseUrl: String,
        token: String,
        spaceId: String,
        month: String,
        months: Int = 6,
    ): StatsResult {
        val encodedSpace = URLEncoder.encode(spaceId, "UTF-8")
        val encodedMonth = URLEncoder.encode(month, "UTF-8")
        val json = requestJson(
            method = "GET",
            url = "${baseUrl.trimEnd('/')}/api/stats?spaceId=$encodedSpace&month=$encodedMonth&months=$months",
            token = token,
            body = null,
        )
        return StatsResult(rawJson = json.toString())
    }

    fun listenSse(
        baseUrl: String,
        token: String,
        onSyncEvent: (spaceId: String, latestSeq: Long) -> Unit,
        isActive: () -> Boolean,
    ) {
        val url = URL("${baseUrl.trimEnd('/')}/api/sync/events")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = 0 // long-lived SSE stream
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val status = conn.responseCode
            if (status !in 200..299) {
                throw SyncApiException(status, "SSE_HTTP_$status", "SSE failed with HTTP $status")
            }
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (isActive()) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith(":")) {
                        // Ignore ": ping" heartbeat and empty separator lines
                        continue
                    }
                    if (trimmed.startsWith("data:")) {
                        val payload = trimmed.removePrefix("data:").trim()
                        if (payload.isEmpty()) continue
                        runCatching {
                            val obj = JSONObject(payload)
                            val spaceId = obj.optString("spaceId", "")
                            val latestSeq = obj.optLong("latestSeq", 0L)
                            if (spaceId.isNotEmpty()) {
                                onSyncEvent(spaceId, latestSeq)
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun requestJson(
        method: String,
        url: String,
        token: String?,
        body: String?,
    ): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(body)
                    writer.flush()
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val errObj = runCatching { JSONObject(text) }.getOrNull()
                val nestedErr = errObj?.optJSONObject("error")
                val errCode = nestedErr?.optString("code", "")?.ifBlank { null }
                    ?: errObj?.optString("code", "")?.ifBlank { null }
                    ?: "HTTP_$code"
                val errMsg = nestedErr?.optString("message", "")?.ifBlank { null }
                    ?: errObj?.optString("message", "")?.ifBlank { null }
                    ?: errObj?.optString("error", "")?.ifBlank { null }
                    ?: text.ifBlank { "HTTP $code" }
                throw SyncApiException(code, errCode, errMsg)
            }
            if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseCategory(obj: JSONObject): CategoryDto {
        // 兼容两种形状：/api/meta 的扁平对象，以及 /api/sync/pull 的 SyncRecord（字段在 data 里）
        val d = obj.optJSONObject("data") ?: obj
        return CategoryDto(
            uuid = obj.optString("uuid", "").ifBlank { "cat-${d.optInt("id", 0)}" },
            serverId = when {
                !d.isNull("id") -> d.optInt("id")
                !d.isNull("serverId") -> d.optInt("serverId")
                else -> null
            },
            spaceId = obj.optString("spaceId", "family").ifBlank { "family" },
            name = d.optString("name", ""),
            type = d.optString("type", "expense"),
            sort = d.optInt("sort", 0),
            archived = d.optBoolean("archived", false) || d.optInt("archived", 0) == 1,
            createdAtMillis = d.optLong("createdAt", d.optLong("createdAtMillis", 0L)),
            updatedAtMillis = d.optLong("updatedAt", d.optLong("updatedAtMillis", 0L)),
            deletedAtMillis = if (obj.isNull("deletedAt")) null else obj.optLong("deletedAt", 0L),
            version = obj.optInt("version", 1),
            serverSeq = obj.optLong("serverSeq", 0L),
        )
    }

    private fun parseTxn(obj: JSONObject): TxnDto {
        val d = obj.optJSONObject("data") ?: obj
        return TxnDto(
            uuid = obj.optString("uuid", "").ifBlank { "txn-${d.optInt("id", 0)}" },
            serverId = when {
                !d.isNull("id") -> d.optInt("id")
                !d.isNull("serverId") -> d.optInt("serverId")
                else -> null
            },
            spaceId = obj.optString("spaceId", "family").ifBlank { "family" },
            memberId = d.optInt("memberId", 0),
            memberName = d.optString("memberName", ""),
            type = d.optString("type", "expense"),
            amountCents = d.optLong("amountCents", 0L),
            categoryUuid = d.optString("categoryUuid", ""),
            categoryServerId = when {
                !d.isNull("categoryId") -> d.optInt("categoryId")
                !d.isNull("categoryServerId") -> d.optInt("categoryServerId")
                else -> null
            },
            categoryName = d.optString("categoryName", ""),
            channelId = d.optInt("channelId", 1),
            channelCode = d.optString("channelCode", ""),
            channelName = d.optString("channelName", ""),
            channelInStats = d.optBoolean("channelInStats", true),
            occurredAtMillis = d.optLong("occurredAt", d.optLong("occurredAtMillis", 0L)),
            note = d.optString("note", ""),
            createdAtMillis = d.optLong("createdAt", d.optLong("createdAtMillis", 0L)),
            updatedAtMillis = d.optLong("updatedAt", d.optLong("updatedAtMillis", 0L)),
            deletedAtMillis = if (obj.isNull("deletedAt")) null else obj.optLong("deletedAt", 0L),
            version = obj.optInt("version", 1),
            serverSeq = obj.optLong("serverSeq", 0L),
        )
    }
}
