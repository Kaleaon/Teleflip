package com.teleflip.app.telegram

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
@Suppress("LargeClass")
class StoriesFlowTest {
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
    fun fetchStoryDetailMapsPermissionsCountsAndChosenReaction() {
        val story =
            TdApi.Story().apply {
                id = 7
                posterChatId = 100L
                date = 1_800_000_000
                canBeDeleted = true
                canBeReplied = true
                canBeEdited = true
                canGetInteractions = true
                canGetStatistics = true
                canBeForwarded = true
                canToggleIsPostedToChatPage = true
                canSetPrivacySettings = true
                canBeAddedToAlbum = true
                isVisibleOnlyForSelf = true
                hasExpiredViewers = true
                isPostedToChatPage = true
                isBeingPosted = true
                isBeingEdited = true
                repostInfo = TdApi.StoryRepostInfo(TdApi.StoryOriginPublicStory(999L, 3), true)
                isEdited = true
                music =
                    TdApi.Audio().apply {
                        title = " Blue Sky "
                        performer = "The Band"
                    }
                albumIds = intArrayOf(11, 12)
                privacySettings = TdApi.StoryPrivacySettingsContacts(longArrayOf(5L))
                areas =
                    arrayOf(
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLink("https://example.com")),
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLocation(null, null)),
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLink("https://example.org")),
                    )
                chosenReactionType = TdApi.ReactionTypeEmoji("🔥")
                interactionInfo = TdApi.StoryInteractionInfo(42, 3, 9, longArrayOf())
                content = TdApi.StoryContentLive()
                caption = TdApi.FormattedText("Live from Tokyo", emptyArray())
            }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    when (fn) {
                        is TdApi.GetStory -> story
                        else -> TdApi.Ok()
                    }
                },
                hasClient = { true },
                downloadFileSuspending = { null },
                resolveSenderName = { sender ->
                    if ((sender as? TdApi.MessageSenderChat)?.chatId == 999L) "Origin Chat" else ""
                },
            )

        var detail: StorySummary.StoryDetail? = null
        var err: String? = "unset"
        flow.fetchStoryDetail(100L, 7) { d, e ->
            detail = d
            err = e
        }

        assertNull(err)
        assertNotNull(detail)
        assertTrue(detail!!.canBeDeleted)
        assertTrue(detail!!.canBeReplied)
        assertTrue(detail!!.canBeEdited)
        assertTrue(detail!!.canGetInteractions)
        assertEquals("🔥", detail!!.chosenReactionKey)
        assertEquals(42, detail!!.viewCount)
        assertEquals(9, detail!!.reactionCount)
        assertEquals("Live from Tokyo", detail!!.caption)
        assertTrue(detail!!.isVisibleOnlyForSelf)
        assertTrue(detail!!.hasExpiredViewers)
        assertTrue(detail!!.isPostedToChatPage)
        assertTrue(detail!!.isBeingPosted)
        assertTrue(detail!!.isBeingEdited)
        assertTrue(detail!!.isRepost)
        assertEquals("Origin Chat", detail!!.repostOriginName)
        assertTrue(detail!!.repostContentModified)
        assertTrue(detail!!.isEdited)
        assertEquals("Blue Sky — The Band", detail!!.musicLabel)
        assertEquals(2, detail!!.albumCount)
        assertEquals("👥 Contacts only · except 1 person", detail!!.privacyLabel)
        assertEquals("🧩 Stickers: link · location", detail!!.areasLabel)
        assertEquals(listOf("https://example.com", "https://example.org"), detail!!.links.map { it.url })
        assertTrue(detail!!.locations.isEmpty())
        assertTrue(detail!!.canGetStatistics)
        assertTrue(detail!!.canBeForwarded)
        assertTrue(detail!!.canToggleIsPostedToChatPage)
        assertTrue(detail!!.canSetPrivacySettings)
        assertEquals(StorySummary.PostPrivacy.CONTACTS, detail!!.privacy)
        assertEquals(listOf(5L), detail!!.privacyExceptUserIds)
        assertEquals(true to listOf(11, 12), detail!!.canBeAddedToAlbum to detail!!.albumIds)
    }

    @Test
    fun storyAlbumFetchAddAndCreateSendAlbumRequests() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    if (fn is TdApi.GetChatStoryAlbums) {
                        TdApi.StoryAlbums(arrayOf(TdApi.StoryAlbum(11, "Trips", null, null), TdApi.StoryAlbum(12, "", null, null)))
                    } else {
                        TdApi.StoryAlbum(13, "New", null, null)
                    }
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        var choices: List<StorySummary.StoryAlbumChoice>? = null
        flow.fetchStoryAlbums(100L) { albums, error ->
            assertNull(error)
            choices = albums
        }
        assertEquals(listOf(11 to "Trips", 12 to "Album 12"), choices!!.map { it.id to it.name })
        var addedId: Int? = null
        flow.addStoryToAlbum(100L, 11, 7) { albumId, error ->
            assertNull(error)
            addedId = albumId
        }
        var createdId: Int? = null
        flow.createStoryAlbum(100L, "  New  ", 7) { albumId, error ->
            assertNull(error)
            createdId = albumId
        }
        assertEquals(13 to 13, addedId to createdId)
        val add = sent[1] as TdApi.AddStoryAlbumStories
        assertEquals(Triple(100L, 11, listOf(7)), Triple(add.chatId, add.storyAlbumId, add.storyIds.toList()))
        val create = sent[2] as TdApi.CreateStoryAlbum
        assertEquals(Triple(100L, "New", listOf(7)), Triple(create.storyPosterChatId, create.name, create.storyIds.toList()))
        var removedId: Int? = null
        flow.removeStoryFromAlbum(100L, 11, 7) { albumId, error ->
            assertNull(error)
            removedId = albumId
        }
        assertEquals(13, removedId)
        val remove = sent[3] as TdApi.RemoveStoryAlbumStories
        assertEquals(Triple(100L, 11, listOf(7)), Triple(remove.chatId, remove.storyAlbumId, remove.storyIds.toList()))
        var renamedId: Int? = null
        flow.renameStoryAlbum(100L, 11, "  Trips 2026  ") { albumId, error ->
            assertNull(error)
            renamedId = albumId
        }
        assertEquals(13, renamedId)
        val rename = sent[4] as TdApi.SetStoryAlbumName
        assertEquals(Triple(100L, 11, "Trips 2026"), Triple(rename.chatId, rename.storyAlbumId, rename.name))
        var deletedAlbum = false
        flow.deleteStoryAlbum(100L, 11) { deleted, error ->
            assertNull(error)
            deletedAlbum = deleted
        }
        assertTrue(deletedAlbum)
        val delete = sent[5] as TdApi.DeleteStoryAlbum
        assertEquals(100L to 11, delete.chatId to delete.storyAlbumId)
        var blankError: String? = null
        flow.renameStoryAlbum(100L, 11, "   ") { _, error -> blankError = error }
        assertEquals("Album name cannot be empty", blankError)
        assertEquals(6, sent.size)
        var reordered = false
        flow.reorderStoryAlbums(100L, listOf(12, 11)) { moved, error ->
            assertNull(error)
            reordered = moved
        }
        assertTrue(reordered)
        val reorder = sent[6] as TdApi.ReorderStoryAlbums
        assertEquals(100L to listOf(12, 11), reorder.chatId to reorder.storyAlbumIds.toList())
        var invalidError: String? = null
        flow.reorderStoryAlbums(100L, listOf(11, 11)) { _, error -> invalidError = error }
        assertEquals("Album order is invalid", invalidError)
        assertEquals(7, sent.size)
    }

    @Test
    fun fetchStoryAlbumStoriesMapsPageAndLabel() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    val photo =
                        TdApi.Story().apply {
                            id = 21
                            date = 1_800_000_000
                            content = TdApi.StoryContentPhoto()
                            caption = TdApi.FormattedText("  Beach   day  ", emptyArray())
                        }
                    val video =
                        TdApi.Story().apply {
                            id = 22
                            date = 1_800_086_400
                            content = TdApi.StoryContentVideo()
                        }
                    TdApi.Stories(5, arrayOf(photo, video), intArrayOf())
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        var entries: List<StorySummary.AlbumStoryChoice>? = null
        var total = 0
        flow.fetchStoryAlbumStories(100L, 11) { stories, totalCount, error ->
            assertNull(error)
            entries = stories
            total = totalCount
        }
        assertEquals(5, total)
        assertEquals(listOf(21, 22), entries!!.map { it.storyId })
        assertEquals(
            listOf(StorySummary.StoryKind.PHOTO, StorySummary.StoryKind.VIDEO),
            entries!!.map { it.kind },
        )
        val request = sent.single() as TdApi.GetStoryAlbumStories
        assertEquals(100L to listOf(11, 0, 100), request.chatId to listOf(request.storyAlbumId, request.offset, request.limit))
        assertEquals(
            "Story 1/2 — photo, 1d ago — Beach day",
            entries!![0].label(0, 2, 1_800_086_400),
        )
        // Slice 560: the next page is requested by offset, and
        // a negative offset is rejected before any request.
        flow.fetchStoryAlbumStories(100L, 11, 2) { _, _, error -> assertNull(error) }
        val nextPage = sent[1] as TdApi.GetStoryAlbumStories
        assertEquals(2, nextPage.offset)
        var invalidError: String? = null
        flow.fetchStoryAlbumStories(100L, 11, -1) { _, _, error -> invalidError = error }
        assertEquals("Album page is invalid", invalidError)
        assertEquals(2, sent.size)
    }

    @Test
    fun setStoryPrivacySendsSettingsPreservingExclusions() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    TdApi.Ok()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        var ok: Boolean? = null
        var err: String? = "unset"
        flow.setStoryPrivacy(7, StorySummary.PostPrivacy.EVERYONE, listOf(5L, 9L)) { success, error ->
            ok = success
            err = error
        }
        assertEquals(true, ok)
        assertNull(err)
        val request = sent.single() as TdApi.SetStoryPrivacySettings
        assertEquals(7, request.storyId)
        val settings = request.privacySettings as TdApi.StoryPrivacySettingsEveryone
        assertEquals(listOf(5L, 9L), settings.exceptUserIds.toList())
    }

    @Test
    fun toggleStoryPostedToChatPageSendsToggleRequest() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    TdApi.Ok()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        var ok: Boolean? = null
        var err: String? = "unset"
        flow.toggleStoryPostedToChatPage(100L, 7, true) { success, error ->
            ok = success
            err = error
        }
        assertEquals(true, ok)
        assertNull(err)
        assertEquals(1, sent.size)
        val request = sent.single() as TdApi.ToggleStoryIsPostedToChatPage
        assertEquals(100L, request.storyPosterChatId)
        assertEquals(7, request.storyId)
        assertTrue(request.isPostedToChatPage)
    }

    @Test
    fun deleteStorySendsDeleteStoryAndPrunesPosterStateImmediately() {
        val sent = mutableListOf<TdApi.Function<*>>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn)
                    TdApi.Ok()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )

        val now = (System.currentTimeMillis() / 1000).toInt()
        flow.applyChatActiveStories(
            TdApi.ChatActiveStories().apply {
                chatId = 55L
                order = 10L
                maxReadStoryId = 0
                list = TdApi.StoryListMain()
                stories =
                    arrayOf(
                        TdApi.StoryInfo(1, now - 60, false, false),
                        TdApi.StoryInfo(2, now - 30, false, false),
                    )
            },
        )
        assertEquals(listOf(1, 2), flow.storyPosters.value.single().stories.map { it.storyId })

        var ok = false
        var err: String? = "unset"
        flow.deleteStory(55L, 1) { success, error ->
            ok = success
            err = error
        }

        assertTrue(ok)
        assertNull(err)
        val req = sent.single() as TdApi.DeleteStory
        assertEquals(55L, req.storyPosterChatId)
        assertEquals(1, req.storyId)
        assertEquals(listOf(2), flow.storyPosters.value.single().stories.map { it.storyId })
    }

    @Test
    fun deleteStoryPropagatesTdlibErrorWithoutPruning() {
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { throw IllegalStateException("FORBIDDEN") },
                hasClient = { true },
                downloadFileSuspending = { null },
            )
        val now = (System.currentTimeMillis() / 1000).toInt()
        flow.applyChatActiveStories(
            TdApi.ChatActiveStories().apply {
                chatId = 55L
                order = 10L
                list = TdApi.StoryListMain()
                stories = arrayOf(TdApi.StoryInfo(1, now - 60, false, false))
            },
        )

        var ok = true
        var err: String? = null
        flow.deleteStory(55L, 1) { success, error ->
            ok = success
            err = error
        }

        assertFalse(ok)
        assertEquals("FORBIDDEN", err)
        assertEquals(1, flow.storyPosters.value.size)
    }

    @Test
    fun setStoryReactionSendsEmojiAndNullToRemove() {
        val sent = mutableListOf<TdApi.SetStoryReaction>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn as TdApi.SetStoryReaction)
                    TdApi.Ok()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )

        var ok = false
        flow.setStoryReaction(10L, 5, "❤️") { success, _ -> ok = success }
        assertTrue(ok)
        assertEquals("❤️", (sent[0].reactionType as TdApi.ReactionTypeEmoji).emoji)

        ok = false
        flow.setStoryReaction(10L, 5, null) { success, _ -> ok = success }
        assertTrue(ok)
        assertNull(sent[1].reactionType)
    }

    @Test
    fun replyToStorySendsMessageWithInputMessageReplyToStory() {
        val sent = mutableListOf<TdApi.SendMessage>()
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    sent.add(fn as TdApi.SendMessage)
                    TdApi.Message()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )

        var ok = false
        flow.replyToStory(77L, 9, "  Nice shot!  ") { success, _ -> ok = success }
        assertTrue(ok)
        val req = sent.single()
        assertEquals(77L, req.chatId)
        val reply = req.replyTo as TdApi.InputMessageReplyToStory
        assertEquals(77L, reply.storyPosterChatId)
        assertEquals(9, reply.storyId)
        val content = req.inputMessageContent as TdApi.InputMessageText
        assertEquals("Nice shot!", content.text.text)
    }

    @Test
    fun getStoryInteractionsCapsLimitTo27AndMapsActorsAndNextOffset() {
        var capturedRequest: TdApi.GetStoryInteractions? = null
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    capturedRequest = fn as TdApi.GetStoryInteractions
                    TdApi.StoryInteractions(
                        35,
                        1,
                        5,
                        arrayOf(
                            TdApi.StoryInteraction(
                                TdApi.MessageSenderUser(1L),
                                1000,
                                null,
                                TdApi.StoryInteractionTypeView(TdApi.ReactionTypeEmoji("👍")),
                            ),
                            TdApi.StoryInteraction(
                                TdApi.MessageSenderUser(2L),
                                1001,
                                null,
                                TdApi.StoryInteractionTypeForward(TdApi.Message()),
                            ),
                        ),
                        "page_2",
                    )
                },
                hasClient = { true },
                downloadFileSuspending = { null },
                resolveSenderName = { sender ->
                    when ((sender as? TdApi.MessageSenderUser)?.userId) {
                        1L -> "Alice"
                        2L -> "Bob"
                        else -> ""
                    }
                },
            )

        var page: StorySummary.StoryInteractionsPage? = null
        flow.getStoryInteractions(storyId = 12, offset = "", limit = 100) { p, _ -> page = p }

        assertNotNull(capturedRequest)
        assertEquals(12, capturedRequest!!.storyId)
        assertEquals(ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT, capturedRequest!!.limit)
        assertNotNull(page)
        assertEquals(35, page!!.totalCount)
        assertEquals("page_2", page!!.nextOffset)
        assertEquals(2, page!!.items.size)
        assertEquals("Alice", page!!.items[0].actorName)
        assertEquals("👍", page!!.items[0].reactionKey)
        assertEquals("Bob", page!!.items[1].actorName)
        assertTrue(page!!.items[1].isForward)
    }

    @Test
    fun editStoryCaptionSendsEditStoryWithNullContentAndCaption() {
        var captured: TdApi.EditStory? = null
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    captured = fn as TdApi.EditStory
                    TdApi.Ok()
                },
                hasClient = { true },
                downloadFileSuspending = { null },
            )

        var ok = false
        flow.editStoryCaption(88L, 4, "Updated caption") { success, _ -> ok = success }
        assertTrue(ok)
        assertNotNull(captured)
        assertEquals(88L, captured!!.storyPosterChatId)
        assertEquals(4, captured!!.storyId)
        assertNull(captured!!.content)
        assertNull(captured!!.areas)
        assertEquals("Updated caption", captured!!.caption.text)
    }

    @Test
    fun postStoryDeletesLocalFileWhenClientIsUninitialized() {
        val storyFile = File.createTempFile("story_uninit_", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { TdApi.Ok() },
                hasClient = { false },
                downloadFileSuspending = { null },
                ioDispatcher = testDispatcher,
            )

        var posted = true
        var error: String? = null
        flow.postStory(storyFile.absolutePath, StorySummary.StoryKind.PHOTO, "", StorySummary.PostPrivacy.EVERYONE) { ok, err ->
            posted = ok
            error = err
        }

        assertFalse(posted)
        assertEquals("Connecting to Telegram. Try again in a moment.", error)
        assertFalse("Temp story file must be deleted when client is uninitialized", storyFile.exists())
    }

    @Test
    fun postStoryDeletesLocalFileWhenCanPostStoryIsBlocked() {
        val storyFile = File.createTempFile("story_blocked_", ".jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    when (fn) {
                        is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                        is TdApi.CreatePrivateChat -> TdApi.Chat().apply { id = 1L }
                        is TdApi.CanPostStory -> TdApi.CanPostStoryResultPremiumNeeded()
                        else -> TdApi.Ok()
                    }
                },
                hasClient = { true },
                downloadFileSuspending = { null },
                ioDispatcher = testDispatcher,
            )

        var posted = true
        var error: String? = null
        flow.postStory(storyFile.absolutePath, StorySummary.StoryKind.PHOTO, "hi", StorySummary.PostPrivacy.EVERYONE) { ok, err ->
            posted = ok
            error = err
        }

        assertFalse(posted)
        assertEquals("Posting stories needs Telegram Premium", error)
        assertFalse("Temp story file must be deleted when CanPostStory blocks posting", storyFile.exists())
    }

    @Test
    fun postStoryDeletesLocalFileWhenPostStoryThrows() {
        val storyFile = File.createTempFile("story_error_", ".mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn ->
                    when (fn) {
                        is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                        is TdApi.CreatePrivateChat -> TdApi.Chat().apply { id = 1L }
                        is TdApi.CanPostStory -> TdApi.CanPostStoryResultOk()
                        is TdApi.PostStory -> throw IllegalStateException("UPLOAD_FAILED")
                        else -> TdApi.Ok()
                    }
                },
                hasClient = { true },
                downloadFileSuspending = { null },
                ioDispatcher = testDispatcher,
            )

        var posted = true
        var error: String? = null
        flow.postStory(storyFile.absolutePath, StorySummary.StoryKind.VIDEO, "clip", StorySummary.PostPrivacy.CONTACTS) { ok, err ->
            posted = ok
            error = err
        }

        assertFalse(posted)
        assertEquals("UPLOAD_FAILED", error)
        assertFalse("Temp story file must be deleted when PostStory throws", storyFile.exists())
    }

    @Test
    fun postStoryPreservesLocalFileWhenPostStorySucceeds() {
        val storyFile = File.createTempFile("story_ok_", ".jpg").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        try {
            val flow =
                StoriesFlow(
                    scope = testScope,
                    sendQuery = { fn ->
                        when (fn) {
                            is TdApi.GetMe -> TdApi.User().apply { id = 1L }
                            is TdApi.CreatePrivateChat -> TdApi.Chat().apply { id = 1L }
                            is TdApi.CanPostStory -> TdApi.CanPostStoryResultOk()
                            is TdApi.PostStory -> TdApi.Story()
                            else -> TdApi.Ok()
                        }
                    },
                    hasClient = { true },
                    downloadFileSuspending = { null },
                    ioDispatcher = testDispatcher,
                )

            var posted = false
            var error: String? = "unset"
            flow.postStory(storyFile.absolutePath, StorySummary.StoryKind.PHOTO, "ok", StorySummary.PostPrivacy.CLOSE_FRIENDS) { ok, err ->
                posted = ok
                error = err
            }

            assertTrue(posted)
            assertNull(error)
            assertTrue("Temp story file must remain intact while TDLib uploads asynchronously", storyFile.exists())
        } finally {
            storyFile.delete()
        }
    }

    @Test
    fun fetchStoryDetailExtractsLinksAndLocationsWithEdgeCases() {
        val captionText = "Visit https://caption.example/a and Docs or https://example.com"
        val urlStart = captionText.indexOf("https://caption.example/a")
        val docsStart = captionText.indexOf("Docs")
        val dupStart = captionText.indexOf("https://example.com")
        val story =
            TdApi.Story().apply {
                id = 88
                posterChatId = 200L
                date = 1_800_000_100
                content = TdApi.StoryContentLive()
                caption =
                    TdApi.FormattedText(
                        captionText,
                        arrayOf(
                            TdApi.TextEntity(urlStart, "https://caption.example/a".length, TdApi.TextEntityTypeUrl()),
                            TdApi.TextEntity(docsStart, "Docs".length, TdApi.TextEntityTypeTextUrl("https://docs.example/guide")),
                            TdApi.TextEntity(dupStart, "https://example.com".length, TdApi.TextEntityTypeUrl()),
                            TdApi.TextEntity(-1, 5, TdApi.TextEntityTypeUrl()),
                            TdApi.TextEntity(0, 0, TdApi.TextEntityTypeUrl()),
                            TdApi.TextEntity(captionText.length - 2, 10, TdApi.TextEntityTypeUrl()),
                            TdApi.TextEntity(Int.MAX_VALUE, 2, TdApi.TextEntityTypeUrl()),
                            TdApi.TextEntity(docsStart, "Docs".length, TdApi.TextEntityTypeTextUrl("   ")),
                        ),
                    )
                areas =
                    arrayOf(
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLink("  https://example.com  ")),
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLink("   ")),
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLink("https://example.com")),
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeLocation(null, null)),
                        TdApi.StoryArea(
                            null,
                            TdApi.StoryAreaTypeLocation(
                                TdApi.Location(35.65858, 139.74543, 0.0),
                                TdApi.LocationAddress("JP", "", "Tokyo", "Minato"),
                            ),
                        ),
                        TdApi.StoryArea(
                            null,
                            TdApi.StoryAreaTypeLocation(
                                TdApi.Location(48.85837, 2.29448, 0.0),
                                null,
                            ),
                        ),
                        TdApi.StoryArea(null, TdApi.StoryAreaTypeVenue(null)),
                        TdApi.StoryArea(
                            null,
                            TdApi.StoryAreaTypeVenue(TdApi.Venue(null, "No Coords", "Nowhere", "", "", "")),
                        ),
                        TdApi.StoryArea(
                            null,
                            TdApi.StoryAreaTypeVenue(
                                TdApi.Venue(
                                    TdApi.Location(37.7749, -122.4194, 0.0),
                                    "Coffee Shop",
                                    "123 Market St",
                                    "foursquare",
                                    "1",
                                    "cafe",
                                ),
                            ),
                        ),
                    )
            }
        val flow =
            StoriesFlow(
                scope = testScope,
                sendQuery = { fn -> if (fn is TdApi.GetStory) story else TdApi.Ok() },
                hasClient = { true },
                downloadFileSuspending = { null },
            )

        var detail: StorySummary.StoryDetail? = null
        flow.fetchStoryDetail(200L, 88) { d, err ->
            assertNull(err)
            detail = d
        }

        assertNotNull(detail)
        assertEquals("🧩 Stickers: link · location · venue", detail!!.areasLabel)
        assertEquals(
            listOf(
                StorySummary.StoryLink("https://example.com", "https://example.com"),
                StorySummary.StoryLink("https://caption.example/a", "https://caption.example/a"),
                StorySummary.StoryLink("https://docs.example/guide", "Docs"),
            ),
            detail!!.links,
        )
        assertEquals(
            listOf(
                StorySummary.StoryLocation(35.65858, 139.74543, "Minato, Tokyo, JP", null),
                StorySummary.StoryLocation(48.85837, 2.29448, "48.85837, 2.29448", null),
                StorySummary.StoryLocation(37.7749, -122.4194, "Coffee Shop", "123 Market St"),
            ),
            detail!!.locations,
        )
    }
}
