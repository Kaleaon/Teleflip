package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for why this user cannot vote in a
 * poll. TDLib carries this in
 * `Poll.voteRestrictionReason`; the reason was dropped
 * everywhere, so a poll Joe was barred from still read
 * "Press OK to Vote" with nothing explaining the
 * refusal. Display only; rendering it never marks
 * anything read and never attempts a vote.
 */
object PollVoteRestrictionLabel {
    /**
     * Encode the TDLib reason for the model/cache:
     * "" when voting is allowed, "country:<code>",
     * "membership" or "other". The membership chat id
     * is never stored or shown.
     */
    fun encode(reason: TdApi.PollVoteRestrictionReason?): String =
        when (reason) {
            is TdApi.PollVoteRestrictionReasonCountryRestricted ->
                "country:${reason.countryCode.orEmpty()}"
            is TdApi.PollVoteRestrictionReasonMembershipRequired -> "membership"
            is TdApi.PollVoteRestrictionReasonOther -> "other"
            else -> ""
        }

    /**
     * Poll-badge suffix, e.g. " · Can't vote in US"
     * — or null when voting is allowed.
     */
    fun badgeSuffix(restriction: String): UiText? =
        when {
            restriction.isBlank() -> null
            restriction.startsWith("country:") -> {
                val code = restriction.removePrefix("country:").trim()
                if (code.isEmpty()) {
                    UiText.resource(R.string.label_poll_vote_restriction_can_t_vote_country)
                } else {
                    UiText.resource(R.string.label_poll_vote_restriction_can_t_vote_in, code)
                }
            }
            restriction == "membership" -> UiText.resource(R.string.label_poll_vote_restriction_can_t_vote_join_required)
            else -> UiText.resource(R.string.label_poll_vote_restriction_can_t_vote)
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(restriction: String): UiText? =
        when {
            restriction.isBlank() -> null
            restriction.startsWith("country:") -> {
                val code = restriction.removePrefix("country:").trim().lowercase()
                if (code.isEmpty()) {
                    UiText.resource(R.string.label_poll_vote_restriction_cd_country)
                } else {
                    UiText.resource(R.string.label_poll_vote_restriction_cd_in, code)
                }
            }
            restriction == "membership" -> UiText.resource(R.string.label_poll_vote_restriction_cd_join_required)
            else -> UiText.resource(R.string.label_poll_vote_restriction_cd)
        }
}
