package com.babycheckin.app.export

import com.babycheckin.app.data.db.AppSettingsEntity
import com.babycheckin.app.data.db.CheckinEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataPortabilityTest {

    private class FakeBackupMergeTarget(
        initialSettings: AppSettingsEntity = AppSettingsEntity(),
        initialRecords: List<CheckinEntity> = emptyList(),
    ) : BackupMergeTarget {
        var currentSettings: AppSettingsEntity = initialSettings
        val records = linkedMapOf<Pair<String, String>, CheckinEntity>().apply {
            initialRecords.forEach { put(it.localDate to it.kind, it) }
        }
        private var nextId = (initialRecords.maxOfOrNull { it.id } ?: 0L) + 1L

        override suspend fun saveSettings(settings: AppSettingsEntity) {
            currentSettings = settings
        }

        override suspend fun importCheckinsIdempotent(entities: List<CheckinEntity>): Pair<Int, Int> {
            var inserted = 0
            var skipped = 0
            for (item in entities) {
                val key = item.localDate to item.kind
                if (records.containsKey(key)) {
                    skipped++
                } else {
                    records[key] = item.copy(id = nextId++)
                    inserted++
                }
            }
            return inserted to skipped
        }
    }

    @Test
    fun exportCsv_includesBomHeaderLateStatusAndRfc4180Escaping() {
        val records = listOf(
            CheckinEntity(
                id = 1L,
                kind = CheckinEntity.KIND_ARRIVE,
                localDate = "2026-12-14",
                occurredAtMillis = 1000L,
                localTime = "08:05",
                lat = 39.908722,
                lng = 116.397499,
                accuracy = 12.5f,
                source = CheckinEntity.SOURCE_AUTO,
                note = "校门口, \"东门\"\n堵车",
                createdAtMillis = 1000L,
            ),
            CheckinEntity(
                id = 2L,
                kind = CheckinEntity.KIND_LEAVE,
                localDate = "2026-12-14",
                occurredAtMillis = 2000L,
                localTime = "16:30",
                source = CheckinEntity.SOURCE_MANUAL,
                note = "准时接走",
                createdAtMillis = 2000L,
            ),
        )

        val csv = DataPortability.exportCsv(records, lateThreshold = "08:00")

        assertTrue("CSV 必须以 UTF-8 BOM 开头", csv.startsWith("\uFEFF"))
        val withoutBom = csv.removePrefix("\uFEFF")
        assertTrue(withoutBom.startsWith("日期,类型,时间,是否迟到,来源,备注,纬度,经度,精度(m)\r\n"))
        assertTrue(
            withoutBom.contains(
                "2026-12-14,上学到校,08:05,是,自动围栏,\"校门口, \"\"东门\"\"\n堵车\",39.908722,116.397499,12.5\r\n",
            ),
        )
        assertTrue(
            withoutBom.contains("2026-12-14,放学离校,16:30,-,手动,准时接走,,,\r\n"),
        )
    }

    @Test
    fun exportAndParseJson_roundTripsSettingsAndCheckinsLosslessly() {
        val settings = AppSettingsEntity(
            childName = "小星",
            childEmoji = "🌟",
            schoolName = "示例小学",
            schoolLat = 39.908722,
            schoolLng = 116.397499,
            fenceRadiusM = 250,
            dwellSeconds = 90,
            minAccuracyM = 80,
            lateThreshold = "08:10",
            arriveStart = "07:15",
            arriveEnd = "09:30",
            leaveStart = "15:30",
            leaveEnd = "19:30",
            autoArriveEnabled = true,
            autoLeaveEnabled = false,
        )
        val checkins = listOf(
            CheckinEntity(
                id = 10L,
                kind = CheckinEntity.KIND_ARRIVE,
                localDate = "2026-12-14",
                occurredAtMillis = 1765670400000L,
                localTime = "07:55",
                lat = 39.908722,
                lng = 116.397499,
                accuracy = 15.0f,
                source = CheckinEntity.SOURCE_AUTO,
                note = "测试\"引号\"和\\斜杠",
                createdAtMillis = 1765670401000L,
            ),
        )

        val json = DataPortability.exportJson(settings, checkins, exportedAtMillis = 1765675000000L)
        val parsed = DataPortability.parseBackupJson(json)

        assertTrue(parsed is BackupParseResult.Success)
        val payload = (parsed as BackupParseResult.Success).payload
        assertEquals(DataPortability.CURRENT_SCHEMA_VERSION, payload.schemaVersion)
        assertEquals(1765675000000L, payload.exportedAtMillis)
        assertEquals(settings, payload.settings)
        assertEquals(checkins, payload.checkins)
    }

    @Test
    fun parseBackupJson_rejectsCorruptedOrUnsupportedPayloadsWithoutCrashing() {
        val corrupted = DataPortability.parseBackupJson("{not valid json")
        assertTrue(corrupted is BackupParseResult.Error)

        val badVersion = DataPortability.parseBackupJson(
            """{"schemaVersion": 99, "settings": {}, "checkins": []}""",
        )
        assertTrue(badVersion is BackupParseResult.Error)
        assertTrue((badVersion as BackupParseResult.Error).message.contains("schemaVersion=99"))

        val missingFields = DataPortability.parseBackupJson(
            """{"schemaVersion": 1, "settings": {"childName": "A"}, "checkins": []}""",
        )
        assertTrue(missingFields is BackupParseResult.Error)
    }

    @Test
    fun restoreBackup_mergesIdempotentlyAndDoesNotOverwriteExistingRecords() = runTest {
        val existingArrive = CheckinEntity(
            id = 1L,
            kind = CheckinEntity.KIND_ARRIVE,
            localDate = "2026-12-14",
            occurredAtMillis = 1000L,
            localTime = "07:40",
            source = CheckinEntity.SOURCE_AUTO,
            note = "本地已有记录",
            createdAtMillis = 1000L,
        )
        val target = FakeBackupMergeTarget(
            initialSettings = AppSettingsEntity(childName = "原昵称"),
            initialRecords = listOf(existingArrive),
        )

        val backupSettings = AppSettingsEntity(childName = "新昵称", fenceRadiusM = 300)
        val backupCheckins = listOf(
            // 与本地 (2026-12-14, arrive) 冲突 -> 应跳过不覆写
            CheckinEntity(
                id = 50L,
                kind = CheckinEntity.KIND_ARRIVE,
                localDate = "2026-12-14",
                occurredAtMillis = 9999L,
                localTime = "08:30",
                source = CheckinEntity.SOURCE_MANUAL,
                note = "备份冲突记录",
                createdAtMillis = 9999L,
            ),
            // 新记录 (2026-12-14, leave) -> 应插入
            CheckinEntity(
                id = 51L,
                kind = CheckinEntity.KIND_LEAVE,
                localDate = "2026-12-14",
                occurredAtMillis = 5000L,
                localTime = "16:30",
                source = CheckinEntity.SOURCE_AUTO,
                note = "新增放学记录",
                createdAtMillis = 5000L,
            ),
        )
        val json = DataPortability.exportJson(backupSettings, backupCheckins)

        val outcome = DataPortability.restoreBackup(json, target, overwriteSettings = true)
        assertTrue(outcome is RestoreOutcome.Success)
        val result = (outcome as RestoreOutcome.Success).result

        assertEquals(1, result.insertedCount)
        assertEquals(1, result.skippedCount)
        assertTrue(result.settingsRestored)
        assertEquals("新昵称", target.currentSettings.childName)
        assertEquals(300, target.currentSettings.fenceRadiusM)

        val kept = target.records["2026-12-14" to CheckinEntity.KIND_ARRIVE]!!
        assertEquals("07:40", kept.localTime)
        assertEquals("本地已有记录", kept.note)
        assertEquals(2, target.records.size)

        // 再测试 overwriteSettings = false
        val outcomeNoSettings = DataPortability.restoreBackup(
            DataPortability.exportJson(AppSettingsEntity(childName = "不应该覆盖"), backupCheckins),
            target,
            overwriteSettings = false,
        ) as RestoreOutcome.Success
        assertFalse(outcomeNoSettings.result.settingsRestored)
        assertEquals("新昵称", target.currentSettings.childName)
        assertEquals(0, outcomeNoSettings.result.insertedCount)
        assertEquals(2, outcomeNoSettings.result.skippedCount)
    }
}
