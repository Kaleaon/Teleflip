package com.teleflip.app.model

/**
 * Image-cache caps for the 48 MiB heap (bug-report triage
 * Dec 12 2026, heap family #145/#146): TeleFlip 1.1.6 died six
 * times in one morning on Joe's SC3218 within minutes of
 * connecting, every dying allocation a few KB with ~1-3 KB free —
 * retention pinning the heap near-full, not one big allocation.
 *
 * The audit found Coil's ImageLoader built with no memory-cache
 * cap at all, so Coil's default applied: 25% of the heap, about
 * 12 MiB of retained bitmaps on this phone — a quarter of
 * everything, held indefinitely, for avatars and thumbnails a
 * 240px keypad screen re-decodes from disk in milliseconds.
 * The disk cache was likewise uncapped (Coil default: 2% of the
 * volume).
 *
 * The bound: memory cache is a twelfth of the heap, clamped to
 * [MIN_MEMORY_CACHE_BYTES]..[MAX_MEMORY_CACHE_BYTES] — 4 MiB on
 * the SC3218's 48 MiB heap, never more than 6 MiB on a bigger
 * phone. Disk cache is a flat [DISK_CACHE_BYTES]. Under memory
 * pressure (onTrimMemory at RUNNING_LOW or worse) the memory
 * cache clears outright: bitmaps are re-decodable, the process
 * is not.
 */
object ImageCachePolicy {
    const val MIN_MEMORY_CACHE_BYTES: Long = 1L * 1024 * 1024
    const val MAX_MEMORY_CACHE_BYTES: Long = 6L * 1024 * 1024
    const val DISK_CACHE_BYTES: Long = 32L * 1024 * 1024

    /** ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW. */
    const val TRIM_CLEAR_LEVEL: Int = 10

    fun memoryCacheBytes(maxHeapBytes: Long): Long = (maxHeapBytes / 12).coerceIn(MIN_MEMORY_CACHE_BYTES, MAX_MEMORY_CACHE_BYTES)

    fun shouldClearOnTrim(level: Int): Boolean = level >= TRIM_CLEAR_LEVEL
}
