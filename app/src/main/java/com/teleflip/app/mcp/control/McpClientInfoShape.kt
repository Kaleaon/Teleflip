package com.teleflip.app.mcp.control

/**
 * The JSON-RPC error for malformed "initialize" clientInfo
 * inner members beyond name/version, or null when they may
 * answer. clientInfo's name/version were judged, but its
 * remaining Implementation members were never read, so a
 * numeric title/websiteUrl or malformed icons passed the
 * handshake untouched -- the same present-but-wrong class
 * the client side rejects in serverInfo. title/websiteUrl
 * when present must be strings. icons arrives as shape:
 * [iconsIsArray] null when missing (tolerated), false when
 * present as anything but an array, true when an array;
 * each entry of [icons] is one icon's present members (a
 * null entry is a non-object icon), with sizes already
 * unfolded to a list when it arrived as an array. An icon's
 * src/mimeType when present must be strings, sizes when
 * present an array of strings, and theme when present
 * "light" or "dark". Unknown icon members stay tolerated.
 */
internal fun mcpClientInfoError(
    clientTitle: Any?,
    clientWebsiteUrl: Any?,
    iconsIsArray: Boolean?,
    icons: List<Map<String, Any?>?> = emptyList(),
): Pair<Int, String>? {
    if (clientTitle != null && clientTitle !is String) {
        return -32602 to "invalid clientInfo.title"
    }
    if (clientWebsiteUrl != null && clientWebsiteUrl !is String) {
        return -32602 to "invalid clientInfo.websiteUrl"
    }
    if (iconsIsArray == false) return -32602 to "invalid clientInfo.icons"
    for (icon in icons) {
        mcpClientIconError(icon)?.let { return it }
    }
    return null
}

private fun mcpClientIconError(icon: Map<String, Any?>?): Pair<Int, String>? {
    if (icon == null) return -32602 to "invalid clientInfo.icons"
    for (member in listOf("src", "mimeType")) {
        val value = icon[member]
        if (value != null && value !is String) {
            return -32602 to "invalid clientInfo.icons.$member"
        }
    }
    val sizes = icon["sizes"]
    if (sizes != null && (sizes !is List<*> || sizes.any { it !is String })) {
        return -32602 to "invalid clientInfo.icons.sizes"
    }
    val theme = icon["theme"] ?: return null
    if (theme != "light" && theme != "dark") {
        return -32602 to "invalid clientInfo.icons.theme"
    }
    return null
}

/** Throw [mcpClientInfoError] as [IllegalArgumentException]
 * (invalid params, -32602 via [mcpDispatchErrorCode]) when
 * the clientInfo inner members are malformed; return when
 * they may answer. */
internal fun mcpRequireClientInfo(
    clientTitle: Any?,
    clientWebsiteUrl: Any?,
    iconsIsArray: Boolean?,
    icons: List<Map<String, Any?>?> = emptyList(),
) {
    mcpClientInfoError(clientTitle, clientWebsiteUrl, iconsIsArray, icons)?.let {
        throw IllegalArgumentException(it.second)
    }
}
