package com.teleflip.app.storage

import java.io.File

/** Internal-cache subdirectories that migrate to the SD cache dir on first use. */
internal val CACHE_MIGRATION_SUBDIRS = listOf("voice_recordings", "video_notes", "tts", "vision", "image_cache")

/**
 * Derive the SD app cache dir from the SD app files dir: a trailing `files`
 * segment becomes `cache` (`…/Android/data/<pkg>/files` → `…/cache`).
 * Any other trailing segment gets a `cache` child instead.
 */
internal fun cacheDirForFilesDir(filesDir: File): File {
    val parent = filesDir.parentFile
    return if (filesDir.name == "files" && parent != null) {
        File(parent, "cache")
    } else {
        File(filesDir, "cache")
    }
}

/**
 * Move the known cache contents from [internalCacheDir] to [target]: the
 * [CACHE_MIGRATION_SUBDIRS] subdirs plus any top-level files.
 * Best-effort — per-file failures are skipped and the source is left in
 * place. Returns the number of files moved.
 */
internal fun migrateInternalCacheTo(
    internalCacheDir: File,
    target: File,
): Int {
    if (!internalCacheDir.isDirectory) return 0
    if (!target.exists() && !target.mkdirs()) return 0
    var moved = 0
    for (name in CACHE_MIGRATION_SUBDIRS) {
        val src = File(internalCacheDir, name)
        if (src.exists()) {
            moved += moveTree(src, File(target, name))
        }
    }
    internalCacheDir.listFiles()?.forEach { file ->
        if (file.isFile) {
            val dest = File(target, file.name)
            if (!dest.exists() && moveFile(file, dest)) {
                moved++
            }
        }
    }
    return moved
}

internal fun moveTree(
    src: File,
    dest: File,
): Int {
    if (src.isFile) return if (moveFile(src, dest)) 1 else 0
    if (!src.isDirectory) return 0
    val children = src.listFiles() ?: return 0
    if (!dest.exists() && !dest.mkdirs()) return 0
    var count = 0
    for (child in children) {
        count += moveTree(child, File(dest, child.name))
    }
    if (src.listFiles().isNullOrEmpty()) {
        src.delete()
    }
    return count
}

internal fun moveFile(
    src: File,
    dest: File,
): Boolean {
    // renameTo(2) replaces an existing destination on POSIX: never
    // clobber a file that is already at the target.
    if (dest.exists()) return false
    return try {
        dest.parentFile?.mkdirs()
        // CREATE_NEW is non-replacing even if another writer raced the exists check.
        java.nio.file.Files.copy(src.toPath(), dest.toPath())
        // Verify exact bytes with bounded streaming buffers before removing cache source.
        val identical = src.inputStream().buffered().use { source ->
            dest.inputStream().buffered().use { target ->
                val a = ByteArray(8192)
                val b = ByteArray(8192)
                var matches = true
                while (matches) {
                    val n = source.read(a)
                    val m = target.read(b)
                    if (n != m) { matches = false; break }
                    if (n < 0) break
                    for (i in 0 until n) if (a[i] != b[i]) { matches = false; break }
                }
                matches
            }
        }
        identical && src.delete()
    } catch (ignored: Exception) {
        false
    }
}
