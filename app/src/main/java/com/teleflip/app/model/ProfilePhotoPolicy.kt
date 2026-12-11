package com.teleflip.app.model

/**
 * Own profile photo change (parity queue C12).
 *
 * TeleFlip could edit name, bio and username but had no way to
 * set or remove the account's own profile photo. The photo is
 * picked through the same Storage Access Framework route as
 * the group photo (no storage permission), copied into the
 * cache, and handed to TDLib SetProfilePhoto as the main
 * photo (isPublic = false, so the existing profile-photo
 * privacy setting keeps deciding who sees it; the public
 * fallback photo is a separate, later step). Removal deletes
 * the current photo by the id TDLib reports on the account,
 * so it is only offered when that id is known.
 */
object ProfilePhotoPolicy {
    /** True when TDLib reports a current profile photo. */
    fun hasPhoto(profilePhotoId: Long): Boolean = profilePhotoId != 0L

    /** Settings button label, naming the action that will happen. */
    fun settingsLabel(profilePhotoId: Long): String =
        if (hasPhoto(profilePhotoId)) {
            "🖼️ Profile Photo: Change or Remove"
        } else {
            "🖼️ Profile Photo: Set One"
        }

    /** Picker row in the profile-photo menu. */
    fun pickLabel(profilePhotoId: Long): String =
        if (hasPhoto(profilePhotoId)) {
            "🖼️ Change Profile Photo..."
        } else {
            "🖼️ Set Profile Photo..."
        }

    /**
     * Removal needs the current photo's id for
     * DeleteProfilePhoto; without one there is nothing
     * TeleFlip can honestly offer to delete.
     */
    fun canRemove(profilePhotoId: Long): Boolean = hasPhoto(profilePhotoId)

    /** Plain-words confirm before the current photo is deleted. */
    fun removeConfirmMessage(): String =
        "Remove your current profile photo? " +
            "People will see your initials instead until you set a new one."
}
