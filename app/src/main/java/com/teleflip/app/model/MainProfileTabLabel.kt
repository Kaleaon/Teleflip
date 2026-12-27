package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a profile whose main
 * tab is not Posts (slice 384). TdApi
 * .UserFullInfo.mainProfileTab and TdApi
 * .SupergroupFullInfo.mainProfileTab were
 * dropped everywhere: the FullInfo updates
 * only extracted a few flags, so a person
 * or channel who deliberately set their
 * profile to open on gifts, media or
 * music looked exactly like a default
 * Posts profile, and a flip-phone user
 * had no cue where the profile leads.
 * The model stores a code (0 unknown or
 * Posts, 1 gifts, 2 media, 3 files,
 * 4 links, 5 voice, 6 gifs, 7 music);
 * only the deliberate non-Posts choices
 * render, so default profiles stay
 * unmarked. Display only; rendering it
 * never marks anything read or changes
 * the tab.
 */
object MainProfileTabLabel {
    /** Model code for a TdApi.ProfileTab. */
    fun stateOf(tab: TdApi.ProfileTab?): Int =
        when (tab) {
            is TdApi.ProfileTabGifts -> 1
            is TdApi.ProfileTabMedia -> 2
            is TdApi.ProfileTabFiles -> 3
            is TdApi.ProfileTabLinks -> 4
            is TdApi.ProfileTabVoice -> 5
            is TdApi.ProfileTabGifs -> 6
            is TdApi.ProfileTabMusic -> 7
            else -> 0
        }

    private fun tabName(mainProfileTabState: Int): String? =
        when (mainProfileTabState) {
            1 -> "gifts"
            2 -> "media"
            3 -> "files"
            4 -> "links"
            5 -> "voice"
            6 -> "gifs"
            7 -> "music"
            else -> null
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(mainProfileTabState: Int): UiText? {
        return tabName(mainProfileTabState)?.let { UiText.resource(R.string.label_main_profile_tab_profile_opens_on, it) }
    }

    /** Spoken form for accessibility, or null when default. */
    fun contentDescription(mainProfileTabState: Int): UiText? {
        return tabName(mainProfileTabState)?.let { UiText.resource(R.string.label_main_profile_tab_profile_opens_on_2, it) }
    }
}
