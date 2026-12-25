package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ChatCacheSnapshotFailurePolicyTest {
    @Test
    fun enospcMessagesAreStorageFull() {
        // Dec 24 2026 regression: both snapshot writers filed this
        // exact failure seconds apart on a full volume.
        assertTrue(
            ChatCacheSnapshotFailurePolicy.isStorageFull(
                "write failed: ENOSPC (No space left on device)",
            ),
        )
        assertTrue(ChatCacheSnapshotFailurePolicy.isStorageFull("No space left on device"))
        assertFalse(ChatCacheSnapshotFailurePolicy.isStorageFull("Permission denied"))
        assertFalse(ChatCacheSnapshotFailurePolicy.isStorageFull(null as String?))
    }

    @Test
    fun genericIoErrorAndWrappedCauseAreStorageFull() {
        // Dec 24 2026, 20:19 CST regression: the full SD volume
        // refused both tmp-file creates with only a generic
        // "(I/O error)" suffix, five reports in 34 s.
        assertTrue(
            ChatCacheSnapshotFailurePolicy.isStorageFull(
                "/storage/4988-13FE/Android/data/com.teleflip.app/cache/chats.jsonl.tmp (I/O error)",
            ),
        )
        // The errno text can ride on the wrapped cause while the
        // top message says nothing classifiable.
        val wrapped = IOException("snapshot write failed", IOException("write failed: ENOSPC"))
        assertTrue(ChatCacheSnapshotFailurePolicy.isStorageFull(wrapped))
        assertFalse(ChatCacheSnapshotFailurePolicy.isStorageFull(IOException("Permission denied")))
        assertFalse(ChatCacheSnapshotFailurePolicy.isStorageFull(null as Throwable?))
        // A cause cycle must terminate, not hang the writer.
        val a = IOException("a")
        val b = IOException("b")
        a.initCause(b)
        b.initCause(a)
        assertFalse(ChatCacheSnapshotFailurePolicy.isStorageFull(a))
    }

    @Test
    fun failureDetailCarriesTheCauseChain() {
        val wrapped = IOException("snapshot write failed", IOException("write failed: ENOSPC"))
        assertEquals(
            "IOException: snapshot write failed <- caused by IOException: write failed: ENOSPC",
            ChatCacheSnapshotFailurePolicy.failureDetail(wrapped),
        )
        assertEquals(
            "IOException: plain",
            ChatCacheSnapshotFailurePolicy.failureDetail(IOException("plain")),
        )
    }

    @Test
    fun attemptBacksOffAfterStorageFullFailure() {
        val failedAt = 1_000_000L
        assertTrue(ChatCacheSnapshotFailurePolicy.shouldAttempt(0L, failedAt))
        assertFalse(ChatCacheSnapshotFailurePolicy.shouldAttempt(failedAt, failedAt + 3_000L))
        assertFalse(
            ChatCacheSnapshotFailurePolicy.shouldAttempt(
                failedAt,
                failedAt + ChatCacheSnapshotFailurePolicy.RETRY_INTERVAL_MS - 1L,
            ),
        )
        assertTrue(
            ChatCacheSnapshotFailurePolicy.shouldAttempt(
                failedAt,
                failedAt + ChatCacheSnapshotFailurePolicy.RETRY_INTERVAL_MS,
            ),
        )
    }

    @Test
    fun reportIsCoalescedAcrossBothWriters() {
        val reportedAt = 1_000_000L
        assertTrue(ChatCacheSnapshotFailurePolicy.shouldReport(0L, reportedAt))
        // The second writer failing 3 s later must not file again.
        assertFalse(ChatCacheSnapshotFailurePolicy.shouldReport(reportedAt, reportedAt + 3_000L))
        assertTrue(
            ChatCacheSnapshotFailurePolicy.shouldReport(
                reportedAt,
                reportedAt + ChatCacheSnapshotFailurePolicy.REPORT_INTERVAL_MS,
            ),
        )
    }
}
