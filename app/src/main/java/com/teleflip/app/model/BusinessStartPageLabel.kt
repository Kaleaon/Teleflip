package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a business start
 * page (slice 473). TDLib carries it
 * on `TdApi.UserFullInfo.businessInfo`
 * (`startPage`); only the presence of
 * business info was folded (slice
 * 396), so a business that set up a
 * start page looked exactly like one
 * with plain location/hours info, and
 * a flip-phone user had no cue the
 * page exists before opening the
 * chat. The model stores only whether
 * one is set, so other chats stay
 * unmarked. Slice 495 also folds the
 * page title (`startPage.title`),
 * dropped until now: presence said a
 * page exists, never what it greets
 * with. Slice 496 also folds the
 * page message (`startPage.message`),
 * dropped until now: the title said
 * what it greets with, never the
 * message under it. Slice 509 also
 * folds the page sticker presence
 * (`startPage.sticker`), dropped
 * until now; the sticker itself is
 * never stored or shown.
 * Positive-only -- unknown, no
 * start page, or a blank
 * title/message renders nothing.
 * Display only;
 * rendering it never marks anything
 * read or opens the page.
 */
object BusinessStartPageLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessStartPage: Boolean): UiText? =
        if (hasBusinessStartPage) {
            UiText.resource(R.string.label_business_start_page_business_start_page)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessStartPage: Boolean): UiText? =
        if (hasBusinessStartPage) {
            UiText.resource(R.string.label_business_start_page_business_start_page_2)
        } else {
            null
        }

    /** Stored title: trimmed, one line. */
    fun normalize(title: String?): String = title?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    /** Meta-line suffix for the page title, or null. */
    fun titleMetaSuffix(businessStartPageTitle: String): UiText? {
        return titleContentDescription(businessStartPageTitle)?.let { UiText.resource(R.string.label_meta_suffix, it) }
    }

    /** Spoken form for the page title, or null when silent. */
    fun titleContentDescription(businessStartPageTitle: String): UiText? =
        normalize(businessStartPageTitle)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_business_start_page_start_page_title, it) }

    /** Meta-line suffix for the page message, or null. */
    fun messageMetaSuffix(businessStartPageMessage: String): UiText? {
        return messageContentDescription(businessStartPageMessage)?.let { UiText.resource(R.string.label_meta_suffix, it) }
    }

    /** Meta-line suffix when the page carries a sticker, or null. */
    fun stickerMetaSuffix(hasStartPageSticker: Boolean): UiText? =
        if (hasStartPageSticker) {
            UiText.resource(R.string.label_business_start_page_start_page_sticker)
        } else {
            null
        }

    /** Spoken form for the page sticker, or null when silent. */
    fun stickerContentDescription(hasStartPageSticker: Boolean): UiText? =
        if (hasStartPageSticker) {
            UiText.resource(R.string.label_business_start_page_start_page_sticker_2)
        } else {
            null
        }

    /** Spoken form for the page message, or null when silent. */
    fun messageContentDescription(businessStartPageMessage: String): UiText? =
        normalize(businessStartPageMessage)
            .takeIf { it.isNotEmpty() }
            ?.let { UiText.resource(R.string.label_business_start_page_start_page_message, it) }
}
