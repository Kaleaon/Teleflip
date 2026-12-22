package com.teleflip.app.model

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
    fun badgeSuffix(restriction: String): String? =
        when {
            restriction.isBlank() -> null
            restriction.startsWith("country:") -> {
                val code = restriction.removePrefix("country:").trim()
                if (code.isEmpty()) {
                    " · Can't vote: country"
                } else {
                    " · Can't vote in $code"
                }
            }
            restriction == "membership" -> " · Can't vote: join required"
            else -> " · Can't vote"
        }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(restriction: String): String? = badgeSuffix(restriction)?.removePrefix(" · ")?.lowercase()
}
