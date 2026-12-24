// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class ChatCacheReplacementTest {
    @Test
    fun failedReplacementReportsErrorAndPreservesExistingTarget() {
        val root = Files.createTempDirectory("chat-cache-replacement").toFile()
        try {
            val target = File(root, ChatCacheStore.CHATS_FILE)
            check(target.mkdir())
            val sentinel = File(target, "keep")
            sentinel.writeText("existing data")

            try {
                ChatCacheStore(root).saveChats(emptyList<CachedChat>())
                fail("Expected IOException when replacing a nonempty directory")
            } catch (_: IOException) {
                // The write must fail rather than report a completed snapshot.
            }

            assertEquals("existing data", sentinel.readText())
            assertFalse(File(root, "${ChatCacheStore.CHATS_FILE}.tmp").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
