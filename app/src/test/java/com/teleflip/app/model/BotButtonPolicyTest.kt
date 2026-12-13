package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotButtonPolicyTest {
    // Base requests mirroring the old factory defaults; tests vary
    // one field at a time with copy() (detekt LongParameterList
    // flagged the 8/10-parameter factory helpers in CI #793).
    private val baseUserRequest =
        BotButtonPolicy.UserRequest(
            restrictUserIsBot = false,
            userIsBot = false,
            restrictUserIsPremium = false,
            userIsPremium = false,
            maxQuantity = 1,
            requestName = true,
            requestUsername = false,
            requestPhoto = false,
        )

    private val baseChatRequest =
        BotButtonPolicy.ChatRequest(
            chatIsChannel = false,
            restrictChatIsForum = false,
            chatIsForum = false,
            restrictChatHasUsername = false,
            chatHasUsername = false,
            chatIsCreated = false,
            botIsMember = false,
            requestTitle = true,
            requestUsername = false,
            requestPhoto = false,
        )

    @Test
    fun `button labels name what pressing does`() {
        assertEquals("🔐 Log in", BotButtonPolicy.buttonLabel("Log in", BotButtonPolicy.Kind.LOGIN_URL))
        assertEquals("👤 Choose", BotButtonPolicy.buttonLabel(" Choose ", BotButtonPolicy.Kind.REQUEST_USERS))
        assertEquals("💬 Bot button", BotButtonPolicy.buttonLabel("", BotButtonPolicy.Kind.REQUEST_CHAT))
        assertEquals("📊 Poll", BotButtonPolicy.buttonLabel("Poll", BotButtonPolicy.Kind.REQUEST_POLL))
        assertEquals("🔎 Search", BotButtonPolicy.buttonLabel("Search", BotButtonPolicy.Kind.SWITCH_INLINE))
    }

    @Test
    fun `login confirm names the site bot and write access`() {
        assertEquals("example.com", BotButtonPolicy.domainOf("https://example.com/login?x=1"))
        assertEquals("sub.example.com", BotButtonPolicy.domainOf("https://user@sub.example.com:8443/a"))
        assertEquals(
            "Log in to example.com with your Telegram account? LoginBot confirms who you are to the site.",
            BotButtonPolicy.loginConfirmText("example.com", "LoginBot", requestWriteAccess = false),
        )
        assertTrue(
            BotButtonPolicy.loginConfirmText("example.com", "LoginBot", requestWriteAccess = true)
                .contains("message you afterwards"),
        )
        assertTrue(BotButtonPolicy.loginConfirmText("", "", requestWriteAccess = false).contains("this site"))
    }

    @Test
    fun `user share gate caps at the bot limit and at ten`() {
        assertNotNull(BotButtonPolicy.userShareError(0, baseUserRequest))
        assertNull(BotButtonPolicy.userShareError(1, baseUserRequest))
        assertNotNull(BotButtonPolicy.userShareError(2, baseUserRequest.copy(maxQuantity = 1)))
        assertNull(BotButtonPolicy.userShareError(10, baseUserRequest.copy(maxQuantity = 99)))
        assertNotNull(BotButtonPolicy.userShareError(11, baseUserRequest.copy(maxQuantity = 99)))
        assertNull(BotButtonPolicy.userShareError(1, baseUserRequest.copy(maxQuantity = 0)))
    }

    @Test
    fun `user matching honors bot and premium restrictions`() {
        assertTrue(BotButtonPolicy.userMatches(baseUserRequest, isBot = null, isPremium = null))
        val peopleOnly = baseUserRequest.copy(restrictUserIsBot = true, userIsBot = false)
        assertTrue(BotButtonPolicy.userMatches(peopleOnly, isBot = false, isPremium = null))
        assertFalse(BotButtonPolicy.userMatches(peopleOnly, isBot = true, isPremium = null))
        assertFalse(BotButtonPolicy.userMatches(peopleOnly, isBot = null, isPremium = null))
        val premiumOnly = baseUserRequest.copy(restrictUserIsPremium = true, userIsPremium = true)
        assertTrue(BotButtonPolicy.userMatches(premiumOnly, isBot = false, isPremium = true))
        assertFalse(BotButtonPolicy.userMatches(premiumOnly, isBot = false, isPremium = false))
        assertFalse(BotButtonPolicy.userMatches(premiumOnly, isBot = false, isPremium = null))
    }

    @Test
    fun `user request text says who and what the bot receives`() {
        assertEquals(
            "Pick a person to share with this bot. The bot receives the name.",
            BotButtonPolicy.userRequestText(baseUserRequest.copy(restrictUserIsBot = true)),
        )
        assertEquals(
            "Pick a bot to share with this bot. Premium accounts only. " +
                "The bot receives the name, the username and the photo.",
            BotButtonPolicy.userRequestText(
                baseUserRequest.copy(
                    restrictUserIsBot = true,
                    userIsBot = true,
                    restrictUserIsPremium = true,
                    userIsPremium = true,
                    requestUsername = true,
                    requestPhoto = true,
                ),
            ),
        )
        assertTrue(
            BotButtonPolicy.userRequestText(baseUserRequest.copy(requestName = false)).endsWith("only the ID."),
        )
    }

    @Test
    fun `chat matching filters channel group and forum`() {
        assertTrue(BotButtonPolicy.chatMatches(baseChatRequest, isChannel = false, isGroup = true, isForum = false))
        assertFalse(BotButtonPolicy.chatMatches(baseChatRequest, isChannel = true, isGroup = false, isForum = false))
        assertTrue(
            BotButtonPolicy.chatMatches(baseChatRequest.copy(chatIsChannel = true), isChannel = true, isGroup = false, isForum = false),
        )
        val forumOnly = baseChatRequest.copy(restrictChatIsForum = true, chatIsForum = true)
        assertTrue(BotButtonPolicy.chatMatches(forumOnly, isChannel = false, isGroup = true, isForum = true))
        assertFalse(BotButtonPolicy.chatMatches(forumOnly, isChannel = false, isGroup = true, isForum = false))
    }

    @Test
    fun `chat request text names the restrictions it cannot filter`() {
        assertEquals(
            "Pick a group to share with this bot. The bot receives the name.",
            BotButtonPolicy.chatRequestText(baseChatRequest),
        )
        val text =
            BotButtonPolicy.chatRequestText(
                baseChatRequest.copy(chatIsChannel = true, restrictChatHasUsername = true, chatHasUsername = true, chatIsCreated = true, botIsMember = true),
            )
        assertTrue(text.startsWith("Pick a channel"))
        assertTrue(text.contains("Public (has a username) only"))
        assertTrue(text.contains("Only ones you created"))
        assertTrue(text.contains("must already be a member"))
    }

    @Test
    fun `poll type forcing resolves regular quiz and either`() {
        assertEquals(false, BotButtonPolicy.forcedQuiz(forceRegular = true, forceQuiz = false))
        assertEquals(true, BotButtonPolicy.forcedQuiz(forceRegular = false, forceQuiz = true))
        assertNull(BotButtonPolicy.forcedQuiz(forceRegular = false, forceQuiz = false))
        assertEquals(true, BotButtonPolicy.forcedQuiz(forceRegular = true, forceQuiz = true))
    }
}
