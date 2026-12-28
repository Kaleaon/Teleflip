package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ImageCachePolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatTranslationCoordinatorTest {
    private data class RequestRecord(
        val chatId: Long,
        val messageId: Long,
        val language: String,
        val done: (Result<TdApi.FormattedText>) -> Unit,
    )

    private fun sampleChat(
        id: Long = 100L,
        isTranslatable: Boolean = true,
        hasAutomaticTranslation: Boolean = false,
    ): ChatModel =
        ChatModel(
            id = id,
            title = "Channel",
            lastMessage = "Hola",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.CHANNEL,
            avatarLetters = "CH",
            secondaryMetadata = ChatSecondaryMetadata(isTranslatable = isTranslatable, hasAutomaticTranslation = hasAutomaticTranslation),
        )

    private fun textMessage(
        id: Long,
        chatId: Long = 100L,
        text: String = "Hola $id",
        mediaType: MediaType = MediaType.NONE,
        mediaCaption: String = "",
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = text,
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.SENT,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
        )

    @Test
    fun bannerVisibilityFollowsTranslatableFlagsAndHideState() {
        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { _, _, _, _ -> },
                getTargetLanguage = { "en" },
                setTargetLanguage = {},
                postToMain = { it() },
                onMessageTranslated = { _, _ -> },
                onChatTranslationStateChanged = {},
                onShowToast = { _, _ -> },
            )

        assertTrue(coordinator.shouldShowBanner(sampleChat(isTranslatable = true, hasAutomaticTranslation = false)))
        assertTrue(coordinator.shouldShowBanner(sampleChat(isTranslatable = false, hasAutomaticTranslation = true)))
        assertFalse(coordinator.shouldShowBanner(sampleChat(isTranslatable = false, hasAutomaticTranslation = false)))

        coordinator.hideBar(100L)
        assertFalse(coordinator.shouldShowBanner(sampleChat(id = 100L, isTranslatable = true)))
    }

    @Test
    fun throttlesWindowRequestsCachesResultsAndRestoresOriginalsWithoutMutation() {
        val requests = mutableListOf<RequestRecord>()
        val translatedCallbacks = mutableListOf<Pair<Long, Long>>()
        val toggledChats = mutableListOf<Long>()
        var targetLang = "en"

        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { chatId, messageId, lang, done ->
                    requests.add(RequestRecord(chatId, messageId, lang, done))
                },
                getTargetLanguage = { targetLang },
                setTargetLanguage = { targetLang = it },
                postToMain = { it() },
                onMessageTranslated = { chatId, messageId -> translatedCallbacks.add(chatId to messageId) },
                onChatTranslationStateChanged = { toggledChats.add(it) },
                onShowToast = { _, _ -> },
            )

        val messages = (1L..20L).map { textMessage(it) }
        assertTrue(coordinator.toggleChatTranslation(100L, messages, firstVisible = 10, lastVisible = 12))

        // Window is (10 - 4)..(12 + 4) = 6..16 (11 items), throttled to MAX_CONCURRENT_REQUESTS (6)
        assertEquals(6, requests.size)
        assertEquals(listOf(7L, 8L, 9L, 10L, 11L, 12L), requests.map { it.messageId })

        // Complete the first request -> drains next queued item (id 13L)
        requests[0].done(Result.success(TdApi.FormattedText("Hello 7", emptyArray())))
        assertEquals(7, requests.size)
        assertEquals(13L, requests.last().messageId)
        assertEquals(listOf(100L to 7L), translatedCallbacks)

        // Original MessageModel is untouched while resolver returns cached translation
        val msg7 = messages[6]
        assertEquals("Hola 7", msg7.text)
        assertEquals("Hello 7" to "en", coordinator.resolveTranslation(msg7))

        // Toggling off restores original immediately without new requests
        assertFalse(coordinator.toggleChatTranslation(100L, messages, firstVisible = 10, lastVisible = 12))
        assertNull(coordinator.resolveTranslation(msg7))
        assertEquals(7, requests.size)

        // Toggling back on uses cached translation for msg7 without re-requesting it
        val beforeCount = requests.size
        assertTrue(coordinator.toggleChatTranslation(100L, messages, firstVisible = 6, lastVisible = 6))
        assertEquals("Hello 7" to "en", coordinator.resolveTranslation(msg7))
        assertFalse(requests.drop(beforeCount).any { it.messageId == 7L })
    }

    @Test
    fun boundedLruCacheEvictsOldestEntriesAndSkipsNonTranslatableMessages() {
        val requests = mutableListOf<RequestRecord>()
        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { chatId, messageId, lang, done ->
                    requests.add(RequestRecord(chatId, messageId, lang, done))
                    done(Result.success(TdApi.FormattedText("Translated $messageId", emptyArray())))
                },
                getTargetLanguage = { "en" },
                setTargetLanguage = {},
                postToMain = { it() },
                onMessageTranslated = { _, _ -> },
                onChatTranslationStateChanged = {},
                onShowToast = { _, _ -> },
                maxCacheEntries = 2,
            )

        val poll = textMessage(1L, text = "Poll", mediaType = MediaType.POLL)
        val photoNoCaption = textMessage(2L, text = "📷 [Photo]", mediaType = MediaType.PHOTO)
        val photoWithCaption = textMessage(3L, text = "📷 [Photo]", mediaType = MediaType.PHOTO, mediaCaption = "Playa")
        val text1 = textMessage(4L, text = "Uno")
        val text2 = textMessage(5L, text = "Dos")

        assertFalse(coordinator.isMessageTranslatable(poll))
        assertFalse(coordinator.isMessageTranslatable(photoNoCaption))
        assertTrue(coordinator.isMessageTranslatable(photoWithCaption))

        val messages = listOf(poll, photoNoCaption, photoWithCaption, text1, text2)
        coordinator.toggleChatTranslation(100L, messages, firstVisible = 0, lastVisible = 4)

        assertEquals(listOf(3L, 4L, 5L), requests.map { it.messageId })
        // Cache max is 2, so message 3L was evicted while 4L and 5L remain cached
        assertNull(coordinator.resolveTranslation(photoWithCaption))
        assertEquals("Translated 4" to "en", coordinator.resolveTranslation(text1))
        assertEquals("Translated 5" to "en", coordinator.resolveTranslation(text2))
    }

    @Test
    fun fatalErrorResetsToggleAndShowsToast() {
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val toggledChats = mutableListOf<Long>()
        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { _, _, _, done ->
                    done(Result.failure(IllegalStateException("PREMIUM_ACCOUNT_REQUIRED")))
                },
                getTargetLanguage = { "en" },
                setTargetLanguage = {},
                postToMain = { it() },
                onMessageTranslated = { _, _ -> },
                onChatTranslationStateChanged = { toggledChats.add(it) },
                onShowToast = { msg, err -> toasts.add(msg to err) },
            )

        val messages = listOf(textMessage(1L), textMessage(2L))
        coordinator.toggleChatTranslation(100L, messages, firstVisible = 0, lastVisible = 1)

        assertFalse(coordinator.isChatTranslated(100L))
        assertEquals(1, toasts.size)
        assertTrue(toasts.first().second)
        assertTrue(toasts.first().first.contains("Premium", ignoreCase = true))
        assertTrue(toggledChats.size >= 2)
    }

    @Test
    fun switchTargetLanguageReRequestsInNewLanguage() {
        val requests = mutableListOf<RequestRecord>()
        var lang = "en"
        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { chatId, messageId, l, done ->
                    requests.add(RequestRecord(chatId, messageId, l, done))
                    done(Result.success(TdApi.FormattedText("$l:$messageId", emptyArray())))
                },
                getTargetLanguage = { lang },
                setTargetLanguage = { lang = it },
                postToMain = { it() },
                onMessageTranslated = { _, _ -> },
                onChatTranslationStateChanged = {},
                onShowToast = { _, _ -> },
            )

        val messages = listOf(textMessage(1L))
        coordinator.toggleChatTranslation(100L, messages, firstVisible = 0, lastVisible = 0)
        assertEquals("en:1" to "en", coordinator.resolveTranslation(messages[0]))

        coordinator.switchTargetLanguage(100L, "fr", messages, firstVisible = 0, lastVisible = 0)
        assertEquals("fr", lang)
        assertEquals("fr:1" to "fr", coordinator.resolveTranslation(messages[0]))
        assertEquals(listOf("en", "fr"), requests.map { it.language })
    }

    @Test
    fun resolveTranslationSkipsTargetLanguageForInactiveChatsAndBlankMessages() {
        var targetLangCalls = 0
        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { _, _, _, _ -> },
                getTargetLanguage = {
                    targetLangCalls++
                    "en"
                },
                setTargetLanguage = {},
                postToMain = { it() },
                onMessageTranslated = { _, _ -> },
                onChatTranslationStateChanged = {},
                onShowToast = { _, _ -> },
            )

        val message = textMessage(1L, text = "Hola")
        assertNull(coordinator.resolveTranslation(message))
        assertEquals(0, targetLangCalls)

        coordinator.toggleChatTranslation(100L, listOf(message), firstVisible = 0, lastVisible = 0)
        targetLangCalls = 0

        val blankMessage = textMessage(2L, text = "   ", mediaCaption = "")
        assertNull(coordinator.resolveTranslation(blankMessage))
        assertEquals(0, targetLangCalls)
    }

    @Test
    fun trimMemoryClearsCacheAndFailedKeysAtTrimThresholdWhilePreservingChatState() {
        val coordinator =
            ChatTranslationCoordinator(
                translateMessage = { _, messageId, _, done ->
                    if (messageId == 1L) {
                        done(Result.success(TdApi.FormattedText("Hello 1", emptyArray())))
                    } else {
                        done(Result.failure(IllegalStateException("temporary network error")))
                    }
                },
                getTargetLanguage = { "en" },
                setTargetLanguage = {},
                postToMain = { it() },
                onMessageTranslated = { _, _ -> },
                onChatTranslationStateChanged = {},
                onShowToast = { _, _ -> },
            )

        val msg1 = textMessage(1L, text = "Hola 1")
        val msg2 = textMessage(2L, text = "Hola 2")
        coordinator.toggleChatTranslation(100L, listOf(msg1, msg2), firstVisible = 0, lastVisible = 1)
        coordinator.hideBar(200L)

        assertEquals(1, coordinator.cachedCountForTesting())
        assertEquals(1, coordinator.failedCountForTesting())

        coordinator.trimMemory(ImageCachePolicy.TRIM_CLEAR_LEVEL - 1)
        assertEquals(1, coordinator.cachedCountForTesting())
        assertEquals(1, coordinator.failedCountForTesting())

        coordinator.trimMemory(ImageCachePolicy.TRIM_CLEAR_LEVEL)
        assertEquals(0, coordinator.cachedCountForTesting())
        assertEquals(0, coordinator.failedCountForTesting())
        assertTrue(coordinator.isChatTranslated(100L))
        assertTrue(coordinator.isBarHidden(200L))
        assertNull(coordinator.resolveTranslation(msg1))
    }
}
