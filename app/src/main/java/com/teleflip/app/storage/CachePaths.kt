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
    if (dest.exists()) return false
    val parent = dest.parentFile ?: return false
    var temp: File? = null
    return try {
        parent.mkdirs()
        val staging = File.createTempFile(".cache-move-", ".tmp", parent)
        temp = staging
        src.copyTo(staging, overwrite = true)
        if (!fileDigest(src).contentEquals(fileDigest(staging))) return false
        // No REPLACE_EXISTING: a concurrent destination is preserved.
        java.nio.file.Files.move(staging.toPath(), dest.toPath())
        src.delete()
    } catch (ignored: Exception) {
        false
    } finally {
        temp?.delete()
    }
}

private fun fileDigest(file: File): ByteArray {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(8192)
        var count = input.read(buffer)
        while (count >= 0) {
            digest.update(buffer, 0, count)
            count = input.read(buffer)
        }
    }
    return digest.digest()
}
