// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.util.Locale

private val FOLDER_TELEGRAM_HOSTS = setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")
private val FOLDER_SLUG_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")

/**
 * Pure URL parsing, normalization, shareability checks, label formatting, and
 * TDLib error mapping for shareable chat folder invite links.
 *
 * Free of Android and TDLib imports so all parsing and formatting logic runs
 * in fast JVM unit tests.
 */
object ChatFolderInvitePolicy {
    /**
     * Extract the validated slug from a Telegram shareable chat folder link:
     * - `t.me/addlist/<slug>`, `telegram.me/addlist/<slug>` (with or without scheme / `www.`)
     * - `tg://addlist?slug=<slug>`
     */
    fun extractSlug(raw: String?): String? {
        val url = raw?.trim().orEmpty()
        val isInvalid = url.isEmpty() || url.any { it.isWhitespace() }
        return when {
            isInvalid -> null
            url.startsWith("tg://", ignoreCase = true) -> extractTgAddlistSlug(url)
            else -> extractHttpAddlistSlug(url)
        }
    }

    /**
     * Parse [raw] and return the canonical `https://t.me/addlist/<slug>` URL,
     * or `null` when [raw] is not a valid shareable chat folder invite link.
     */
    fun parseInviteLink(raw: String?): String? {
        val slug = extractSlug(raw) ?: return null
        return "https://t.me/addlist/$slug"
    }

    /**
     * True when [raw] targets a Telegram `addlist` route (`t.me/addlist...`,
     * `telegram.me/addlist...`, or `tg://addlist...`), even if malformed or
     * missing a slug, so callers show an in-app error instead of falling
     * through to the external browser.
     */
    fun isFolderInviteRoute(raw: String?): Boolean {
        val url = raw?.trim().orEmpty()
        if (url.isEmpty() || url.any { it.isWhitespace() }) return false
        return if (url.startsWith("tg://", ignoreCase = true)) {
            tgHostOf(url) == "addlist"
        } else {
            isHttpAddlistRoute(url)
        }
    }

    /** Strip scheme prefix for compact display on small flip-phone screens. */
    fun displayUrl(inviteLink: String): String {
        val trimmed = inviteLink.trim()
        return trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("HTTPS://")
            .removePrefix("HTTP://")
    }

    /** Format compact card subtitle such as `t.me/addlist/workTeam26 · 4 chats`. */
    fun formatLinkSummary(
        inviteLink: String,
        chatCount: Int,
    ): String {
        val count = chatCount.coerceAtLeast(0)
        val noun = if (count == 1) "chat" else "chats"
        return "${displayUrl(inviteLink)} · $count $noun"
    }

    /**
     * Check whether [folder] satisfies TDLib's shareable folder eligibility rules.
     * Returns a user-facing plain-text explanation when ineligible, or `null` if eligible.
     */
    fun checkShareabilityIssue(folder: ChatFolderModel): String? {
        val hasCategoryRules = folder.rules.hasAnyCategoryInclusion()
        val hasExcludeRules = folder.rules.excludeMuted || folder.rules.excludeRead || folder.rules.excludeArchived
        val hasExcludedChats = folder.excludedChatIds.isNotEmpty()
        return if (hasCategoryRules || hasExcludeRules || hasExcludedChats) {
            "Folders with chat type or exclude rules cannot be shared. Remove category and exclude rules, " +
                "then include specific groups or channels to share this folder."
        } else {
            null
        }
    }

    /** Explanation shown when TDLib reports no shareable chats in a folder. */
    fun noShareableChatsMessage(): String {
        return "No shareable chats in this folder. Only groups and channels you can invite others to can be shared."
    }

    /** Map TDLib folder invite errors to concise plain-text keypad messages. */
    fun formatError(rawError: String?): String {
        val trimmed = rawError?.trim().orEmpty()
        if (trimmed.isEmpty()) return "Could not complete folder link action."
        val upper = trimmed.uppercase(Locale.US)
        val mapped = FOLDER_INVITE_ERROR_MESSAGES.firstOrNull { (keys, _) -> keys.any { upper.contains(it) } }?.second
        return mapped ?: TdlibErrorPolicy.formatUserError(0, trimmed, "Could not complete folder link action.")
    }
}

private val FOLDER_INVITE_ERROR_MESSAGES =
    listOf(
        listOf("INVITE_SLUG_EXPIRED", "INVITE_HASH_EXPIRED") to
            "This folder invite link has expired or was revoked.",
        listOf("INVITE_SLUG_EMPTY", "INVITE_SLUG_INVALID", "INVITE_HASH_INVALID", "INVALID_LINK") to
            "This folder invite link is invalid or malformed.",
        listOf("CHATLISTS_TOO_MUCH", "FILTERS_TOO_MUCH") to
            "You have reached the maximum number of chat folders.",
        listOf("CHATLIST_INVITES_TOO_MUCH") to
            "You have reached the maximum number of invite links for this folder.",
        listOf("CHANNELS_TOO_MUCH") to
            "You have joined the maximum number of groups and channels.",
        listOf("FILTER_NOT_SUPPORTED", "CHATLIST_NOT_SHAREABLE") to
            "This folder cannot be shared. Remove chat type and exclude rules, and include only shareable groups or channels.",
        listOf("CHAT_ADMIN_REQUIRED", "CHAT_WRITE_FORBIDDEN") to
            "You need permission to invite users to share one or more chats in this folder.",
        listOf("USER_ALREADY_PARTICIPANT") to
            "You have already joined all chats in this folder.",
        listOf("NOT_FOUND", "INVALID") to
            "This folder invite link is invalid or no longer exists.",
    )

private fun extractTgAddlistSlug(url: String): String? {
    if (tgHostOf(url) != "addlist") return null
    val query = url.substringAfter('?', "").substringBefore('#')
    val slug = queryParam(query, "slug")?.trim().orEmpty()
    return if (FOLDER_SLUG_PATTERN.matches(slug)) slug else null
}

private fun extractHttpAddlistSlug(url: String): String? {
    val scheme = if (url.contains("://")) url.substringBefore("://").lowercase(Locale.US) else ""
    if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") return null
    val rest = url.substringAfter("://", url)
    if (httpHostOf(rest) !in FOLDER_TELEGRAM_HOSTS) return null
    val segments = pathSegmentsOf(rest)
    val isAddlist = segments.size == 2 && segments[0].equals("addlist", ignoreCase = true)
    val slug = if (isAddlist) segments[1] else ""
    return if (isAddlist && FOLDER_SLUG_PATTERN.matches(slug)) slug else null
}

private fun isHttpAddlistRoute(url: String): Boolean {
    val scheme = if (url.contains("://")) url.substringBefore("://").lowercase(Locale.US) else ""
    if (scheme.isNotEmpty() && scheme != "http" && scheme != "https") return false
    val rest = url.substringAfter("://", url)
    if (httpHostOf(rest) !in FOLDER_TELEGRAM_HOSTS) return false
    val first = pathSegmentsOf(rest).firstOrNull().orEmpty()
    return first.equals("addlist", ignoreCase = true)
}

private fun tgHostOf(url: String): String =
    url
        .substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .lowercase(Locale.US)

private fun httpHostOf(rest: String): String =
    rest
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringAfter('@')
        .substringBefore(':')
        .lowercase(Locale.US)

private fun pathSegmentsOf(rest: String): List<String> =
    rest
        .substringAfter('/', "")
        .substringBefore('?')
        .substringBefore('#')
        .split('/')
        .filter { it.isNotEmpty() }

private fun queryParam(
    query: String,
    name: String,
): String? {
    if (query.isEmpty()) return null
    return query
        .split('&')
        .firstNotNullOfOrNull { pair ->
            val key = pair.substringBefore('=')
            if (key.equals(name, ignoreCase = true)) pair.substringAfter('=', "") else null
        }
}
