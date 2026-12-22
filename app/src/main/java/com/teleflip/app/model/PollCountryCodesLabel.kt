package com.teleflip.app.model

/**
 * Display label for the countries whose users may vote
 * in a poll. TDLib carries this in `Poll.countryCodes`
 * (two-letter ISO codes; empty means everyone may
 * vote); the list was dropped everywhere, so a
 * country-limited poll looked open to all. Display
 * only; rendering it never marks anything read and
 * never attempts a vote.
 */
object PollCountryCodesLabel {
    /**
     * Encode the TDLib codes for the model/cache as a
     * comma-joined string, e.g. "US,CA" — or "" when
     * voting is open to every country.
     */
    fun encode(codes: Array<String>?): String =
        codes
            ?.map { it.trim().uppercase() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.joinToString(",")
            .orEmpty()

    /**
     * Poll-badge suffix, e.g. " \u00b7 Voters: US, CA"
     * (capped at three codes plus a "+N" tail so the
     * badge stays flip-screen sized) \u2014 or null
     * when voting is open to every country.
     */
    fun badgeSuffix(encoded: String): String? {
        val codes =
            encoded.split(",").map { it.trim().uppercase() }
                .filter { it.isNotEmpty() }.distinct()
        if (codes.isEmpty()) return null
        val shown = codes.take(3).joinToString(", ")
        val extra = codes.size - 3
        return if (extra > 0) {
            " \u00b7 Voters: $shown +$extra"
        } else {
            " \u00b7 Voters: $shown"
        }
    }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(encoded: String): String? = badgeSuffix(encoded)?.removePrefix(" \u00b7 ")?.lowercase()
}
