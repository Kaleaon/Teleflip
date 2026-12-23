package com.teleflip.app.model

/**
 * Report spam / report chat (parity queue C5).
 *
 * TDLib's modern `ReportChat` is a step flow, not a one-shot
 * reason enum: submit with an empty option id and Telegram
 * answers with the next step — pick one of its options, add
 * text (sometimes optional), attach the offending messages,
 * or done. The UI walks those steps with D-pad menus; this
 * policy holds the step shapes and every plain-language string
 * so the walk stays testable without TDLib.
 */
object ReportChatPolicy {
    /** Most steps Telegram may ask for before we stop the walk. */
    const val MAX_STEPS = 10

    /** One choice Telegram offers at an option step. */
    class OptionInfo(
        val id: ByteArray,
        val text: String,
    )

    /** What Telegram wants next, or that the report landed. */
    sealed interface Step {
        /** Report accepted; nothing more to do. */
        data object Done : Step

        /** Pick one of [options] under Telegram's own [title]. */
        class ChooseOption(
            val title: String,
            val options: List<OptionInfo>,
        ) : Step

        /** Type an explanation; empty is fine when [isOptional]. */
        class EnterText(
            val optionId: ByteArray,
            val isOptional: Boolean,
        ) : Step

        /** The offending messages must be attached. */
        data object MessagesRequired : Step
    }

    /** Why this chat cannot be reported, or null when it can. */
    fun refusalReason(
        isSecretChat: Boolean,
        isSelfChat: Boolean,
    ): String? =
        when {
            isSecretChat ->
                "Secret chats cannot be reported to Telegram"
            isSelfChat ->
                "Saved Messages cannot be reported"
            else -> null
        }

    /** Chat-menu row label. */
    fun menuLabel(chatTitle: String): String = "🚩 Report $chatTitle..."

    /** Message-menu row label. */
    fun messageMenuLabel(): String = "🚩 Report This Message..."

    /** First-step heading spelling out where the report goes. */
    fun startTitle(
        chatTitle: String,
        withMessage: Boolean,
    ): String =
        if (withMessage) {
            "Report this message in $chatTitle to Telegram?"
        } else {
            "Report $chatTitle to Telegram?"
        }

    /** Option row label, never blank. */
    fun optionLabel(option: OptionInfo): String = option.text.trim().ifBlank { "Report" }

    /** Heading for an option step, never blank. */
    fun optionTitle(title: String): String = title.trim().ifBlank { "Why are you reporting this?" }

    /** Text-entry prompt, saying whether empty is allowed. */
    fun textPrompt(isOptional: Boolean): String =
        if (isOptional) {
            "Details for Telegram (optional, empty is fine)"
        } else {
            "Details for Telegram (required)"
        }

    /** Why typed text cannot be sent yet, or null when it can. */
    fun textRefusal(
        text: String,
        isOptional: Boolean,
    ): String? =
        if (!isOptional && text.isBlank()) {
            "Telegram needs a few words about this report"
        } else {
            null
        }

    /** What to do when Telegram wants messages we do not have. */
    const val MESSAGES_REQUIRED_MESSAGE =
        "Telegram wants the offending messages attached. " +
            "Open Message Actions on the message itself and " +
            "choose Report This Message."

    /** Plain stop when the step walk runs away. */
    const val TOO_MANY_STEPS_MESSAGE =
        "Telegram kept asking for more report steps; " +
            "the report was not sent"

    /** Confirmation once Telegram accepts the report. */
    fun doneMessage(chatTitle: String): String = "Report about $chatTitle sent to Telegram"

    /** Slice 563: story-menu row label. */
    const val STORY_MENU_LABEL = "🚩 Report this story..."

    /** Slice 563: first-step heading for a story report. */
    const val STORY_START_TITLE = "Report this story to Telegram?"

    /** Slice 563: confirmation once a story report lands. */
    const val STORY_DONE_MESSAGE = "Story report sent to Telegram"
}
