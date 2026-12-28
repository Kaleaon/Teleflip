package com.teleflip.app.model

import com.teleflip.app.R

object PollRecentVotersLabel {
    fun recentVotersLabel(recentVoterCount: Int): UiText? =
        if (recentVoterCount <= 0) {
            null
        } else {
            UiText.plural(R.plurals.label_poll_recent_voters, recentVoterCount, recentVoterCount)
        }

    fun lineSuffix(recentVoterCount: Int): UiText =
        recentVotersLabel(recentVoterCount)?.let {
            UiText.resource(
                R.string.label_meta_suffix,
                it,
            )
        } ?: UiText.of("")
}
