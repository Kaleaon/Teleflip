package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportChatPolicyTest {
    @Test
    fun secretAndSelfChatsAreRefused() {
        assertNull(
            ReportChatPolicy.refusalReason(
                isSecretChat = false,
                isSelfChat = false,
            ),
        )
        assertTrue(
            ReportChatPolicy.refusalReason(
                isSecretChat = true,
                isSelfChat = false,
            )!!.contains("Secret chats"),
        )
        assertTrue(
            ReportChatPolicy.refusalReason(
                isSecretChat = false,
                isSelfChat = true,
            )!!.contains("Saved Messages"),
        )
    }

    @Test
    fun labelsNameTheChatAndMessage() {
        assertEquals(
            "🚩 Report The Den...",
            ReportChatPolicy.menuLabel("The Den"),
        )
        assertTrue(ReportChatPolicy.messageMenuLabel().contains("This Message"))
        assertTrue(
            ReportChatPolicy.startTitle("The Den", withMessage = false)
                .contains("Report The Den to Telegram"),
        )
        assertTrue(
            ReportChatPolicy.startTitle("The Den", withMessage = true)
                .contains("this message in The Den"),
        )
        assertTrue(
            ReportChatPolicy.doneMessage("The Den")
                .contains("sent to Telegram"),
        )
    }

    @Test
    fun optionAndTitleLabelsNeverBlank() {
        val option = ReportChatPolicy.OptionInfo(byteArrayOf(1), "  Spam  ")
        assertEquals("Spam", ReportChatPolicy.optionLabel(option))
        assertEquals(
            "Report",
            ReportChatPolicy.optionLabel(
                ReportChatPolicy.OptionInfo(byteArrayOf(2), " "),
            ),
        )
        assertEquals("Why?", ReportChatPolicy.optionTitle(" Why? "))
        assertTrue(ReportChatPolicy.optionTitle("").contains("reporting"))
    }

    @Test
    fun requiredTextMustNotBeBlank() {
        assertNull(ReportChatPolicy.textRefusal("", isOptional = true))
        assertNull(ReportChatPolicy.textRefusal("spam links", isOptional = false))
        assertNotNull(ReportChatPolicy.textRefusal("  ", isOptional = false))
        assertTrue(
            ReportChatPolicy.textPrompt(isOptional = true)
                .contains("optional"),
        )
        assertTrue(
            ReportChatPolicy.textPrompt(isOptional = false)
                .contains("required"),
        )
    }

    @Test
    fun stepShapesAndGuidanceArePlain() {
        val step =
            ReportChatPolicy.Step.ChooseOption(
                "Reason",
                listOf(ReportChatPolicy.OptionInfo(byteArrayOf(3), "Spam")),
            )
        assertEquals("Spam", step.options.single().text)
        assertTrue(
            ReportChatPolicy.MESSAGES_REQUIRED_MESSAGE
                .contains("Report This Message"),
        )
        assertTrue(
            ReportChatPolicy.TOO_MANY_STEPS_MESSAGE
                .contains("not sent"),
        )
        assertTrue(ReportChatPolicy.MAX_STEPS > 0)
    }
}
