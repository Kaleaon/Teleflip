package com.teleflip.app.model

/**
 * Which poll options may be offered for deletion
 * (slice 565). TDLib's `DeletePollOption` existed with
 * no caller, and the model dropped `PollOption.id` and
 * `PollOption.author`, so an option you added to a poll
 * could never be taken back. Only your own added
 * options on an open regular poll are offered: quizzes
 * and closed polls never offer it, other people's and
 * original options are never offered, and a poll is
 * never offered down below two options. The server's
 * answer is still reported truthfully by the caller.
 */
object PollDeleteOptionPolicy {
    fun deletableOptions(
        options: List<PollOption>,
        isQuiz: Boolean,
        isClosed: Boolean,
        myUserId: Long?,
    ): List<PollOption> {
        if (isQuiz || isClosed) return emptyList()
        if (myUserId == null || myUserId == 0L) return emptyList()
        if (options.size <= 2) return emptyList()
        return options.filter { it.id.isNotBlank() && it.authorUserId == myUserId }
    }

    fun canOffer(
        options: List<PollOption>,
        isQuiz: Boolean,
        isClosed: Boolean,
        myUserId: Long?,
    ): Boolean = deletableOptions(options, isQuiz, isClosed, myUserId).isNotEmpty()
}
