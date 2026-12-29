// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.content.SharedPreferences

/**
 * Persists up to [MAX_RECENT_QUERIES] unique non-blank global search queries
 * in most-recent-first order using TeleFlip's shared preferences store.
 */
class RecentSearchQueryStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    fun getRecentQueries(): List<String> {
        val raw = prefs.getString(KEY_RECENT_QUERIES, null).orEmpty()
        if (raw.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<String>()
        for (line in raw.split(DELIMITER)) {
            val cleaned = line.trim()
            if (cleaned.isNotEmpty() && seen.add(cleaned.lowercase())) {
                result.add(cleaned)
                if (result.size >= MAX_RECENT_QUERIES) break
            }
        }
        return result
    }

    fun recordQuery(query: String) {
        val normalized = query.trim().replace('\n', ' ').replace('\r', ' ').trim()
        if (normalized.isEmpty()) return
        val updated =
            buildList {
                add(normalized)
                for (existing in getRecentQueries()) {
                    if (!existing.equals(normalized, ignoreCase = true)) {
                        add(existing)
                    }
                }
            }.take(MAX_RECENT_QUERIES)
        prefs.edit().putString(KEY_RECENT_QUERIES, updated.joinToString(DELIMITER.toString())).apply()
    }

    fun removeQuery(query: String): Boolean {
        val normalized = query.trim().replace('\n', ' ').replace('\r', ' ').trim()
        if (normalized.isEmpty()) return false
        val existing = getRecentQueries()
        val updated = existing.filterNot { it.equals(normalized, ignoreCase = true) }
        if (updated.size == existing.size) return false
        if (updated.isEmpty()) {
            prefs.edit().remove(KEY_RECENT_QUERIES).apply()
        } else {
            prefs.edit().putString(KEY_RECENT_QUERIES, updated.joinToString(DELIMITER.toString())).apply()
        }
        return true
    }

    fun clear() {
        prefs.edit().remove(KEY_RECENT_QUERIES).apply()
    }

    companion object {
        const val PREFS_NAME = "teleflip_prefs"
        const val KEY_RECENT_QUERIES = "recent_search_queries"
        const val MAX_RECENT_QUERIES = 5
        private const val DELIMITER = '\n'
    }
}
