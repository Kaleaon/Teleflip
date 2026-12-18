package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CachePathsTest {
    @Test
    fun testCacheDirForFilesDirMapsFilesToCache() {
        val filesDir = File("/storage/ABCD-1234/Android/data/com.teleflip.app/files")
        assertEquals(
            File("/storage/ABCD-1234/Android/data/com.teleflip.app/cache"),
            cacheDirForFilesDir(filesDir),
        )
    }

    @Test
    fun testCacheDirForFilesDirAppendsCacheOtherwise() {
        val dir = File("/storage/ABCD-1234/Android/data/com.teleflip.app/Telegram")
        assertEquals(
            File("/storage/ABCD-1234/Android/data/com.teleflip.app/Telegram/cache"),
            cacheDirForFilesDir(dir),
        )
    }

    @Test
    fun testCacheDirForFilesDirPreservesNestedFilesPath() {
        val filesDir = File("/data/user/0/com.teleflip.app/files")
        assertEquals(File("/data/user/0/com.teleflip.app/cache"), cacheDirForFilesDir(filesDir))
    }

    @Test
    fun testMigrateInternalCacheToMovesKnownSubdirsAndTopLevelFiles() {
        val root = Files.createTempDirectory("cachepaths-test").toFile()
        try {
            val internal = File(root, "internal")
            val seedDir = File(internal, "tts")
            seedDir.mkdirs()
            val seed = File(seedDir, "seed.wav")
            seed.writeText("seed")
            val stray = File(internal, "stray.tmp")
            stray.writeText("stray")
            val target = File(root, "target")

            val moved = migrateInternalCacheTo(internal, target)

            assertTrue(moved >= 2)
            assertTrue(File(target, "tts/seed.wav").exists())
            assertEquals("seed", File(target, "tts/seed.wav").readText())
            assertTrue(File(target, "stray.tmp").exists())
            assertFalse(seed.exists())
            assertFalse(stray.exists())
            assertFalse(seedDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun testMigrateInternalCacheToSkipsMissingSource() {
        val root = Files.createTempDirectory("cachepaths-test").toFile()
        try {
            val target = File(root, "target")
            assertEquals(0, migrateInternalCacheTo(File(root, "no-such-dir"), target))
            assertFalse(target.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun testMigrateInternalCacheToKeepsExistingTargetFiles() {
        val root = Files.createTempDirectory("cachepaths-test").toFile()
        try {
            val internal = File(root, "internal")
            val seedDir = File(internal, "tts")
            seedDir.mkdirs()
            File(seedDir, "seed.wav").writeText("new")
            val target = File(root, "target")
            File(target, "tts").mkdirs()
            File(target, "tts/seed.wav").writeText("existing")

            migrateInternalCacheTo(internal, target)

            assertEquals("existing", File(target, "tts/seed.wav").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun testMigrateInternalCacheToMovesVideoNotesSubdir() {
        assertTrue(CACHE_MIGRATION_SUBDIRS.contains("video_notes"))
        val root = Files.createTempDirectory("cachepaths-videonotes").toFile()
        try {
            val internal = File(root, "internal")
            val videoNotesDir = File(internal, "video_notes")
            videoNotesDir.mkdirs()
            val note = File(videoNotesDir, "videonote_1234.mp4")
            note.writeBytes(byteArrayOf(1, 2, 3, 4))
            val target = File(root, "sd_cache")

            val moved = migrateInternalCacheTo(internal, target)

            assertEquals(1, moved)
            assertTrue(File(target, "video_notes/videonote_1234.mp4").exists())
            assertFalse(note.exists())
            assertFalse(videoNotesDir.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
