package com.teleflip.app.model

/**
 * Two-tier memory-trim eviction policy for 512 MB–1 GB Android Go
 * flip phones (48 MiB Dalvik heap).
 *
 * - Tier 1 ([TRIM_HEAVY_CACHE_LEVEL], `TRIM_MEMORY_RUNNING_LOW`):
 *   Evict heavy re-fetchable caches (Coil bitmaps, Lottie vector
 *   compositions, `FallbackMediaResolver` resolved paths, and large
 *   in-memory Telegram caches such as forum topics, group members,
 *   users, notification settings, message effects, custom emojis, and
 *   inline bots) while keeping lightweight lookup maps warm.
 * - Tier 2 ([TRIM_LOOKUP_CACHE_LEVEL], `TRIM_MEMORY_RUNNING_CRITICAL`
 *   and `TRIM_MEMORY_UI_HIDDEN` / higher):
 *   Evict remaining re-fetchable lookup and path caches while
 *   preserving user drafts, active download state, and on-disk
 *   `ChatCacheStore` files.
 */
object MemoryTrimPolicy {
    /** `ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW`. */
    const val TRIM_HEAVY_CACHE_LEVEL: Int = 10

    /** `ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL`. */
    const val TRIM_LOOKUP_CACHE_LEVEL: Int = 15

    fun shouldClearHeavyCaches(level: Int): Boolean = level >= TRIM_HEAVY_CACHE_LEVEL

    fun shouldClearLookupCaches(level: Int): Boolean = level >= TRIM_LOOKUP_CACHE_LEVEL
}
