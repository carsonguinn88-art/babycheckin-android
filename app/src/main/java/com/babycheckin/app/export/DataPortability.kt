package com.babycheckin.app.export

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import com.babycheckin.app.domain.TimeUtil

data class BackupPayload(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val settings: AppSettingsEntity,
    val checkins: List<CheckinEntity>,
)

data class ImportResult(
    val insertedCount: Int,
    val skippedCount: Int,
    val settingsRestored: Boolean,
)

sealed class BackupParseResult {
    data class Success(val payload: BackupPayload) : BackupParseResult()
    data class Error(val message: String) : BackupParseResult()
}

sealed class RestoreOutcome {
    data class Success(val result: ImportResult) : RestoreOutcome()
    data class Failure(val message: String) : RestoreOutcome()
}

interface BackupMergeTarget {
    suspend fun saveSettings(settings: AppSettingsEntity)
    suspend fun importCheckinsIdempotent(entities: List<CheckinEntity>): Pair<Int, Int>
}

object DataPortability {
    const val CURRENT_SCHEMA_VERSION = 1
    const val UTF8_BOM = "\uFEFF"
    const val CSV_HEADER = "日期,类型,时间,是否迟到,来源,备注,纬度,经度,精度(m)"

    fun exportCsv(
        records: List<CheckinEntity>,
        lateThreshold: String,
    ): String {
        val thresholdMinutes = TimeUtil.hmToMinutes(lateThreshold)
        val sorted = records.sortedWith(
            compareBy<CheckinEntity> { it.localDate }.thenBy { it.occurredAtMillis },
        )
        val sb = StringBuilder()
        sb.append(UTF8_BOM)
        sb.append(CSV_HEADER).append("\r\n")

        for (record in sorted) {
            val kindLabel = when (record.kind) {
                CheckinEntity.KIND_ARRIVE -> "上学到校"
                CheckinEntity.KIND_LEAVE -> "放学离校"
                else -> record.kind
            }
            val lateLabel = if (record.kind == CheckinEntity.KIND_ARRIVE) {
                val mins = TimeUtil.hmToMinutes(record.localTime)
                if (mins > thresholdMinutes) "是" else "否"
            } else {
                "-"
            }
            val sourceLabel = when (record.source) {
                CheckinEntity.SOURCE_AUTO -> "自动围栏"
                CheckinEntity.SOURCE_MANUAL -> "手动"
                else -> record.source
            }
            val fields = listOf(
                record.localDate,
                kindLabel,
                record.localTime,
                lateLabel,
                sourceLabel,
                record.note ?: "",
                record.lat?.toString() ?: "",
                record.lng?.toString() ?: "",
                record.accuracy?.toString() ?: "",
            )
            sb.append(fields.joinToString(",") { escapeCsvField(it) }).append("\r\n")
        }
        return sb.toString()
    }

    fun escapeCsvField(raw: String): String {
        val needsQuotes = raw.contains(',') ||
            raw.contains('"') ||
            raw.contains('\n') ||
            raw.contains('\r')
        if (!needsQuotes) return raw
        val escaped = raw.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    fun exportJson(
        settings: AppSettingsEntity,
        checkins: List<CheckinEntity>,
        exportedAtMillis: Long = System.currentTimeMillis(),
    ): String {
        val sortedCheckins = checkins.sortedWith(
            compareBy<CheckinEntity> { it.localDate }.thenBy { it.occurredAtMillis },
        )

        val settingsMap = linkedMapOf<String, Any?>(
            "id" to settings.id,
            "childName" to settings.childName,
            "childEmoji" to settings.childEmoji,
            "schoolName" to settings.schoolName,
            "schoolLat" to settings.schoolLat,
            "schoolLng" to settings.schoolLng,
            "fenceRadiusM" to settings.fenceRadiusM,
            "dwellSeconds" to settings.dwellSeconds,
            "minAccuracyM" to settings.minAccuracyM,
            "lateThreshold" to settings.lateThreshold,
            "arriveStart" to settings.arriveStart,
            "arriveEnd" to settings.arriveEnd,
            "leaveStart" to settings.leaveStart,
            "leaveEnd" to settings.leaveEnd,
            "autoArriveEnabled" to settings.autoArriveEnabled,
            "autoLeaveEnabled" to settings.autoLeaveEnabled,
        )

        val checkinsList = sortedCheckins.map { item ->
            linkedMapOf<String, Any?>(
                "id" to item.id,
                "kind" to item.kind,
                "localDate" to item.localDate,
                "occurredAtMillis" to item.occurredAtMillis,
                "localTime" to item.localTime,
                "lat" to item.lat,
                "lng" to item.lng,
                "accuracy" to item.accuracy,
                "source" to item.source,
                "note" to item.note,
                "createdAtMillis" to item.createdAtMillis,
            )
        }

        val root = linkedMapOf<String, Any?>(
            "schemaVersion" to CURRENT_SCHEMA_VERSION,
            "exportedAtMillis" to exportedAtMillis,
            "settings" to settingsMap,
            "checkins" to checkinsList,
        )
        return SimpleJson.stringify(root)
    }

    @Suppress("UNCHECKED_CAST")
    fun parseBackupJson(jsonText: String): BackupParseResult {
        val root = try {
            SimpleJson.parseObject(jsonText)
        } catch (e: Exception) {
            return BackupParseResult.Error("备份文件格式损坏：${e.message ?: "无法解析 JSON"}")
        }

        val version = (root["schemaVersion"] as? Number)?.toInt()
            ?: return BackupParseResult.Error("备份文件缺少有效的 schemaVersion")
        if (version != CURRENT_SCHEMA_VERSION) {
            return BackupParseResult.Error("不支持的备份版本 schemaVersion=$version（仅支持 $CURRENT_SCHEMA_VERSION）")
        }

        val exportedAtMillis = (root["exportedAtMillis"] as? Number)?.toLong() ?: 0L

        val settingsMap = root["settings"] as? Map<String, Any?>
            ?: return BackupParseResult.Error("备份文件缺少 settings 字段")
        val settings = try {
            parseSettings(settingsMap)
        } catch (e: Exception) {
            return BackupParseResult.Error("settings 配置字段不合法：${e.message}")
        }

        val checkinsRaw = root["checkins"] as? List<Any?>
            ?: return BackupParseResult.Error("备份文件缺少 checkins 数组")
        val checkins = try {
            checkinsRaw.mapIndexed { idx, item ->
                val obj = item as? Map<String, Any?>
                    ?: throw IllegalArgumentException("第 ${idx + 1} 条打卡记录不是有效对象")
                parseCheckin(obj, idx)
            }
        } catch (e: Exception) {
            return BackupParseResult.Error("checkins 记录不合法：${e.message}")
        }

        return BackupParseResult.Success(
            BackupPayload(
                schemaVersion = version,
                exportedAtMillis = exportedAtMillis,
                settings = settings,
                checkins = checkins,
            ),
        )
    }

    suspend fun restoreBackup(
        jsonText: String,
        target: BackupMergeTarget,
        overwriteSettings: Boolean = true,
    ): RestoreOutcome {
        return when (val parsed = parseBackupJson(jsonText)) {
            is BackupParseResult.Error -> RestoreOutcome.Failure(parsed.message)
            is BackupParseResult.Success -> {
                if (overwriteSettings) {
                    target.saveSettings(parsed.payload.settings)
                }
                val (inserted, skipped) = target.importCheckinsIdempotent(parsed.payload.checkins)
                RestoreOutcome.Success(
                    ImportResult(
                        insertedCount = inserted,
                        skippedCount = skipped,
                        settingsRestored = overwriteSettings,
                    ),
                )
            }
        }
    }

    private fun parseSettings(map: Map<String, Any?>): AppSettingsEntity {
        val lateThreshold = requireHm(map, "lateThreshold")
        val arriveStart = requireHm(map, "arriveStart")
        val arriveEnd = requireHm(map, "arriveEnd")
        val leaveStart = requireHm(map, "leaveStart")
        val leaveEnd = requireHm(map, "leaveEnd")

        return AppSettingsEntity(
            id = AppSettingsEntity.SINGLETON_ID,
            childName = requireNonBlankString(map, "childName"),
            childEmoji = requireNonBlankString(map, "childEmoji"),
            schoolName = requireNonBlankString(map, "schoolName"),
            schoolLat = optionalDouble(map, "schoolLat"),
            schoolLng = optionalDouble(map, "schoolLng"),
            fenceRadiusM = requireInt(map, "fenceRadiusM").also {
                if (it <= 0) throw IllegalArgumentException("fenceRadiusM 必须大于 0")
            },
            dwellSeconds = requireInt(map, "dwellSeconds").also {
                if (it < 0) throw IllegalArgumentException("dwellSeconds 不能为负数")
            },
            minAccuracyM = requireInt(map, "minAccuracyM").also {
                if (it <= 0) throw IllegalArgumentException("minAccuracyM 必须大于 0")
            },
            lateThreshold = lateThreshold,
            arriveStart = arriveStart,
            arriveEnd = arriveEnd,
            leaveStart = leaveStart,
            leaveEnd = leaveEnd,
            autoArriveEnabled = requireBoolean(map, "autoArriveEnabled"),
            autoLeaveEnabled = requireBoolean(map, "autoLeaveEnabled"),
        )
    }

    private fun parseCheckin(map: Map<String, Any?>, idx: Int): CheckinEntity {
        val pos = "第 ${idx + 1} 条记录"
        val kind = requireNonBlankString(map, "kind")
        if (kind != CheckinEntity.KIND_ARRIVE && kind != CheckinEntity.KIND_LEAVE) {
            throw IllegalArgumentException("$pos kind 非法: $kind")
        }
        val localDate = TimeUtil.validateLocalDate(requireNonBlankString(map, "localDate"))
        val localTime = requireHm(map, "localTime")
        val occurredAtMillis = requireLong(map, "occurredAtMillis")
        val createdAtMillis = (map["createdAtMillis"] as? Number)?.toLong() ?: occurredAtMillis
        val source = (map["source"] as? String)?.takeIf { it.isNotBlank() } ?: CheckinEntity.SOURCE_MANUAL

        return CheckinEntity(
            id = (map["id"] as? Number)?.toLong() ?: 0L,
            kind = kind,
            localDate = localDate,
            occurredAtMillis = occurredAtMillis,
            localTime = localTime,
            lat = optionalDouble(map, "lat"),
            lng = optionalDouble(map, "lng"),
            accuracy = optionalDouble(map, "accuracy")?.toFloat(),
            source = source,
            note = map["note"] as? String,
            createdAtMillis = createdAtMillis,
        )
    }

    private fun requireNonBlankString(map: Map<String, Any?>, key: String): String {
        val v = map[key] as? String
            ?: throw IllegalArgumentException("缺少字符串字段 $key")
        if (v.isBlank()) throw IllegalArgumentException("字段 $key 不能为空")
        return v
    }

    private fun requireHm(map: Map<String, Any?>, key: String): String {
        val v = requireNonBlankString(map, key)
        TimeUtil.hmToMinutes(v)
        return v
    }

    private fun requireInt(map: Map<String, Any?>, key: String): Int {
        val n = map[key] as? Number ?: throw IllegalArgumentException("缺少整数字段 $key")
        return n.toInt()
    }

    private fun requireLong(map: Map<String, Any?>, key: String): Long {
        val n = map[key] as? Number ?: throw IllegalArgumentException("缺少时间戳字段 $key")
        return n.toLong()
    }

    private fun requireBoolean(map: Map<String, Any?>, key: String): Boolean {
        return map[key] as? Boolean ?: throw IllegalArgumentException("缺少布尔字段 $key")
    }

    private fun optionalDouble(map: Map<String, Any?>, key: String): Double? {
        val v = map[key] ?: return null
        return (v as? Number)?.toDouble()
            ?: throw IllegalArgumentException("字段 $key 必须是数字或 null")
    }
}
