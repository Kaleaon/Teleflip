package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
        assertFalse(ChatCacheSnapshotFailurePolicy.isStorageFull(null))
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
