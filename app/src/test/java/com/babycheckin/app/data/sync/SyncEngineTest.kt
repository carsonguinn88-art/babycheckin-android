package com.babycheckin.app.data.sync

import com.babycheckin.app.data.db.TxnEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncEngineTest {
    private val uuidV7Regex = Regex(
        "^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$",
    )

    @Test
    fun uuidV7_matchesRfcFormatAndIsMonotonicByTimestamp() {
        val t1 = 1_735_500_000_000L
        val t2 = t1 + 5L

        val id1 = UuidV7.generate(t1)
        val id2 = UuidV7.generate(t2)

        assertEquals(36, id1.length)
        assertEquals(36, id2.length)
        assertTrue("Expected UUIDv7 format for $id1", uuidV7Regex.matches(id1))
        assertTrue("Expected UUIDv7 format for $id2", uuidV7Regex.matches(id2))
        assertNotEquals(id1, id2)
        assertTrue("Expected $id1 < $id2 lexicographically", id1 < id2)
    }

    @Test
    fun resolveConflictTxn_marksConflictAndPreservesServerLatest() {
        val serverLatest = sampleTxn(
            uuid = "txn-1",
            amountCents = 8800L,
            note = "server-latest",
            version = 3,
        )

        val resolved = SyncMergeLogic.resolveConflictTxn(
            serverLatest = serverLatest,
            conflictNote = "服务端已更新，已保留最新记录",
        )

        assertTrue(resolved.hasConflict)
        assertEquals("服务端已更新，已保留最新记录", resolved.conflictNote)
        assertEquals(8800L, resolved.amountCents)
        assertEquals("server-latest", resolved.note)
        assertEquals(3, resolved.version)
    }

    @Test
    fun mergePulledTxn_tombstoneOverridesLocalAliveState() {
        val localAlive = sampleTxn(
            uuid = "txn-2",
            amountCents = 5000L,
            deletedAtMillis = null,
            version = 1,
        )
        val serverDeleted = sampleTxn(
            uuid = "txn-2",
            amountCents = 5000L,
            deletedAtMillis = 1_735_500_123_456L,
            version = 2,
        )

        val merged = SyncMergeLogic.mergePulledTxn(local = localAlive, incoming = serverDeleted)

        assertNotNull(merged.deletedAtMillis)
        assertEquals(1_735_500_123_456L, merged.deletedAtMillis)
        assertEquals(2, merged.version)
    }

    private fun sampleTxn(
        uuid: String,
        amountCents: Long,
        note: String = "",
        deletedAtMillis: Long? = null,
        version: Int = 1,
    ): TxnEntity = TxnEntity(
        uuid = uuid,
        serverId = 10,
        spaceId = "family",
        memberId = 1,
        memberName = "Dad",
        type = "expense",
        amountCents = amountCents,
        categoryUuid = "cat-1",
        categoryServerId = 1,
        categoryName = "奶粉",
        channelId = 1,
        channelCode = "wechat",
        channelName = "微信",
        channelInStats = true,
        occurredAtMillis = 1_735_500_000_000L,
        note = note,
        createdAtMillis = 1_735_500_000_000L,
        updatedAtMillis = 1_735_500_000_000L,
        deletedAtMillis = deletedAtMillis,
        version = version,
        serverSeq = 10L,
    )
}
