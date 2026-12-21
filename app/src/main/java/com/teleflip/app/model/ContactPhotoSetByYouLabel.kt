package com.teleflip.app.model

/**
 * Display label for a chat whose photo
 * the current user set for the contact
 * (slice 465). TdApi.Chat.photo
 * .isPersonal was dropped everywhere:
 * the populate path only resolved the
 * small photo file for the avatar and
 * its hasAnimation flag (slice 448), so
 * a photo Joe assigned to a contact
 * looked exactly like the contact's own
 * photo. Distinct from hasPersonalPhoto
 * (slice 398), which is the partner's
 * own personal photo from UserFullInfo.
 * Positive-only -- no photo, the
 * contact's own photo, or unknown
 * renders nothing. Display only;
 * rendering it never marks anything
 * read and never changes the photo.
 * UpdateChatPhoto re-fetches the chat,
 * so the populate path keeps it live
 * and removing the assigned photo
 * clears it on the next populate.
 */
object ContactPhotoSetByYouLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(photoByYou: Boolean): String? = if (photoByYou) " · photo set by you" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(photoByYou: Boolean): String? = if (photoByYou) "photo set by you" else null
}
