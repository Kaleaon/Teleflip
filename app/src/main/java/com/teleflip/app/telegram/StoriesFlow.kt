package com.teleflip.app.telegram

import com.teleflip.app.model.ReportChatPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.File

/**
 * Stories (active-story list, detail fetch, posting, poster
 * folding), extracted verbatim from TelegramManager
 * (CODE-01 slice 85). TelegramManager keeps delegating stubs
 * and the public [storyPosters] getter; the coroutine scope,
 * query sender, client-presence check, and suspending file
 * download arrive as seams so behaviour is unchanged. The
 * poster state moved with the cluster.
 */
class StoriesFlow(
    private val scope: CoroutineScope,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val hasClient: () -> Boolean,
    private val downloadFileSuspending: suspend (Int) -> String?,
    private val resolveSenderName: suspend (TdApi.MessageSender?) -> String = { "" },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    // Stories (parity A2 step 2): raw poster reports keyed by chatId,
    // folded by StorySummary.applyUpdate; the flow is the render-ready
    // unseen-first poster list step 3's D-pad screen will collect.
    private var storyPosterInputs: Map<Long, StorySummary.PosterInput> = emptyMap()
    private val _storyPosters = MutableStateFlow<List<StorySummary.PosterSummary>>(emptyList())
    val storyPosters: StateFlow<List<StorySummary.PosterSummary>> = _storyPosters.asStateFlow()

    private companion object {
        /** Slice 559: album stories fetched per browser page. */
        const val ALBUM_STORY_PAGE_SIZE = 100
    }

    fun clearStoryPosters() {
        storyPosterInputs = emptyMap()
        _storyPosters.value = emptyList()
    }

    /**
     * Stories fetch (parity A2 step 2): ask TDLib to load the main
     * story list; results arrive as UpdateChatActiveStories updates
     * (one per poster), folded into [storyPosters]. Sent via
     * sendQuery, NOT the shared onResult handler: an Ok/Error there
     * would clear the auth timeout safeguard / set a login error
     * (the exclusive-when trap behind CI 730). A failure just leaves
     * the list empty until the next login or manual reload.
     */
    fun loadActiveStories() {
        scope.launch {
            runCatching { sendQuery(TdApi.LoadActiveStories(TdApi.StoryListMain())) }
        }
    }

    /**
     * Stories detail fetch (parity A2 steps 3–4): OpenStory registers
     * the view, GetStory returns the full story (kind + caption —
     * neither is on StoryInfo), CloseStory ends the view. All via
     * sendQuery, never the shared onResult handler (CI-730 trap).
     * Step 4: a photo/video story's file (largest photo size via
     * [StorySummary.pickPhotoFileId]; the video file, alternative
     * as fallback) is downloaded through the existing suspending
     * path before CloseStory, so the viewer opens on a local path —
     * it cannot wait on message updates, a story has no message.
     * A failed download still returns the text detail. Callback on
     * the manager scope; callers hop to Main for UI.
     */
    fun fetchStoryDetail(
        chatId: Long,
        storyId: Int,
        callback: (StorySummary.StoryDetail?, String?) -> Unit,
    ) {
        scope.launch {
            try {
                runCatching { sendQuery(TdApi.OpenStory(chatId, storyId)) }
                val story = sendQuery(TdApi.GetStory(chatId, storyId, false)) as TdApi.Story
                val (kind, fileId, durationSeconds) = storyMedia(story.content)
                val localPath = if (fileId > 0) downloadFileSuspending(fileId) else null
                val repostOriginName = repostOriginName(story)
                runCatching { sendQuery(TdApi.CloseStory(chatId, storyId)) }
                callback(
                    StorySummary.StoryDetail(
                        kind = kind,
                        caption = story.caption?.text?.ifBlank { null },
                        dateSeconds = story.date,
                        fileId = fileId,
                        localPath = localPath,
                        durationSeconds = durationSeconds,
                        canBeDeleted = story.canBeDeleted,
                        canBeReplied = story.canBeReplied,
                        canBeEdited = story.canBeEdited,
                        canGetInteractions = story.canGetInteractions,
                        chosenReactionKey = ReactionMapper.reactionKey(story.chosenReactionType),
                        viewCount = story.interactionInfo?.viewCount ?: 0,
                        reactionCount = story.interactionInfo?.reactionCount ?: 0,
                        isVisibleOnlyForSelf = story.isVisibleOnlyForSelf,
                        hasExpiredViewers = story.hasExpiredViewers,
                        isPostedToChatPage = story.isPostedToChatPage,
                        isBeingPosted = story.isBeingPosted,
                        isBeingEdited = story.isBeingEdited,
                        isRepost = story.repostInfo != null,
                        repostOriginName = repostOriginName,
                        repostContentModified = story.repostInfo?.isContentModified == true,
                        isEdited = story.isEdited,
                        // Slice 546: soundtrack label only;
                        // never downloads or plays the audio.
                        musicLabel =
                            listOfNotNull(
                                story.music?.title?.trim()?.takeIf { it.isNotEmpty() },
                                story.music?.performer?.trim()?.takeIf { it.isNotEmpty() },
                            ).joinToString(" — ").ifEmpty { null },
                        // Slice 547: album filing count
                        // only; album ids never shown.
                        albumCount = story.albumIds?.size ?: 0,
                        // Slice 548: restricted-audience
                        // label only; never changes
                        // privacy settings.
                        privacyLabel = privacyLabel(story.privacySettings),
                        // Slice 549: interactive-sticker
                        // kinds only; never opens a link
                        // or shares a location.
                        areasLabel = areasLabel(story.areas),
                        // Slice 550: statistics access
                        // only; never fetched here.
                        canGetStatistics = story.canGetStatistics,
                        // Slice 551: forwarding allowed
                        // only; never forwarded here.
                        canBeForwarded = story.canBeForwarded,
                        // Slice 552: gates the chat-page
                        // toggle in Story Actions.
                        canToggleIsPostedToChatPage = story.canToggleIsPostedToChatPage,
                        // Slice 553: gates the Story
                        // Actions privacy menu.
                        canSetPrivacySettings = story.canSetPrivacySettings,
                        privacy = privacyOf(story.privacySettings),
                        privacyExceptUserIds = exceptUserIdsOf(story.privacySettings),
                        privacySelectedUserIds = selectedUserIdsOf(story.privacySettings),
                        // Slice 554: gates the Story
                        // Actions album picker.
                        canBeAddedToAlbum = story.canBeAddedToAlbum,
                        albumIds = story.albumIds?.toList().orEmpty(),
                        links = StoryInteractiveExtractor.extractLinks(story),
                        locations = StoryInteractiveExtractor.extractLocations(story),
                    ),
                    null,
                )
            } catch (e: Exception) {
                runCatching { sendQuery(TdApi.CloseStory(chatId, storyId)) }
                callback(null, e.message ?: "Could not load story")
            }
        }
    }

    /**
     * Restricted-audience label for the viewer
     * (slice 548): null for a public story (or
     * unknown settings) so public stories stay
     * silent; contacts / close friends /
     * selected users / exclusions are named,
     * with user ids counted, never shown.
     * Display only; never changes privacy.
     */
    private fun privacyLabel(settings: TdApi.StoryPrivacySettings?): String? =
        when (settings) {
            is TdApi.StoryPrivacySettingsSelectedUsers ->
                "👤 Selected users" +
                    (settings.userIds?.size?.takeIf { it > 0 }?.let { " ($it)" } ?: "")
            else ->
                privacyOf(settings)?.let {
                    it.viewerLabel(exceptUserIdsOf(settings).size)
                }
        }

    /** Coarse audience of [settings] (slice 553); null = unknown. */
    private fun privacyOf(settings: TdApi.StoryPrivacySettings?): StorySummary.PostPrivacy? =
        when (settings) {
            is TdApi.StoryPrivacySettingsEveryone -> StorySummary.PostPrivacy.EVERYONE
            is TdApi.StoryPrivacySettingsContacts -> StorySummary.PostPrivacy.CONTACTS
            is TdApi.StoryPrivacySettingsCloseFriends -> StorySummary.PostPrivacy.CLOSE_FRIENDS
            is TdApi.StoryPrivacySettingsSelectedUsers -> StorySummary.PostPrivacy.SELECTED_USERS
            else -> null
        }

    /** Excluded user ids of [settings] (slice 553), carried only to preserve them. */
    private fun exceptUserIdsOf(settings: TdApi.StoryPrivacySettings?): List<Long> =
        when (settings) {
            is TdApi.StoryPrivacySettingsEveryone -> settings.exceptUserIds?.toList().orEmpty()
            is TdApi.StoryPrivacySettingsContacts -> settings.exceptUserIds?.toList().orEmpty()
            else -> emptyList()
        }

    /** Selected user ids of [settings], carried so privacy editing can pre-select them. */
    private fun selectedUserIdsOf(settings: TdApi.StoryPrivacySettings?): List<Long> =
        when (settings) {
            is TdApi.StoryPrivacySettingsSelectedUsers -> settings.userIds?.toList().orEmpty()
            else -> emptyList()
        }

    /**
     * Interactive-sticker label for the viewer
     * (slice 549): null when the story carries no
     * areas so plain stories stay silent; otherwise
     * the distinct sticker kinds in story order.
     * Kinds only — link urls, coordinates and
     * reaction counts are never shown, and nothing
     * is opened or tapped. Display only.
     */
    private fun areasLabel(areas: Array<TdApi.StoryArea>?): String? =
        areas.orEmpty().mapNotNull { area ->
            when (area.type) {
                is TdApi.StoryAreaTypeLink -> "link"
                is TdApi.StoryAreaTypeLocation -> "location"
                is TdApi.StoryAreaTypeVenue -> "venue"
                is TdApi.StoryAreaTypeSuggestedReaction -> "reaction"
                is TdApi.StoryAreaTypeMessage -> "message"
                is TdApi.StoryAreaTypeWeather -> "weather"
                is TdApi.StoryAreaTypeUpgradedGift -> "gift"
                null -> null
                else -> "sticker"
            }
        }.distinct().takeIf { it.isNotEmpty() }
            ?.joinToString(" · ", prefix = "🧩 Stickers: ")

    /**
     * Repost origin name for the viewer label (slice
     * 544): the hidden-user poster name TDLib hands
     * us, or the public origin chat's title via the
     * sender-name seam. Null for an original story
     * or an unresolvable origin — the label then
     * just says reposted, never a raw chat id.
     * Display only; resolving a title marks nothing
     * read.
     */
    private suspend fun repostOriginName(story: TdApi.Story): String? =
        when (val origin = story.repostInfo?.origin) {
            is TdApi.StoryOriginHiddenUser -> origin.posterName?.trim()?.takeIf { it.isNotEmpty() }
            is TdApi.StoryOriginPublicStory ->
                resolveSenderName(TdApi.MessageSenderChat(origin.chatId)).trim()
                    .takeIf { it.isNotEmpty() && it != "Unknown" && !it.startsWith("Chat ") }
            else -> null
        }

    /**
     * Post a photo/video story as the current user (parity A2
     * step 6). TDLib wants the Saved Messages chat id when posting
     * on behalf of the current user (postStory docs), so resolve it
     * the same way [openSavedMessages] does. CanPostStory runs
     * first so a Premium/limit block reads as a plain sentence
     * instead of a raw TDLib error after an upload. All via
     * sendQuery, never the shared onResult handler (CI-730 trap).
     * Callback on Main. The story lives [StorySummary
     * .STORY_TTL_SECONDS] (24 h) and is not saved to the profile
     * page; caption may be empty.
     */
    fun postStory(
        filePath: String,
        kind: StorySummary.StoryKind,
        caption: String,
        privacy: StorySummary.PostPrivacy,
        callback: (Boolean, String?) -> Unit,
    ) = postStory(filePath, kind, caption, StorySummary.PostOptions(privacy = privacy), callback)

    fun postStory(
        filePath: String,
        kind: StorySummary.StoryKind,
        caption: String,
        options: StorySummary.PostOptions,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) {
            launchDeleteStoryFile(filePath)
            callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
            return
        }
        val selectedIds = options.selectedUserIds.distinct()
        if (options.privacy == StorySummary.PostPrivacy.SELECTED_USERS && selectedIds.isEmpty()) {
            launchDeleteStoryFile(filePath)
            callback(false, "Select at least one person")
            return
        }
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val saved = sendQuery(TdApi.CreatePrivateChat(me.id, false)) as TdApi.Chat
                val canPost = sendQuery(TdApi.CanPostStory(saved.id))
                if (canPost !is TdApi.CanPostStoryResultOk) {
                    deleteStoryFileOnIo(filePath)
                    withContext(Dispatchers.Main) { callback(false, canPostStoryBlockedReason(canPost)) }
                    return@launch
                }
                val content: TdApi.InputStoryContent =
                    if (kind == StorySummary.StoryKind.VIDEO) {
                        TdApi.InputStoryContentVideo().apply {
                            video = TdApi.InputFileLocal(filePath)
                            addedStickerFileIds = intArrayOf()
                        }
                    } else {
                        TdApi.InputStoryContentPhoto().apply {
                            photo = TdApi.InputFileLocal(filePath)
                            addedStickerFileIds = intArrayOf()
                        }
                    }
                sendQuery(
                    TdApi.PostStory().apply {
                        chatId = saved.id
                        this.content = content
                        this.caption = TdApi.FormattedText(caption, emptyArray())
                        privacySettings = buildStoryPrivacySettings(options.privacy, emptyList(), selectedIds)
                        albumIds = intArrayOf()
                        activePeriod = options.normalizedPeriodSeconds()
                        isPostedToChatPage = options.isPostedToChatPage
                        protectContent = options.protectContent
                    },
                )
                loadActiveStories()
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                deleteStoryFileOnIo(filePath)
                if (e is CancellationException) throw e
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not post story") }
            }
        }
    }

    private fun launchDeleteStoryFile(filePath: String) {
        if (filePath.isBlank()) return
        scope.launch(ioDispatcher) { runCatching { File(filePath).delete() } }
    }

    private suspend fun deleteStoryFileOnIo(filePath: String) {
        if (filePath.isBlank()) return
        withContext(NonCancellable + ioDispatcher) { runCatching { File(filePath).delete() } }
    }

    /** Plain-language CanPostStory block (A2 step 6). */
    private fun canPostStoryBlockedReason(result: TdApi.Object): String =
        when (result) {
            is TdApi.CanPostStoryResultPremiumNeeded -> "Posting stories needs Telegram Premium"
            is TdApi.CanPostStoryResultActiveStoryLimitExceeded -> "Too many active stories right now"
            is TdApi.CanPostStoryResultWeeklyLimitExceeded -> "Weekly story limit reached"
            is TdApi.CanPostStoryResultMonthlyLimitExceeded -> "Monthly story limit reached"
            is TdApi.CanPostStoryResultLiveStoryIsActive -> "A live story is already active"
            is TdApi.CanPostStoryResultBoostNeeded -> "This chat needs more boosts to post stories"
            else -> "Stories can't be posted right now"
        }

    fun applyChatActiveStories(active: TdApi.ChatActiveStories) {
        val input =
            StorySummary.PosterInput(
                chatId = active.chatId,
                order = active.order,
                maxReadStoryId = active.maxReadStoryId,
                stories =
                    (active.stories ?: emptyArray()).filterNotNull().map { info ->
                        StorySummary.StoryInput(
                            storyId = info.storyId,
                            dateSeconds = info.date,
                            isForCloseFriends = info.isForCloseFriends,
                            isLive = info.isLive,
                        )
                    },
                isArchivedList = active.list is TdApi.StoryListArchive,
            )
        synchronized(this) {
            storyPosterInputs = StorySummary.applyUpdate(storyPosterInputs, input)
            _storyPosters.value =
                StorySummary.summarize(
                    storyPosterInputs.values.toList(),
                    (System.currentTimeMillis() / 1000).toInt(),
                )
        }
    }

    fun removeStory(
        chatId: Long,
        storyId: Int,
    ) {
        synchronized(this) {
            storyPosterInputs = StoryActionsHelper.removeStory(storyPosterInputs, chatId, storyId)
            _storyPosters.value =
                StorySummary.summarize(
                    storyPosterInputs.values.toList(),
                    (System.currentTimeMillis() / 1000).toInt(),
                )
        }
    }

    /**
     * Delete a story via sendQuery and immediately prune it from
     * local poster state upon TDLib success.
     */
    fun deleteStory(
        chatId: Long,
        storyId: Int,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) return callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                sendQuery(TdApi.DeleteStory(chatId, storyId))
                removeStory(chatId, storyId)
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not delete story") }
            }
        }
    }

    /**
     * Slice 552: post a story to the chat page, or remove it,
     * via TdApi.ToggleStoryIsPostedToChatPage. Callers gate
     * this on StoryDetail.canToggleIsPostedToChatPage.
     */
    fun toggleStoryPostedToChatPage(
        chatId: Long,
        storyId: Int,
        isPostedToChatPage: Boolean,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) return callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                sendQuery(TdApi.ToggleStoryIsPostedToChatPage(chatId, storyId, isPostedToChatPage))
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not update chat page posting") }
            }
        }
    }

    /**
     * Slice 553: change a story's audience via
     * TdApi.SetStoryPrivacySettings (own story, so
     * storyId only). Callers gate this on
     * StoryDetail.canSetPrivacySettings and pass the
     * detail's exclusions back so they survive the
     * change instead of being silently cleared.
     */
    fun setStoryPrivacy(
        storyId: Int,
        privacy: StorySummary.PostPrivacy,
        exceptUserIds: List<Long>,
        selectedUserIds: List<Long> = emptyList(),
        callback: (Boolean, String?) -> Unit,
    ) = setStoryPrivacyImpl(scope, hasClient, sendQuery, SetStoryPrivacyRequest(storyId, privacy, exceptUserIds, selectedUserIds, callback))

    /** Forward an eligible story into [targetChatId] via [TdApi.InputMessageStory]. */
    fun forwardStory(
        targetChatId: Long,
        storyPosterChatId: Long,
        storyId: Int,
        callback: (Boolean, String?) -> Unit,
    ) = forwardStoryImpl(scope, hasClient, sendQuery, targetChatId, storyPosterChatId, storyId, callback)

    /**
     * Slice 554: story albums for [chatId] via
     * TdApi.GetChatStoryAlbums, for the album picker.
     * Callers gate this on StoryDetail.canBeAddedToAlbum.
     */
    fun fetchStoryAlbums(
        chatId: Long,
        callback: (List<StorySummary.StoryAlbumChoice>, String?) -> Unit,
    ) {
        if (!hasClient()) return callback(emptyList(), TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                val albums = (sendQuery(TdApi.GetChatStoryAlbums(chatId)) as TdApi.StoryAlbums).albums.orEmpty()
                val choices = albums.map { StorySummary.StoryAlbumChoice(it.id, it.name.orEmpty().trim().ifEmpty { "Album ${it.id}" }) }
                withContext(Dispatchers.Main) { callback(choices, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(emptyList(), e.message ?: "Could not load story albums") }
            }
        }
    }

    /**
     * Slice 559: stories filed in one album via
     * TdApi.GetStoryAlbumStories, for the album browser.
     * Slice 560: [offset] pages beyond the first page.
     * Listing only — opening a story goes through
     * [fetchStoryDetail], which registers the view.
     */
    fun fetchStoryAlbumStories(
        chatId: Long,
        albumId: Int,
        offset: Int = 0,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) {
        if (offset < 0) return callback(emptyList(), 0, "Album page is invalid")
        val request = TdApi.GetStoryAlbumStories(chatId, albumId, offset, ALBUM_STORY_PAGE_SIZE)
        fetchStoryPage(request, "Could not load album stories", callback)
    }

    /**
     * Slice 561: archived stories for [chatId] via
     * TdApi.GetChatArchivedStories, for the archive browser.
     * [fromStoryId] pages: pass the last story id already
     * listed (0 for the first page). Listing only — opening a
     * story goes through [fetchStoryDetail], which registers
     * the view.
     */
    fun fetchArchivedStories(
        chatId: Long,
        fromStoryId: Int = 0,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) {
        if (fromStoryId < 0) return callback(emptyList(), 0, "Archive page is invalid")
        val request = TdApi.GetChatArchivedStories(chatId, fromStoryId, ALBUM_STORY_PAGE_SIZE)
        fetchStoryPage(request, "Could not load archived stories", callback)
    }

    /**
     * Paged posted/pinned stories on a user or channel profile via
     * [TdApi.GetChatPostedToChatPageStories].
     */
    fun fetchPostedStories(
        chatId: Long,
        fromStoryId: Int = 0,
        limit: Int = ALBUM_STORY_PAGE_SIZE,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) {
        if (fromStoryId < 0) return callback(emptyList(), 0, "Posted stories page is invalid")
        val cappedLimit = limit.coerceIn(1, ALBUM_STORY_PAGE_SIZE)
        val request = TdApi.GetChatPostedToChatPageStories(chatId, fromStoryId, cappedLimit)
        fetchStoryPage(request, "Could not load posted stories", callback)
    }

    /** Slice 561: shared album/archive page fetch + mapping. */
    private fun fetchStoryPage(
        request: TdApi.Function<*>,
        failure: String,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) {
        if (!hasClient()) return callback(emptyList(), 0, TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                val page = sendQuery(request) as TdApi.Stories
                withContext(Dispatchers.Main) { callback(storyChoices(page) { storyMedia(it).first }, page.totalCount, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(emptyList(), 0, e.message ?: failure) }
            }
        }
    }

    /**
     * Slice 562: pin or unpin a chat-page story via
     * TdApi.SetChatPinnedStories, which takes the FULL pinned
     * list — so the current pinned ids are fetched first
     * (GetChatPostedToChatPageStories) and only this story is
     * toggled in that list; sending just this id would unpin
     * every other pinned story. Callback gets the new state.
     */
    fun togglePinnedStory(
        chatId: Long,
        storyId: Int,
        callback: (Boolean?, String?) -> Unit,
    ) = togglePinnedStoryImpl(scope, hasClient, sendQuery, chatId, storyId, callback)

    /**
     * Slice 563: report someone else's story via
     * TdApi.ReportStory, the same step flow as ReportChat:
     * submit an empty option id and Telegram answers with the
     * next step (choose an option, add text, or done), mapped
     * onto [ReportChatPolicy.Step] for the D-pad walk.
     */
    fun reportStory(
        chatId: Long,
        storyId: Int,
        optionId: ByteArray,
        text: String,
        callback: (ReportChatPolicy.Step?, String?) -> Unit,
    ) = reportStoryImpl(scope, hasClient, sendQuery, ReportStoryRequest(chatId, storyId, optionId, text, callback))

    /** Slice 554: file a story into an existing album. */
    fun addStoryToAlbum(
        chatId: Long,
        albumId: Int,
        storyId: Int,
        callback: (Int?, String?) -> Unit,
    ) = storyAlbumRequest(TdApi.AddStoryAlbumStories(chatId, albumId, intArrayOf(storyId)), "Could not add story to album", callback)

    /** Slice 555: remove a story from an album it is filed in. */
    fun removeStoryFromAlbum(
        chatId: Long,
        albumId: Int,
        storyId: Int,
        callback: (Int?, String?) -> Unit,
    ) = storyAlbumRequest(TdApi.RemoveStoryAlbumStories(chatId, albumId, intArrayOf(storyId)), "Could not remove story from album", callback)

    /** Slice 554: create an album holding this story. */
    fun createStoryAlbum(
        chatId: Long,
        name: String,
        storyId: Int,
        callback: (Int?, String?) -> Unit,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return callback(null, "Album name cannot be empty")
        storyAlbumRequest(TdApi.CreateStoryAlbum(chatId, trimmed, intArrayOf(storyId)), "Could not create story album", callback)
    }

    /** Slice 556: rename an existing story album. */
    fun renameStoryAlbum(
        chatId: Long,
        albumId: Int,
        name: String,
        callback: (Int?, String?) -> Unit,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return callback(null, "Album name cannot be empty")
        storyAlbumRequest(TdApi.SetStoryAlbumName(chatId, albumId, trimmed), "Could not rename story album", callback)
    }

    /** Slice 557: delete a story album; the stories themselves stay. */
    fun deleteStoryAlbum(
        chatId: Long,
        albumId: Int,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) return callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                sendQuery(TdApi.DeleteStoryAlbum(chatId, albumId))
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not delete story album") }
            }
        }
    }

    /** Slice 558: reorder story albums; [albumIds] is the full new order. */
    fun reorderStoryAlbums(
        chatId: Long,
        albumIds: List<Int>,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (albumIds.isEmpty() || albumIds.distinct().size != albumIds.size) {
            return callback(false, "Album order is invalid")
        }
        if (!hasClient()) return callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                sendQuery(TdApi.ReorderStoryAlbums(chatId, albumIds.toIntArray()))
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not reorder story albums") }
            }
        }
    }

    private fun storyAlbumRequest(
        request: TdApi.Function<*>,
        failMessage: String,
        callback: (Int?, String?) -> Unit,
    ) {
        if (!hasClient()) return callback(null, TelegramCallbackErrors.notInitialized("StoriesFlow"))
        scope.launch {
            try {
                val album = sendQuery(request) as? TdApi.StoryAlbum
                withContext(Dispatchers.Main) { callback(album?.id, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(null, e.message ?: failMessage) }
            }
        }
    }

    /**
     * Set or clear (when [reactionKey] is null/blank) a reaction on
     * a story via sendQuery.
     */
    fun setStoryReaction(
        chatId: Long,
        storyId: Int,
        reactionKey: String?,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) {
            callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
            return
        }
        val reactionType =
            if (reactionKey.isNullOrBlank()) {
                null
            } else {
                ReactionMapper.toTdReactionType(reactionKey)
            }
        if (!reactionKey.isNullOrBlank() && reactionType == null) {
            callback(false, "Unsupported reaction")
            return
        }
        scope.launch {
            try {
                sendQuery(TdApi.SetStoryReaction(chatId, storyId, reactionType, true))
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not update story reaction") }
            }
        }
    }

    /**
     * Reply to a story by sending a private chat message linked with
     * [TdApi.InputMessageReplyToStory] via sendQuery.
     */
    fun replyToStory(
        chatId: Long,
        storyId: Int,
        text: String,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) {
            callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
            return
        }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            callback(false, "Reply cannot be empty")
            return
        }
        scope.launch {
            try {
                val request =
                    TdApi.SendMessage(
                        chatId,
                        null,
                        TdApi.InputMessageReplyToStory(chatId, storyId),
                        null,
                        null,
                        TdApi.InputMessageText(TdApi.FormattedText(trimmed, emptyArray()), null, true),
                    )
                sendQuery(request)
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not reply to story") }
            }
        }
    }

    /**
     * Fetch paged viewers and reactions for a story via sendQuery,
     * capped to [ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT] (27)
     * entries per page for 1 GB RAM flip-phone memory safety.
     */
    fun getStoryInteractions(
        storyId: Int,
        offset: String = "",
        limit: Int = ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT,
        callback: (StorySummary.StoryInteractionsPage?, String?) -> Unit,
    ) {
        if (!hasClient()) {
            callback(null, TelegramCallbackErrors.notInitialized("StoriesFlow"))
            return
        }
        val cappedLimit = limit.coerceIn(1, ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT)
        scope.launch {
            try {
                val request =
                    TdApi.GetStoryInteractions(
                        storyId,
                        "",
                        false,
                        false,
                        true,
                        offset,
                        cappedLimit,
                    )
                val response = sendQuery(request) as TdApi.StoryInteractions
                val items =
                    response.interactions.orEmpty().map { interaction ->
                        val actorName = resolveSenderName(interaction.actorId).ifBlank { "Unknown" }
                        val view = interaction.type as? TdApi.StoryInteractionTypeView
                        StorySummary.StoryInteractionItem(
                            actorName = actorName,
                            reactionKey = ReactionMapper.reactionKey(view?.chosenReactionType),
                            isForward = interaction.type is TdApi.StoryInteractionTypeForward,
                            isRepost = interaction.type is TdApi.StoryInteractionTypeRepost,
                            dateSeconds = interaction.interactionDate,
                        )
                    }
                val page =
                    StorySummary.StoryInteractionsPage(
                        totalCount = response.totalCount,
                        totalReactionCount = response.totalReactionCount,
                        items = items,
                        nextOffset = response.nextOffset.orEmpty(),
                    )
                withContext(Dispatchers.Main) { callback(page, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(null, e.message ?: "Could not load story viewers") }
            }
        }
    }

    /** Edit only the caption of a user-owned story via sendQuery. */
    fun editStoryCaption(
        chatId: Long,
        storyId: Int,
        caption: String,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) {
            callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.EditStory(
                        chatId,
                        storyId,
                        null,
                        null,
                        TdApi.FormattedText(caption, emptyArray()),
                    ),
                )
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not edit story caption") }
            }
        }
    }
}

private class SetStoryPrivacyRequest(
    val storyId: Int,
    val privacy: StorySummary.PostPrivacy,
    val exceptUserIds: List<Long>,
    val selectedUserIds: List<Long>,
    val callback: (Boolean, String?) -> Unit,
)

private fun setStoryPrivacyImpl(
    scope: CoroutineScope,
    hasClient: () -> Boolean,
    sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    request: SetStoryPrivacyRequest,
) {
    if (!hasClient()) return request.callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
    val selected = request.selectedUserIds.distinct()
    if (request.privacy == StorySummary.PostPrivacy.SELECTED_USERS && selected.isEmpty()) {
        return request.callback(false, "Select at least one person")
    }
    scope.launch {
        try {
            val settings = buildStoryPrivacySettings(request.privacy, request.exceptUserIds, selected)
            sendQuery(TdApi.SetStoryPrivacySettings(request.storyId, settings))
            withContext(Dispatchers.Main) { request.callback(true, null) }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { request.callback(false, e.message ?: "Could not change story privacy") }
        }
    }
}

private fun forwardStoryImpl(
    scope: CoroutineScope,
    hasClient: () -> Boolean,
    sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    targetChatId: Long,
    storyPosterChatId: Long,
    storyId: Int,
    callback: (Boolean, String?) -> Unit,
) {
    if (storyId <= 0) return callback(false, "Story is invalid")
    if (!hasClient()) return callback(false, TelegramCallbackErrors.notInitialized("StoriesFlow"))
    scope.launch {
        try {
            val request =
                TdApi.SendMessage(
                    targetChatId,
                    null,
                    null,
                    null,
                    null,
                    TdApi.InputMessageStory(storyPosterChatId, storyId),
                )
            sendQuery(request)
            withContext(Dispatchers.Main) { callback(true, null) }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not forward story") }
        }
    }
}

private fun buildStoryPrivacySettings(
    privacy: StorySummary.PostPrivacy,
    exceptUserIds: List<Long>,
    selectedUserIds: List<Long>,
): TdApi.StoryPrivacySettings =
    when (privacy) {
        StorySummary.PostPrivacy.EVERYONE ->
            TdApi.StoryPrivacySettingsEveryone(exceptUserIds.toLongArray())
        StorySummary.PostPrivacy.CONTACTS ->
            TdApi.StoryPrivacySettingsContacts(exceptUserIds.toLongArray())
        StorySummary.PostPrivacy.CLOSE_FRIENDS ->
            TdApi.StoryPrivacySettingsCloseFriends()
        StorySummary.PostPrivacy.SELECTED_USERS ->
            TdApi.StoryPrivacySettingsSelectedUsers(selectedUserIds.distinct().toLongArray())
    }

/**
 * Kind + downloadable file for one story's content (A2 steps
 * 3–4, extracted for detekt complexity): largest photo size,
 * else the video file with the alternative as fallback.
 * fileId 0 = nothing to download (live / unsupported).
 */
private fun storyMedia(content: TdApi.StoryContent?): Triple<StorySummary.StoryKind, Int, Int> =
    when (content) {
        is TdApi.StoryContentPhoto ->
            Triple(
                StorySummary.StoryKind.PHOTO,
                StorySummary.pickPhotoFileId(
                    (content.photo?.sizes ?: emptyArray()).filterNotNull().map { size ->
                        StorySummary.PhotoSizeInput(size.photo?.id ?: 0, size.width, size.height)
                    },
                ),
                0,
            )
        is TdApi.StoryContentVideo -> {
            val video = content.video ?: content.alternativeVideo
            Triple(
                StorySummary.StoryKind.VIDEO,
                video?.video?.id ?: 0,
                (video?.duration ?: 0.0).toInt(),
            )
        }
        is TdApi.StoryContentLive -> Triple(StorySummary.StoryKind.LIVE, 0, 0)
        else -> Triple(StorySummary.StoryKind.UNSUPPORTED, 0, 0)
    }

/** Slice 562: fetch-then-toggle body of [StoriesFlow.togglePinnedStory]. */
private fun togglePinnedStoryImpl(
    scope: CoroutineScope,
    hasClient: () -> Boolean,
    sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    chatId: Long,
    storyId: Int,
    callback: (Boolean?, String?) -> Unit,
) {
    if (storyId <= 0) return callback(null, "Story is invalid")
    if (!hasClient()) return callback(null, TelegramCallbackErrors.notInitialized("StoriesFlow"))
    scope.launch {
        try {
            val page = sendQuery(TdApi.GetChatPostedToChatPageStories(chatId, 0, 100)) as TdApi.Stories
            val pinned = (page.pinnedStoryIds ?: intArrayOf()).toList().distinct()
            val updated = if (storyId in pinned) pinned - storyId else pinned + storyId
            sendQuery(TdApi.SetChatPinnedStories(chatId, updated.toIntArray()))
            withContext(Dispatchers.Main) { callback(storyId in updated, null) }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { callback(null, e.message ?: "Could not update pinned stories") }
        }
    }
}

/** Slice 561: one Stories page as browser rows. */
private fun storyChoices(
    page: TdApi.Stories,
    kindOf: (TdApi.StoryContent?) -> StorySummary.StoryKind,
): List<StorySummary.AlbumStoryChoice> =
    page.stories.orEmpty().filterNotNull().map { story ->
        StorySummary.AlbumStoryChoice(story.id, story.date, kindOf(story.content), story.caption?.text?.ifBlank { null })
    }

/** Slice 563: one ReportStory step's inputs. */
private class ReportStoryRequest(
    val chatId: Long,
    val storyId: Int,
    val optionId: ByteArray,
    val text: String,
    val callback: (ReportChatPolicy.Step?, String?) -> Unit,
)

/** Slice 563: step-flow body of [StoriesFlow.reportStory]. */
private fun reportStoryImpl(
    scope: CoroutineScope,
    hasClient: () -> Boolean,
    sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    request: ReportStoryRequest,
) {
    if (request.storyId <= 0) return request.callback(null, "Story is invalid")
    if (!hasClient()) return request.callback(null, TelegramCallbackErrors.notInitialized("StoriesFlow"))
    scope.launch {
        try {
            val result =
                sendQuery(TdApi.ReportStory(request.chatId, request.storyId, request.optionId, request.text)) as TdApi.ReportStoryResult
            val step =
                when (result) {
                    is TdApi.ReportStoryResultOk -> ReportChatPolicy.Step.Done
                    is TdApi.ReportStoryResultOptionRequired ->
                        ReportChatPolicy.Step.ChooseOption(
                            result.title ?: "",
                            result.options.orEmpty().filterNotNull().map {
                                ReportChatPolicy.OptionInfo(it.id ?: ByteArray(0), it.text ?: "")
                            },
                        )
                    is TdApi.ReportStoryResultTextRequired ->
                        ReportChatPolicy.Step.EnterText(result.optionId ?: ByteArray(0), result.isOptional)
                    else -> null
                }
            withContext(Dispatchers.Main) { request.callback(step, if (step == null) "Could not report this story" else null) }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) { request.callback(null, e.message ?: "Could not report this story") }
        }
    }
}
