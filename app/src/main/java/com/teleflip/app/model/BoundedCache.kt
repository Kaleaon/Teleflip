// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Least-recently-used bounded cache for the 48 MiB heap
 * (bug-report triage Dec 12 2026, heap family #145/#146, slice 3).
 *
 * TelegramManager's lookup caches were plain ConcurrentHashMaps
 * with no size bound: every `updateUser` TDLib fired inserted a
 * full TdApi.User (names, phone, photo objects) into userCache
 * for the life of the process, and the premium/phone/chat-id/
 * forum-topic side caches grew the same way. On an account with
 * thousands of seen users that is unbounded retention on a heap
 * that died nine times in one morning with single-digit bytes
 * free — every entry is re-fetchable from TDLib on demand, so
 * none of it needs to be kept forever.
 *
 * Access-order eviction: reading or writing an entry makes it
 * most-recently-used; inserting past [maxEntries] drops the
 * least-recently-used entries. All operations are synchronized —
 * TDLib's update thread and UI coroutines hit these concurrently,
 * and the critical sections are single map operations.
 */
class BoundedCache<K, V>(
    private val maxEntries: Int,
    private val onEvict: ((K, V) -> Unit)? = null,
) {
    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val entries =
        object : LinkedHashMap<K, V>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean {
                val shouldRemove = size > maxEntries
                if (shouldRemove) {
                    onEvict?.invoke(eldest.key, eldest.value)
                }
                return shouldRemove
            }
        }

    @Synchronized
    operator fun get(key: K): V? = entries[key]

    @Synchronized
    operator fun set(
        key: K,
        value: V,
    ) {
        entries[key] = value
    }

    /**
     * Atomically update the value for [key] if present, returning the
     * resulting value or null when [key] is absent.
     */
    @Synchronized
    fun updateIfPresent(
        key: K,
        transform: (V) -> V,
    ): V? {
        val existing = entries[key] ?: return null
        val updated = transform(existing)
        if (updated !== existing) {
            entries[key] = updated
        }
        return updated
    }

    /**
     * Set-style insert for dedupe guards: returns true when [key]
     * was absent (and is now recorded), false when already present.
     * A present key is refreshed to most-recently-used, matching
     * the access-order eviction of [get].
     */
    @Synchronized
    fun add(
        key: K,
        value: V,
    ): Boolean {
        if (entries.containsKey(key)) {
            entries[key]
            return false
        }
        entries[key] = value
        return true
    }

    /**
     * Rewrite every value in place (ConcurrentHashMap.replaceAll
     * analogue, for the custom-emoji file-path refresh). Iteration
     * order is untouched: replacing a value in an access-order
     * LinkedHashMap does not count as an access, so LRU order is
     * preserved.
     */
    @Synchronized
    fun replaceAll(transform: (K, V) -> V) {
        for (entry in entries.entries) {
            entry.setValue(transform(entry.key, entry.value))
        }
    }

    @Synchronized
    fun remove(key: K): V? = entries.remove(key)

    @Synchronized
    fun containsKey(key: K): Boolean = entries.containsKey(key)

    @Synchronized
    fun clear() {
        entries.clear()
    }

    @Synchronized
    fun snapshot(): Map<K, V> = LinkedHashMap(entries)

    @Synchronized
    fun size(): Int = entries.size
}

/**
 * Least-recently-used bounded set backed by [BoundedCache].
 *
 * Thread-safe via [BoundedCache]'s synchronization: [add] returns
 * `true` only when [element] was absent (preserving deduplication
 * semantics) while refreshing present entries and evicting the
 * least-recently-used entries past [maxEntries].
 */
class BoundedSet<E>(
    maxEntries: Int,
) {
    private val cache = BoundedCache<E, Unit>(maxEntries)

    fun add(element: E): Boolean = cache.add(element, Unit)

    operator fun contains(element: E): Boolean = cache.containsKey(element)

    fun clear() {
        cache.clear()
    }

    fun size(): Int = cache.size()
}
