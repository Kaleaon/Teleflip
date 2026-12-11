package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BotButtonPolicyTest {
    private fun userRequest(
        restrictBot: Boolean = false,
        wantBot: Boolean = false,
        restrictPremium: Boolean = false,
        wantPremium: Boolean = false,
        maxQuantity: Int = 1,
        name: Boolean = true,
        username: Boolean = false,
        photo: Boolean = false,
    ) = BotButtonPolicy.UserRequest(
        restrictUserIsBot = restrictBot,
        userIsBot = wantBot,
        restrictUserIsPremium = restrictPremium,
        userIsPremium = wantPremium,
        maxQuantity = maxQuantity,
        requestName = name,
        requestUsername = username,
        requestPhoto = photo,
    )

    private fun chatRequest(
        channel: Boolean = false,
        restrictForum: Boolean = false,
        forum: Boolean = false,
        restrictUsername: Boolean = false,
        hasUsername: Boolean = false,
        created: Boolean = false,
        botMember: Boolean = false,
        title: Boolean = true,
        username: Boolean = false,
        photo: Boolean = false,
    ) = BotButtonPolicy.ChatRequest(
        chatIsChannel = channel,
        restrictChatIsForum = restrictForum,
        chatIsForum = forum,
        restrictChatHasUsername = restrictUsername,
        chatHasUsername = hasUsername,
        chatIsCreated = created,
        botIsMember = botMember,
        requestTitle = title,
        requestUsername = username,
        requestPhoto = photo,
    )

    @Test
    fun `button labels name what pressing does`() {
        assertEquals("🔐 Log in", BotButtonPolicy.buttonLabel("Log in", BotButtonPolicy.Kind.LOGIN_URL))
        assertEquals("👤 Choose", BotButtonPolicy.buttonLabel(" Choose ", BotButtonPolicy.Kind.REQUEST_USERS))
        assertEquals("💬 Bot button", BotButtonPolicy.buttonLabel("", BotButtonPolicy.Kind.REQUEST_CHAT))
        assertEquals("📊 Poll", BotButtonPolicy.buttonLabel("Poll", BotButtonPolicy.Kind.REQUEST_POLL))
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
        assertNotNull(BotButtonPolicy.userShareError(0, userRequest()))
        assertNull(BotButtonPolicy.userShareError(1, userRequest()))
        assertNotNull(BotButtonPolicy.userShareError(2, userRequest(maxQuantity = 1)))
        assertNull(BotButtonPolicy.userShareError(10, userRequest(maxQuantity = 99)))
        assertNotNull(BotButtonPolicy.userShareError(11, userRequest(maxQuantity = 99)))
        assertNull(BotButtonPolicy.userShareError(1, userRequest(maxQuantity = 0)))
    }

    @Test
    fun `user matching honors bot and premium restrictions`() {
        assertTrue(BotButtonPolicy.userMatches(userRequest(), isBot = null, isPremium = null))
        val peopleOnly = userRequest(restrictBot = true, wantBot = false)
        assertTrue(BotButtonPolicy.userMatches(peopleOnly, isBot = false, isPremium = null))
        assertFalse(BotButtonPolicy.userMatches(peopleOnly, isBot = true, isPremium = null))
        assertFalse(BotButtonPolicy.userMatches(peopleOnly, isBot = null, isPremium = null))
        val premiumOnly = userRequest(restrictPremium = true, wantPremium = true)
        assertTrue(BotButtonPolicy.userMatches(premiumOnly, isBot = false, isPremium = true))
        assertFalse(BotButtonPolicy.userMatches(premiumOnly, isBot = false, isPremium = false))
        assertFalse(BotButtonPolicy.userMatches(premiumOnly, isBot = false, isPremium = null))
    }

    @Test
    fun `user request text says who and what the bot receives`() {
        assertEquals(
            "Pick a person to share with this bot. The bot receives the name.",
            BotButtonPolicy.userRequestText(userRequest(restrictBot = true)),
        )
        assertEquals(
            "Pick a bot to share with this bot. Premium accounts only. " +
                "The bot receives the name, the username and the photo.",
            BotButtonPolicy.userRequestText(
                userRequest(
                    restrictBot = true,
                    wantBot = true,
                    restrictPremium = true,
                    wantPremium = true,
                    username = true,
                    photo = true,
                ),
            ),
        )
        assertTrue(
            BotButtonPolicy.userRequestText(userRequest(name = false)).endsWith("only the ID."),
        )
    }

    @Test
    fun `chat matching filters channel group and forum`() {
        assertTrue(BotButtonPolicy.chatMatches(chatRequest(), isChannel = false, isGroup = true, isForum = false))
        assertFalse(BotButtonPolicy.chatMatches(chatRequest(), isChannel = true, isGroup = false, isForum = false))
        assertTrue(
            BotButtonPolicy.chatMatches(chatRequest(channel = true), isChannel = true, isGroup = false, isForum = false),
        )
        val forumOnly = chatRequest(restrictForum = true, forum = true)
        assertTrue(BotButtonPolicy.chatMatches(forumOnly, isChannel = false, isGroup = true, isForum = true))
        assertFalse(BotButtonPolicy.chatMatches(forumOnly, isChannel = false, isGroup = true, isForum = false))
    }

    @Test
    fun `chat request text names the restrictions it cannot filter`() {
        assertEquals(
            "Pick a group to share with this bot. The bot receives the name.",
            BotButtonPolicy.chatRequestText(chatRequest()),
        )
        val text =
            BotButtonPolicy.chatRequestText(
                chatRequest(channel = true, restrictUsername = true, hasUsername = true, created = true, botMember = true),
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
