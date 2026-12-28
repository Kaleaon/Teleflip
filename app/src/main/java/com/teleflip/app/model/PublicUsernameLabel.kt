package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat's public @username.
 * `TdApi.Supergroup.usernames` (slice 331) and,
 * for direct chats, `TdApi.User.usernames`
 * (slice 347) feed the same chat field, so the
 * chat list hints which public handle a group,
 * channel or person answers to. Only the first
 * active username renders; private chats/users
 * stay silent. Slice 460 also flags a collectible
 * (Fragment) username from the same object:
 * only its presence renders, never the names.
 * Slice 461 likewise flags a disabled username
 * from the same object, presence only.
 * Slice 462 secondary username lives in
 * SecondaryUsernameLabel, presence only.
 * Display only; rendering it never marks read.
 */
object PublicUsernameLabel {
    /** First usable active username, without @, or "". */
    fun normalize(activeUsernames: Array<String>?): String =
        activeUsernames
            ?.asSequence()
            ?.map { it.trim().removePrefix("@") }
            ?.firstOrNull { it.isNotEmpty() && it.none(Char::isWhitespace) }
            ?: ""

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(publicUsername: String): UiText? =
        normalize(arrayOf(publicUsername))
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_public_username_value, it) }

    /** Spoken form for accessibility, or null when private. */
    fun contentDescription(publicUsername: String): UiText? =
        normalize(arrayOf(publicUsername))
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_public_username_public_username, it) }

    /** True when a usable collectible username exists. */
    fun hasCollectible(collectibleUsernames: Array<String>?): Boolean = normalize(collectibleUsernames).isNotEmpty()

    /** Meta-line suffix for a collectible username, or null. */
    fun collectibleMetaSuffix(hasCollectibleUsername: Boolean): UiText? =
        if (hasCollectibleUsername) {
            UiText.resource(R.string.label_public_username_collectible_username)
        } else {
            null
        }

    /** Spoken form for a collectible username, or null. */
    fun collectibleContentDescription(hasCollectibleUsername: Boolean): UiText? =
        if (hasCollectibleUsername) {
            UiText.resource(R.string.label_public_username_has_a_collectible_username)
        } else {
            null
        }

    /** True when a usable disabled username exists. */
    fun hasDisabled(disabledUsernames: Array<String>?): Boolean = normalize(disabledUsernames).isNotEmpty()

    /** Meta-line suffix for a disabled username, or null. */
    fun disabledMetaSuffix(hasDisabledUsername: Boolean): UiText? =
        if (hasDisabledUsername) {
            UiText.resource(R.string.label_public_username_disabled_username)
        } else {
            null
        }

    /** Spoken form for a disabled username, or null. */
    fun disabledContentDescription(hasDisabledUsername: Boolean): UiText? =
        if (hasDisabledUsername) {
            UiText.resource(R.string.label_public_username_has_a_disabled_username)
        } else {
            null
        }
}
