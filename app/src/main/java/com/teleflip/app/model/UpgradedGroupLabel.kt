package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup that was
 * upgraded from a basic group (slice 370).
 * TdApi.SupergroupFullInfo
 * .upgradedFromBasicGroupId was dropped
 * everywhere: the FullInfo update only
 * extracted counts and a few flags, so a
 * group with a pre-upgrade history looked
 * exactly like one created as a supergroup,
 * and a flip-phone user had no cue its
 * earlier messages and membership predate
 * the upgrade. Positive-only -- no upgrade
 * known renders nothing, so no chat is
 * falsely marked upgraded. Display only;
 * rendering it never marks anything read.
 */
object UpgradedGroupLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(wasUpgraded: Boolean): UiText? = if (wasUpgraded) UiText.resource(R.string.label_upgraded_group_upgraded_group) else null

    /** Spoken form for accessibility, or null when not upgraded. */
    fun contentDescription(wasUpgraded: Boolean): UiText? = if (wasUpgraded) UiText.resource(R.string.label_upgraded_group_upgraded_group_2) else null
}
