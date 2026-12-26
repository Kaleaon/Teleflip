package com.teleflip.app.telegram

import com.teleflip.app.model.TdlibErrorPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class StoriesPublishAndForwardFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        testScope = CoroutineScope(SupervisorJob() + testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun postStoryWithOptionsPopulatesPeriodProfilePinProtectContentAndSelectedUsers() {
        val storyFile = File.createTempFile("story_opts_", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        var capturedPost: TdApi.PostStory? = null
        try {
            val flow =
                StoriesFlow(
                    scope = testScope,
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                            is TdApi.CreatePrivateChat -> TdApi.Chat().apply { id = 1L }
                            is TdApi.CanPostStory -> TdApi.CanPostStoryResultOk()
                            is TdApi.PostStory -> {
                                capturedPost = fn
                                TdApi.Story()
                            }
                            else -> TdApi.Ok()
                        }
                    },
                    hasClient = { true },
                    downloadFileSuspending = { null },
                    ioDispatcher = testDispatcher,
                )
            val opts =
                StorySummary.PostOptions(
                    activePeriodSeconds = 48 * 3600,
                    privacy = StorySummary.PostPrivacy.SELECTED_USERS,
                    selectedUserIds = listOf(10L, 20L, 10L),
                    isPostedToChatPage = true,
                    protectContent = true,
                )
            var posted = false
            var err: String? = "unset"
            flow.postStory(storyFile.absolutePath, StorySummary.StoryKind.PHOTO, "Sunset", opts) { ok, error ->
                posted = ok
                err = error
            }
            assertTrue(posted)
            assertNull(err)
            assertNotNull(capturedPost)
            assertEquals(48 * 3600, capturedPost!!.activePeriod)
            assertTrue(capturedPost!!.isPostedToChatPage)
            assertTrue(capturedPost!!.protectContent)
            val privacy = capturedPost!!.privacySettings as TdApi.StoryPrivacySettingsSelectedUsers
            assertEquals(listOf(10L, 20L), privacy.userIds.toList())
        } finally {
            storyFile.delete()
        }
    }

    @Test
    fun postStoryRejectsSelectedUsersWhenEmptyAndDeletesFile() {
        val storyFile = File.createTempFile("story_empty_sel_", ".jpg").apply { writeBytes(byteArrayOf(1)) }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { TdApi.Ok() },
                hasClient = { true },
                downloadFileSuspending = { null },
                ioDispatcher = testDispatcher,
            )
        var posted = true
        var err: String? = null
        flow.postStory(
            storyFile.absolutePath,
            StorySummary.StoryKind.PHOTO,
            "",
            StorySummary.PostOptions(privacy = StorySummary.PostPrivacy.SELECTED_USERS, selectedUserIds = emptyList()),
        ) { ok, error ->
            posted = ok
            err = error
        }
        assertFalse(posted)
        assertEquals("Select at least one person", err)
        assertFalse(storyFile.exists())
    }

    @Test
    fun setStoryPrivacySupportsSelectedUsersAndMapsInDetail() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val story =
            TdApi.Story().apply {
                id = 9
                posterChatId = 100L
                date = 1_800_000_000
                canSetPrivacySettings = true
                privacySettings = TdApi.StoryPrivacySettingsSelectedUsers(longArrayOf(3L, 8L))
                content = TdApi.StoryContentLive()
            }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    if (fn is TdApi.GetStory) story else TdApi.Ok()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        var detail: StorySummary.StoryDetail? = null
        flow.fetchStoryDetail(100L, 9) { d, _ -> detail = d }
        assertEquals(StorySummary.PostPrivacy.SELECTED_USERS, detail!!.privacy)
        assertEquals(listOf(3L, 8L), detail!!.privacySelectedUserIds)
        assertEquals("👤 Selected users (2)", detail!!.privacyLabel)

        var ok = false
        flow.setStoryPrivacy(9, StorySummary.PostPrivacy.SELECTED_USERS, emptyList(), listOf(11L, 12L)) { success, error ->
            assertNull(error)
            ok = success
        }
        assertTrue(ok)
        val req = sent.last() as TdApi.SetStoryPrivacySettings
        val settings = req.privacySettings as TdApi.StoryPrivacySettingsSelectedUsers
        assertEquals(listOf(11L, 12L), settings.userIds.toList())
    }

    @Test
    fun forwardStorySendsInputMessageStoryAndFetchPostedStoriesPages() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    when (fn) {
                        is TdApi.GetChatPostedToChatPageStories ->
                            TdApi.Stories(
                                4,
                                arrayOf(
                                    TdApi.Story().apply {
                                        id = 50
                                        date = 1_800_000_000
                                        content = TdApi.StoryContentPhoto()
                                        caption = TdApi.FormattedText("Pinned shot", emptyArray())
                                    },
                                ),
                                intArrayOf(50),
                            )
                        else -> TdApi.Message()
                    }
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )

        var forwarded = false
        flow.forwardStory(targetChatId = 300L, storyPosterChatId = 100L, storyId = 50) { ok, err ->
            assertNull(err)
            forwarded = ok
        }
        assertTrue(forwarded)
        val sendReq = sent[0] as TdApi.SendMessage
        assertEquals(300L, sendReq.chatId)
        val storyContent = sendReq.inputMessageContent as TdApi.InputMessageStory
        assertEquals(100L, storyContent.storyPosterChatId)
        assertEquals(50, storyContent.storyId)

        var postedEntries: List<StorySummary.AlbumStoryChoice>? = null
        var total = 0
        flow.fetchPostedStories(chatId = 100L, fromStoryId = 0, limit = 50) { entries, count, err ->
            assertNull(err)
            postedEntries = entries
            total = count
        }
        assertEquals(4, total)
        assertEquals(listOf(50), postedEntries!!.map { it.storyId })
        val postedReq = sent[1] as TdApi.GetChatPostedToChatPageStories
        assertEquals(100L, postedReq.chatId)
        assertEquals(0, postedReq.fromStoryId)
        assertEquals(50, postedReq.limit)

        var invalidErr: String? = null
        flow.fetchPostedStories(chatId = 100L, fromStoryId = -1) { _, _, err -> invalidErr = err }
        assertEquals("Posted stories page is invalid", invalidErr)
    }

    @Test
    fun tdlibErrorPolicyMapsStoryPeriodAndForwardErrorsToPlainLanguage() {
        assertEquals(
            "Custom story expiration requires Telegram Premium.",
            TdlibErrorPolicy.formatUserError(message = "STORY_PERIOD_INVALID"),
        )
        assertEquals(
            "This story cannot be forwarded.",
            TdlibErrorPolicy.formatUserError(message = "STORY_CANNOT_BE_FORWARDED"),
        )
        assertEquals(
            "This story cannot be forwarded.",
            TdlibErrorPolicy.formatUserError(message = "CHAT_FORWARDS_RESTRICTED"),
        )
    }
}
