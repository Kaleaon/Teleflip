package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a published
 * business location (slice 475).
 * TDLib carries it on
 * `TdApi.UserFullInfo.businessInfo`
 * (`location`, a BusinessLocation
 * with address and coordinates);
 * only the presence of business
 * info (slice 396), of a start page
 * (slice 473), and of opening hours
 * (slice 474) were folded, so a
 * business that publishes where it
 * is looked exactly like one that
 * does not, and a flip-phone user
 * had no cue a location exists
 * before opening the chat. The
 * model stores only whether a
 * location is published, so other
 * chats stay unmarked; the address
 * and coordinates are never stored.
 * Slice 500 folds which detail is
 * published (address, map pin, or
 * both): presence alone never said
 * whether the business gave a
 * readable address, a pin to open,
 * or both. The address text and
 * coordinates themselves are still
 * never stored. Display only;
 * rendering it never marks
 * anything read.
 */
object BusinessLocationLabel {
    /**
     * Packed state for ChatModel.businessLocationState:
     * 0 none, 1 published (detail unknown, e.g. a legacy
     * cache), 2 address only, 3 map pin only, 4 both.
     * Detail codes: 0 unknown, 1 address, 2 pin, 3 both.
     */
    fun stateOf(
        hasBusinessLocation: Boolean,
        hasAddress: Boolean,
        hasCoordinates: Boolean,
    ): Int =
        when {
            !hasBusinessLocation -> 0
            hasAddress && hasCoordinates -> 4
            hasAddress -> 2
            hasCoordinates -> 3
            else -> 1
        }

    /** Packed state from a cached detail code (0 unknown, 1 address, 2 pin, 3 both). */
    fun stateOfDetail(
        hasBusinessLocation: Boolean,
        detailCode: Int,
    ): Int =
        when {
            !hasBusinessLocation -> 0
            detailCode in 1..3 -> detailCode + 1
            else -> 1
        }

    /** Detail code (0 unknown, 1 address, 2 pin, 3 both) from a packed state. */
    fun detailCodeOf(businessLocationState: Int): Int = if (businessLocationState in 2..4) businessLocationState - 1 else 0

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasBusinessLocation: Boolean): UiText? =
        if (hasBusinessLocation) {
            UiText.resource(R.string.label_business_location_business_location)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessLocation: Boolean): UiText? =
        if (hasBusinessLocation) {
            UiText.resource(R.string.label_business_location_business_location_2)
        } else {
            null
        }

    /** Meta-line suffix for the published detail kind (slice 500), or null when unknown. */
    fun detailMetaSuffix(detailCode: Int): UiText? =
        when (detailCode) {
            1 -> UiText.resource(R.string.label_business_location_business_address_published)
            2 -> UiText.resource(R.string.label_business_location_business_map_pin_published)
            3 -> UiText.resource(R.string.label_business_location_business_address_and_map_pin)
            else -> null
        }

    /** Spoken detail form for accessibility, or null when unknown. */
    fun detailContentDescription(detailCode: Int): UiText? =
        when (detailCode) {
            1 -> UiText.resource(R.string.label_business_location_business_address_published_2)
            2 -> UiText.resource(R.string.label_business_location_business_map_pin_published_2)
            3 -> UiText.resource(R.string.label_business_location_business_address_and_map_pin_2)
            else -> null
        }
}
