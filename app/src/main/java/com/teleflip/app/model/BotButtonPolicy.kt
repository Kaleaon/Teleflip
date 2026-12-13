package com.teleflip.app.model

/**
 * Advanced bot buttons (parity queue C10): login-URL buttons
 * (`InlineKeyboardButtonTypeLoginUrl` + `GetLoginUrlInfo` /
 * `GetLoginUrl`) and the reply-keyboard request buttons
 * (`KeyboardButtonTypeRequestUsers` / `RequestChat` /
 * `RequestPoll`, answered with `ShareUsersWithBot` /
 * `ShareChatWithBot` or a forced-type poll). This policy owns
 * the words and the gates — what the bot will receive, who may
 * be picked, how many — so the confirm dialogs never undersell
 * what a press hands over. TDLib shapes javap-verified against
 * tdlib core 0.1.3.
 */
object BotButtonPolicy {
    /** Telegram caps a request-users button at 10 shared users. */
    const val MAX_SHARED_USERS = 10

    enum class Kind { LOGIN_URL, REQUEST_USERS, REQUEST_CHAT, REQUEST_POLL, SWITCH_INLINE }

    /** Button-row label: the bot's text plus what pressing does. */
    fun buttonLabel(
        label: String,
        kind: Kind,
    ): String {
        val text = label.trim().ifEmpty { "Bot button" }
        val icon =
            when (kind) {
                Kind.LOGIN_URL -> "🔐"
                Kind.REQUEST_USERS -> "👤"
                Kind.REQUEST_CHAT -> "💬"
                Kind.REQUEST_POLL -> "📊"
                Kind.SWITCH_INLINE -> "🔎"
            }
        return "$icon $text"
    }

    /** Host part of a URL for the login confirm, or the raw text. */
    fun domainOf(url: String): String {
        val trimmed = url.trim()
        val afterScheme = trimmed.substringAfter("://", trimmed)
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.substringAfter('@').substringBefore(':').ifEmpty { trimmed }
    }

    /**
     * Login-URL confirm body: which site, which bot vouches for
     * the login, and — when the bot asks — that it may also
     * message the user afterwards. Never hides the write access.
     */
    fun loginConfirmText(
        domain: String,
        botName: String,
        requestWriteAccess: Boolean,
    ): String {
        val site = domain.trim().ifEmpty { "this site" }
        val bot = botName.trim().ifEmpty { "The bot" }
        val base = "Log in to $site with your Telegram account? $bot confirms who you are to the site."
        return if (requestWriteAccess) {
            "$base It also asks permission to message you afterwards."
        } else {
            base
        }
    }

    /** What a request-users button asks for, in plain words. */
    data class UserRequest(
        val restrictUserIsBot: Boolean,
        val userIsBot: Boolean,
        val restrictUserIsPremium: Boolean,
        val userIsPremium: Boolean,
        val maxQuantity: Int,
        val requestName: Boolean,
        val requestUsername: Boolean,
        val requestPhoto: Boolean,
    )

    /** Why this selection cannot be shared yet, or null when it can. */
    fun userShareError(
        selectedCount: Int,
        request: UserRequest,
    ): String? =
        when {
            selectedCount <= 0 -> "Pick at least one person first"
            selectedCount > request.maxQuantity.coerceIn(1, MAX_SHARED_USERS) ->
                "This bot accepts at most ${request.maxQuantity.coerceIn(1, MAX_SHARED_USERS)} at a time"
            else -> null
        }

    /**
     * May this candidate be picked? [isBot] / [isPremium] are
     * null when TeleFlip does not know (a contact with no chat);
     * an unknown never satisfies a bot restriction, so the bot
     * is not handed someone it said it cannot take.
     */
    fun userMatches(
        request: UserRequest,
        isBot: Boolean?,
        isPremium: Boolean?,
    ): Boolean {
        if (request.restrictUserIsBot && isBot != request.userIsBot) return false
        if (request.restrictUserIsPremium && isPremium != request.userIsPremium) return false
        return true
    }

    /** Picker title + what the bot receives, for request-users. */
    fun userRequestText(request: UserRequest): String {
        val who =
            when {
                request.restrictUserIsBot && request.userIsBot -> "Pick a bot to share with this bot"
                request.restrictUserIsBot -> "Pick a person to share with this bot"
                else -> "Pick who to share with this bot"
            }
        val premium =
            when {
                request.restrictUserIsPremium && request.userIsPremium -> " Premium accounts only."
                request.restrictUserIsPremium -> " Non-Premium accounts only."
                else -> ""
            }
        val gives = sharedFields(request.requestName, request.requestUsername, request.requestPhoto)
        return "$who.$premium The bot receives $gives."
    }

    /** What a request-chat button asks for, in plain words. */
    data class ChatRequest(
        val chatIsChannel: Boolean,
        val restrictChatIsForum: Boolean,
        val chatIsForum: Boolean,
        val restrictChatHasUsername: Boolean,
        val chatHasUsername: Boolean,
        val chatIsCreated: Boolean,
        val botIsMember: Boolean,
        val requestTitle: Boolean,
        val requestUsername: Boolean,
        val requestPhoto: Boolean,
    )

    /**
     * May this chat be picked? Channel-vs-group and forum are
     * known locally and filtered here; username / created-by-you
     * / bot-is-member are not in the local model, so those stay
     * TDLib's call at share time (its error is shown plainly).
     */
    fun chatMatches(
        request: ChatRequest,
        isChannel: Boolean,
        isGroup: Boolean,
        isForum: Boolean,
    ): Boolean {
        if (request.chatIsChannel && !isChannel) return false
        if (!request.chatIsChannel && !isGroup) return false
        if (request.restrictChatIsForum && isForum != request.chatIsForum) return false
        return true
    }

    /** Picker title + what the bot receives, for request-chat. */
    fun chatRequestText(request: ChatRequest): String {
        val what = if (request.chatIsChannel) "Pick a channel to share with this bot" else "Pick a group to share with this bot"
        val notes = mutableListOf<String>()
        if (request.restrictChatIsForum) notes.add(if (request.chatIsForum) "Forum groups only" else "Non-forum groups only")
        if (request.restrictChatHasUsername) {
            notes.add(if (request.chatHasUsername) "Public (has a username) only" else "Private (no username) only")
        }
        if (request.chatIsCreated) notes.add("Only ones you created")
        if (request.botIsMember) notes.add("The bot must already be a member")
        val gives = sharedFields(request.requestTitle, request.requestUsername, request.requestPhoto)
        val noteText = if (notes.isEmpty()) "" else " ${notes.joinToString(". ")}."
        return "$what.$noteText The bot receives $gives."
    }

    /**
     * Forced poll type for a request-poll button: true = quiz,
     * false = regular, null = either. A bot asking for both is
     * contradictory; quiz wins so the correct-answer flow shows.
     */
    fun forcedQuiz(
        forceRegular: Boolean,
        forceQuiz: Boolean,
    ): Boolean? =
        when {
            forceQuiz -> true
            forceRegular -> false
            else -> null
        }

    private fun sharedFields(
        name: Boolean,
        username: Boolean,
        photo: Boolean,
    ): String {
        val fields = mutableListOf<String>()
        if (name) fields.add("the name")
        if (username) fields.add("the username")
        if (photo) fields.add("the photo")
        return when (fields.size) {
            0 -> "only the ID"
            1 -> fields[0]
            else -> fields.dropLast(1).joinToString(", ") + " and " + fields.last()
        }
    }
}
