package com.teleflip.app.ui

import android.app.Activity
import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.ReactionMapper
import com.teleflip.app.telegram.StoryActionsHelper
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Host seams for [StoriesDialogs] that stay in MainActivity. */
interface StoriesHost {
    fun launchStoryPicker(mimeType: String)

    fun takePickerUriPermission(uri: Uri): Boolean

    fun openMediaViewer(
        msg: MessageModel,
        onStepAdjacent: ((Int) -> Boolean)? = null,
        onOptions: (() -> Unit)? = null,
    ): MediaViewerDialog
}

/**
 * Stories list, poster story list + detail viewer stepping, and
 * the post-a-story flow (pick photo/video, caption, privacy).
 *
 * CODE-01 slice 13 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the story
 * picker / URI permission / media viewer through [host].
 * Behaviour unchanged: the same menus, SAF copy route and
 * `TelegramManager` calls. The group/profile photo picker
 * handlers that sat between these functions stay in
 * `MainActivity` with their own launchers.
 */
class StoriesDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: StoriesHost,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    /**
     * Stories list (parity A2 step 3): D-pad rows from the
     * manager's storyPosters flow (unseen-first), titles from the
     * loaded chat list. Center on a poster opens their story
     * list; Center on a story fetches its detail (kind + caption,
     * view receipt via Open/CloseStory). Photo/video rendering
     * is the next chunk. RSK backs out at every level.
     */
    fun showStoriesList() {
        telegramManager.loadActiveStories()
        val posters = telegramManager.storyPosters.value
        val titles = telegramManager.chats.value.associate { it.id to it.title }
        val now = (System.currentTimeMillis() / 1000).toInt()
        val options = mutableListOf<MenuOption>()
        // A2 step 6: posting lives at the top, and the menu shows
        // even with no active stories so posting is always reachable.
        options.add(MenuOption(1, UiText.resource(R.string.menu_stories_dialogs_post_a_story)) { showPostStoryMenu() })
        // Slice 561: own archived stories, browsable like an album.
        // A private chat's id is the user id in TDLib.
        telegramManager.currentUser.value?.userId?.takeIf { it != 0L }?.let { ownChatId ->
            val host = StoryAlbumHost(activity, telegramManager, notify, commitInputEngines, ::openAlbumStory)
            options.add(archivedStoriesOption(options.size + 1, ownChatId, host))
        }
        posters.forEach { poster ->
            val title = titles[poster.chatId] ?: "Chat #${poster.chatId}"
            options.add(
                MenuOption(options.size + 1, StorySummary.rowLabel(poster, title, now)) {
                    showPosterStories(poster, title)
                },
            )
        }
        OptionsMenuDialog(activity, "📖 Stories", options).show()
    }

    /** Post-a-story entry (A2 step 6): pick a photo or a video. */
    private fun showPostStoryMenu() {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_stories_dialogs_photo_story)) { host.launchStoryPicker("image/*") },
                MenuOption(2, UiText.resource(R.string.menu_stories_dialogs_video_story)) { host.launchStoryPicker("video/*") },
            )
        OptionsMenuDialog(activity, "➕ Post a story", options, onCancel = { showStoriesList() }).show()
    }

    /**
     * Copy the picked story file into the cache (same SAF route as
     * attach, no storage permission), then caption → privacy →
     * post. Runs without an active chat, unlike handlePickerResult.
     */
    fun handleStoryPickerResult(result: ActivityResult) {
        val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        if (uri == null) return
        activity.lifecycleScope.launch {
            // NonCancellable: finishing/destroying the activity mid-copy
            // cancels lifecycleScope, which would discard the copy
            // result and leak the copied cache file instead of
            // deleting it in the not-active branch below.
            withContext(NonCancellable) {
                when (val copyResult = copyStoryUriToCache(activity, host, uri, ioDispatcher)) {
                    is StoryCopyResult.Success -> {
                        if (isActivityActive()) {
                            showStoryCaptionDialog(copyResult.file.absolutePath, copyResult.kind)
                        } else {
                            withContext(ioDispatcher) { deleteStoryCacheFile(copyResult.file.absolutePath) }
                        }
                    }
                    StoryCopyResult.UnsupportedType -> {
                        if (isActivityActive()) notify("Only photos and videos can be stories", true)
                    }
                    StoryCopyResult.Unreadable -> {
                        if (isActivityActive()) notify("Could not read that file", true)
                    }
                    is StoryCopyResult.Failure -> {
                        if (isActivityActive()) {
                            notify(UserErrorFormatter.formatException(copyResult.error, "Could not load story file. Pick another file and try again."), true)
                        }
                    }
                }
            }
        }
    }

    private fun isActivityActive(): Boolean = !activity.isDestroyed && !activity.isFinishing

    /** Caption entry for a story being posted (A2 step 6); empty is fine. */
    private fun showStoryCaptionDialog(
        filePath: String,
        kind: StorySummary.StoryKind,
    ) {
        commitInputEngines()
        KeypadTextDialog(
            context = activity,
            title = "📖 Story caption",
            timeoutMs = telegramManager.keypadTimeoutMs,
            submitLabel = "Next",
            hint = "Caption (optional)",
            onCancel = { deleteStoryCacheFileAsync(activity, ioDispatcher, filePath) },
        ) { caption ->
            showStoryPrivacyMenu(filePath, kind, caption.trim())
        }.show()
    }

    /** Who may see the story (A2 step 6), then post it. */
    private fun showStoryPrivacyMenu(
        filePath: String,
        kind: StorySummary.StoryKind,
        caption: String,
    ) {
        val options =
            StorySummary.PostPrivacy.values().mapIndexed { idx, privacy ->
                MenuOption(idx + 1, privacy.label) {
                    notify("Posting story…", false)
                    telegramManager.postStory(filePath, kind, caption, privacy) { posted, error ->
                        if (posted) {
                            notify("Story posted", false)
                        } else {
                            deleteStoryCacheFileAsync(activity, ioDispatcher, filePath)
                            notify(UserErrorFormatter.formatCallbackError(error, "Could not post story."), true)
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "Who can see this story?", options, onCancel = { deleteStoryCacheFileAsync(activity, ioDispatcher, filePath) }).show()
    }

    private fun showPosterStories(
        poster: StorySummary.PosterSummary,
        title: String,
    ) {
        val now = (System.currentTimeMillis() / 1000).toInt()
        val options = mutableListOf<MenuOption>()
        // A2 step 5: one entry that opens at the first unseen
        // story; Left/Right then steps across the poster's stories.
        options.add(
            MenuOption(1, UiText.resource(R.string.menu_stories_dialogs_view_stories)) {
                showStoryDetail(
                    poster,
                    title,
                    StorySummary.openIndex(poster),
                )
            },
        )
        poster.stories.forEachIndexed { idx, entry ->
            options.add(
                MenuOption(options.size + 1, StorySummary.storyLabel(entry, idx, poster.stories.size, now)) {
                    showStoryDetail(poster, title, idx)
                },
            )
        }
        OptionsMenuDialog(activity, "📖 $title", options, onCancel = { showStoriesList() }).show()
    }

    /**
     * Step to the neighbouring story (A2 step 5). Returns false at
     * either end after announcing it, so the current viewer/dialog
     * stays up; on a real step the caller dismisses its dialog
     * first, then this opens the neighbour.
     */
    private fun stepStory(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
        delta: Int,
    ): Boolean {
        val next = StorySummary.neighborIndex(index, poster.stories.size, delta)
        if (next == null) {
            notify(if (delta < 0) "First story" else "Last story", false)
            return false
        }
        showStoryDetail(poster, title, next)
        return true
    }

    /** Open a shared story referenced by a chat [TdApi.MessageStory]. */
    fun openSharedStory(
        chatId: Long,
        storyId: Int,
        fallbackTitle: String,
    ) {
        if (chatId == 0L || storyId == 0) {
            notify("Story has expired or is no longer available", true)
            return
        }
        val title =
            telegramManager.chats.value.find { it.id == chatId }?.title?.ifBlank { null }
                ?: fallbackTitle.ifBlank { "Story" }
        val syntheticPoster =
            StorySummary.PosterSummary(
                chatId = chatId,
                order = 0L,
                stories =
                    listOf(
                        StorySummary.StoryEntry(
                            storyId = storyId,
                            dateSeconds = 0,
                            isForCloseFriends = false,
                            isLive = false,
                            isUnseen = false,
                            kind = StorySummary.StoryKind.UNKNOWN,
                        ),
                    ),
                unseenCount = 0,
                hasLive = false,
                hasCloseFriends = false,
                latestDateSeconds = 0,
                firstUnseenStoryId = storyId,
            )
        notify("Loading story...", false)
        telegramManager.fetchStoryDetail(chatId, storyId) { detail, error ->
            activity.runOnUiThread {
                if (detail == null) {
                    notify(StoryActionsHelper.expiredStoryMessage(error), true)
                } else {
                    displayStoryDetail(syntheticPoster, title, 0, detail)
                }
            }
        }
    }

    private fun showStoryDetail(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
    ) {
        val chatId = poster.chatId
        val storyId = poster.stories[index].storyId
        notify("Loading story ${index + 1}/${poster.stories.size}...", false)
        telegramManager.fetchStoryDetail(chatId, storyId) { detail, error ->
            activity.runOnUiThread {
                if (detail == null) {
                    notify(UserErrorFormatter.formatCallbackError(error, "Could not load story."), true)
                } else {
                    displayStoryDetail(poster, title, index, detail)
                }
            }
        }
    }

    private fun displayStoryDetail(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
        initialDetail: StorySummary.StoryDetail,
    ) {
        val chatId = poster.chatId
        val storyId = poster.stories[index].storyId
        var currentDetail = initialDetail
        if (
            currentDetail.localPath != null &&
            (currentDetail.kind == StorySummary.StoryKind.PHOTO || currentDetail.kind == StorySummary.StoryKind.VIDEO)
        ) {
            // A2 step 4: the file is already downloaded, so
            // the media viewer opens on the local path. The
            // synthetic message id is negative — real message
            // ids are positive, so no message update can
            // ever match and swap this story out.
            var viewer: MediaViewerDialog? = null
            var storyMessage =
                MessageModel(
                    id = -storyId.toLong(),
                    chatId = chatId,
                    senderName = title,
                    text =
                        StoryActionsHelper.detailCaption(currentDetail.caption, currentDetail),
                    time = "",
                    isOutbound = false,
                    mediaType =
                        if (currentDetail.kind == StorySummary.StoryKind.PHOTO) {
                            MediaType.PHOTO
                        } else {
                            MediaType.VIDEO
                        },
                    mediaCaption =
                        StoryActionsHelper.detailCaption(currentDetail.caption, currentDetail),
                    mediaFilePath = currentDetail.localPath,
                    mediaFileId = currentDetail.fileId,
                    durationSeconds = currentDetail.durationSeconds,
                )
            viewer =
                host.openMediaViewer(
                    storyMessage,
                    onStepAdjacent = { delta ->
                        // A2 step 5: Left/Right across this
                        // poster's stories. At an end the
                        // viewer stays; on a step it closes
                        // and the neighbour loads.
                        val stepped = StorySummary.neighborIndex(index, poster.stories.size, delta) != null
                        if (stepped) viewer?.dismiss()
                        stepStory(poster, title, index, delta)
                        true
                    },
                    onOptions = {
                        showStoryActionsMenu(
                            chatId = chatId,
                            storyId = storyId,
                            detail = currentDetail,
                            onDetailUpdated = { updated ->
                                currentDetail = updated
                                storyMessage =
                                    storyMessage.copy(
                                        text =
                                            StoryActionsHelper.detailCaption(updated.caption, updated),
                                        mediaCaption =
                                            StoryActionsHelper.detailCaption(updated.caption, updated),
                                    )
                                viewer?.updateMessage(storyMessage)
                            },
                            onDeleted = { viewer?.dismiss() },
                        )
                    },
                )
        } else {
            showStoryTextDialog(poster, title, index, currentDetail)
        }
    }

    /** Text fallback for a story with no local media file (A2 steps 3–5). */
    private fun showStoryTextDialog(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
        detail: StorySummary.StoryDetail,
    ) {
        val chatId = poster.chatId
        val storyId = poster.stories[index].storyId
        var currentDetail = detail
        val kindText =
            when (currentDetail.kind) {
                StorySummary.StoryKind.PHOTO -> "🖼 Photo story"
                StorySummary.StoryKind.VIDEO -> "🎬 Video story"
                StorySummary.StoryKind.LIVE -> "🔴 Live story"
                else -> "Story"
            }
        val body =
            StoryActionsHelper.detailCaption(
                if (currentDetail.caption.isNullOrBlank()) kindText else "$kindText\n\n${currentDetail.caption}",
                currentDetail,
            )
        // A2 step 5: live/unsupported/failed-download
        // stories open Actions on Left Softkey and step with Previous/Next buttons or D-pad Left/Right.
        val hasPrevious = index > 0
        val hasNext = index < poster.stories.size - 1
        var dialogRef: PromptDialog? = null
        val openActions: (Boolean) -> Unit = { reopenOnClose ->
            showStoryActionsMenu(
                chatId = chatId,
                storyId = storyId,
                detail = currentDetail,
                onDetailUpdated = { updated ->
                    currentDetail = updated
                    if (reopenOnClose) {
                        showStoryTextDialog(poster, title, index, currentDetail)
                    }
                },
                onDeleted = { dialogRef?.dismiss() },
                onCancel =
                    if (reopenOnClose) {
                        { showStoryTextDialog(poster, title, index, currentDetail) }
                    } else {
                        null
                    },
            )
        }
        val positiveAction =
            if (hasNext) {
                PromptAction("Next ▶") { stepStory(poster, title, index, 1) }
            } else {
                PromptAction("Actions") { openActions(true) }
            }
        val neutralAction =
            when {
                hasPrevious -> PromptAction("◀ Previous") { stepStory(poster, title, index, -1) }
                hasNext -> PromptAction("Actions") { openActions(true) }
                else -> null
            }
        dialogRef =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "📖 $title (${index + 1}/${poster.stories.size})",
                    message = body,
                    positive = positiveAction,
                    neutral = neutralAction,
                    negative = PromptAction("Back"),
                    onStepLeft = { stepStory(poster, title, index, -1) },
                    onStepRight = { stepStory(poster, title, index, 1) },
                    onMenu = { openActions(false) },
                ),
            )
        dialogRef.show()
    }

    /** Unified Story Actions menu for photo, video, and text stories. */
    private fun showStoryActionsMenu(
        chatId: Long,
        storyId: Int,
        detail: StorySummary.StoryDetail,
        onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
        onDeleted: () -> Unit,
        onCancel: (() -> Unit)? = null,
    ) {
        val options = mutableListOf<MenuOption>()
        if (detail.canBeReplied) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_reply_to_story)) {
                    showStoryReplyDialog(chatId, storyId)
                },
            )
        }
        val reactLabel =
            if (!detail.chosenReactionKey.isNullOrBlank()) {
                "😊 React to story (${detail.chosenReactionKey})"
            } else {
                "😊 React to story"
            }
        options.add(
            MenuOption(options.size + 1, reactLabel) {
                showStoryReactionMenu(chatId, storyId, detail, onDetailUpdated)
            },
        )
        if (detail.canGetInteractions) {
            val countSuffix = if (detail.viewCount > 0) " (${detail.viewCount})" else ""
            options.add(
                MenuOption(
                    options.size + 1,
                    "👥 Viewers and reactions$countSuffix" +
                        StoryActionsHelper.expiredViewersSuffix(detail.hasExpiredViewers),
                ) {
                    showStoryInteractions(storyId)
                },
            )
        }
        addEditCaptionOption(options, detail) { showEditStoryCaptionDialog(chatId, storyId, detail, onDetailUpdated) }
        if (detail.canToggleIsPostedToChatPage) {
            val label = if (detail.isPostedToChatPage) "📌 Remove from chat page" else "📌 Post to chat page"
            options.add(MenuOption(options.size + 1, label) { togglePostedToChatPage(chatId, storyId, detail, onDetailUpdated) })
        }
        if (detail.isPostedToChatPage) {
            options.add(
                MenuOption(
                    options.size + 1,
                    UiText.resource(R.string.menu_stories_dialogs_pin_or_unpin_on_chat),
                ) { togglePinnedStory(telegramManager, notify, chatId, storyId) },
            )
        }
        if (detail.canSetPrivacySettings) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_story_privacy)) {
                    showStoryPrivacyEditMenu(
                        storyId,
                        detail,
                        onDetailUpdated,
                    )
                },
            )
        }
        if (detail.canBeAddedToAlbum) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_add_to_album)) {
                    val host = StoryAlbumHost(activity, telegramManager, notify, commitInputEngines, ::openAlbumStory)
                    showStoryAlbumMenu(host, chatId, storyId, detail, onDetailUpdated)
                },
            )
        }
        if (detail.canBeDeleted) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_delete_story)) {
                    confirmDeleteStory(
                        chatId,
                        storyId,
                        onDeleted,
                    )
                },
            )
        }
        addReportStoryOption(options, detail) { showReportStoryMenu(StoryReportHost(activity, telegramManager, notify, commitInputEngines), chatId, storyId) }
        OptionsMenuDialog(activity, "📖 Story Actions", options, onCancel = onCancel).show()
    }

    private fun openAlbumStory(
        chatId: Long,
        name: String,
        entries: List<StorySummary.AlbumStoryChoice>,
        index: Int,
    ) = showStoryDetail(albumPoster(chatId, entries, index), name, index)

    private fun showStoryReplyDialog(
        chatId: Long,
        storyId: Int,
    ) {
        commitInputEngines()
        KeypadTextDialog(
            context = activity,
            title = "↩ Reply to story",
            timeoutMs = telegramManager.keypadTimeoutMs,
            submitLabel = "Send",
            hint = "Type reply...",
        ) { replyText ->
            val trimmed = replyText.trim()
            if (trimmed.isEmpty()) {
                notify("Reply cannot be empty", true)
            } else {
                telegramManager.replyToStory(chatId, storyId, trimmed) { sent, error ->
                    if (sent) {
                        notify("Reply sent", false)
                    } else {
                        notify(UserErrorFormatter.formatCallbackError(error, "Could not reply to story."), true)
                    }
                }
            }
        }.show()
    }

    private fun showStoryReactionMenu(
        chatId: Long,
        storyId: Int,
        detail: StorySummary.StoryDetail,
        onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
    ) {
        val chosen = detail.chosenReactionKey
        val choices = ReactionMapper.fallbackAvailableReactions().options
        val options = mutableListOf<MenuOption>()
        if (!chosen.isNullOrBlank() && choices.none { it.key == chosen }) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_remove_reaction, chosen)) {
                    applyStoryReaction(chatId, storyId, null, detail, onDetailUpdated)
                },
            )
        }
        choices.forEach { choice ->
            val isChosen = choice.key == chosen
            val prefix = if (isChosen) "✓ " else ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_option, prefix, choice.label)) {
                    val targetKey = if (isChosen) null else choice.key
                    applyStoryReaction(chatId, storyId, targetKey, detail, onDetailUpdated)
                },
            )
        }
        OptionsMenuDialog(activity, "😊 React to story", options).show()
    }

    private fun applyStoryReaction(
        chatId: Long,
        storyId: Int,
        reactionKey: String?,
        detail: StorySummary.StoryDetail,
        onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
    ) {
        telegramManager.setStoryReaction(chatId, storyId, reactionKey) { ok, error ->
            if (ok) {
                onDetailUpdated(detail.copy(chosenReactionKey = reactionKey))
                val msg = if (reactionKey == null) "Reaction removed" else "Reacted with $reactionKey"
                notify(msg, false)
            } else {
                notify(UserErrorFormatter.formatCallbackError(error, "Could not update story reaction."), true)
            }
        }
    }

    private fun showStoryInteractions(
        storyId: Int,
        offset: String = "",
    ) {
        notify("Loading viewers...", false)
        telegramManager.getStoryInteractions(storyId, offset = offset) { page, error ->
            if (activity.isFinishing || activity.isDestroyed) return@getStoryInteractions
            if (page == null) {
                notify(UserErrorFormatter.formatCallbackError(error, "Could not load story viewers."), true)
                return@getStoryInteractions
            }
            if (page.items.isEmpty()) {
                notify("No viewers yet", false)
                return@getStoryInteractions
            }
            val options =
                buildStoryInteractionOptions(page, notify) { nextOffset ->
                    showStoryInteractions(storyId, nextOffset)
                }
            val total = page.totalCount.coerceAtLeast(page.items.size)
            OptionsMenuDialog(activity, "👥 Viewers ($total)", options).show()
        }
    }

    private fun showEditStoryCaptionDialog(
        chatId: Long,
        storyId: Int,
        detail: StorySummary.StoryDetail,
        onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
    ) {
        commitInputEngines()
        showEditStoryCaption(activity, telegramManager, chatId, storyId, detail, notify, onDetailUpdated)
    }

    private fun togglePostedToChatPage(
        chatId: Long,
        storyId: Int,
        detail: StorySummary.StoryDetail,
        onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
    ) {
        toggleStoryChatPagePosting(telegramManager, chatId, storyId, detail, notify, onDetailUpdated)
    }

    /** Slice 553: change who may see this story; exclusions are preserved. */
    private fun showStoryPrivacyEditMenu(
        storyId: Int,
        detail: StorySummary.StoryDetail,
        onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
    ) {
        val options =
            StorySummary.PostPrivacy.values().mapIndexed { idx, privacy ->
                val label = (if (detail.privacy == privacy) "✓ " else "") + privacy.label
                MenuOption(idx + 1, label) {
                    telegramManager.setStoryPrivacy(storyId, privacy, detail.privacyExceptUserIds) { ok, error ->
                        if (ok) {
                            val except = if (privacy == StorySummary.PostPrivacy.CLOSE_FRIENDS) emptyList() else detail.privacyExceptUserIds
                            onDetailUpdated(
                                detail.copy(
                                    privacy = privacy,
                                    privacyExceptUserIds = except,
                                    privacyLabel = privacy.viewerLabel(except.size),
                                ),
                            )
                            notify("Story privacy: ${privacy.label}", false)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(error, "Could not change story privacy."), true)
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "Who can see this story?", options).show()
    }

    private fun confirmDeleteStory(
        chatId: Long,
        storyId: Int,
        onDeleted: () -> Unit,
    ) {
        DestructiveActionDialog(
            context = activity,
            spec = ChatDeletionPolicy.buildDeleteStorySpec(),
            onConfirm = {
                telegramManager.deleteStory(chatId, storyId) { deleted, error ->
                    if (deleted) {
                        onDeleted()
                        notify("Story deleted", false)
                    } else {
                        notify(UserErrorFormatter.formatCallbackError(error, "Could not delete story."), true)
                    }
                }
            },
        ).show()
    }
}

private fun deleteStoryCacheFileAsync(
    activity: AppCompatActivity,
    ioDispatcher: CoroutineDispatcher,
    filePath: String,
) {
    if (activity.isDestroyed) {
        deleteStoryCacheFile(filePath)
    } else {
        // NonCancellable so a destroy landing before the IO block
        // runs cannot cancel the delete and leak the cache file.
        activity.lifecycleScope.launch(NonCancellable + ioDispatcher) { deleteStoryCacheFile(filePath) }
    }
}

/** Slice 559: synthetic poster so album stories step in the viewer. */
private fun albumPoster(
    chatId: Long,
    entries: List<StorySummary.AlbumStoryChoice>,
    index: Int,
): StorySummary.PosterSummary =
    StorySummary.PosterSummary(
        chatId = chatId,
        order = 0L,
        stories =
            entries.map { entry ->
                StorySummary.StoryEntry(
                    storyId = entry.storyId,
                    dateSeconds = entry.dateSeconds,
                    isForCloseFriends = false,
                    isLive = entry.kind == StorySummary.StoryKind.LIVE,
                    isUnseen = false,
                    kind = entry.kind,
                    caption = entry.caption,
                )
            },
        unseenCount = 0,
        hasLive = false,
        hasCloseFriends = false,
        latestDateSeconds = entries.maxOfOrNull { it.dateSeconds } ?: 0,
        firstUnseenStoryId = entries.getOrNull(index)?.storyId,
    )

/** Slice 554: seams for the top-level story-album dialogs. */
private class StoryAlbumHost(
    val activity: AppCompatActivity,
    val telegramManager: TelegramManager,
    val notify: (String, Boolean) -> Unit,
    val commitInputEngines: () -> Unit,
    // Slice 559: opens an album story in the story viewer
    // (chatId, album name, album stories, chosen index).
    val openAlbumStory: (Long, String, List<StorySummary.AlbumStoryChoice>, Int) -> Unit,
)

/** Slice 554/555: file this story into an album, remove it, or make a new one. */
private fun showStoryAlbumMenu(
    host: StoryAlbumHost,
    chatId: Long,
    storyId: Int,
    detail: StorySummary.StoryDetail,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    host.notify("Loading albums...", false)
    host.telegramManager.fetchStoryAlbums(chatId) { albums, error ->
        if (host.activity.isFinishing || host.activity.isDestroyed) return@fetchStoryAlbums
        if (error != null) return@fetchStoryAlbums host.notify(UserErrorFormatter.formatCallbackError(error, "Could not load story albums."), true)
        val options =
            albums.mapIndexed { idx, album ->
                val filed = album.id in detail.albumIds
                MenuOption(idx + 1, (if (filed) "✓ " else "") + album.name + if (filed) " (select to remove)" else "") {
                    if (filed) {
                        host.telegramManager.removeStoryFromAlbum(chatId, album.id, storyId) { _, removeError ->
                            if (removeError == null) {
                                onDetailUpdated(detail.copy(albumIds = detail.albumIds - album.id, albumCount = (detail.albumCount - 1).coerceAtLeast(0)))
                                host.notify("Removed from ${album.name}", false)
                            } else {
                                host.notify(UserErrorFormatter.formatCallbackError(removeError, "Could not remove story from album."), true)
                            }
                        }
                    } else {
                        host.telegramManager.addStoryToAlbum(chatId, album.id, storyId) { albumId, addError ->
                            if (addError == null) {
                                onDetailUpdated(detail.copy(albumIds = detail.albumIds + (albumId ?: album.id), albumCount = detail.albumCount + 1))
                                host.notify("Added to ${album.name}", false)
                            } else {
                                host.notify(UserErrorFormatter.formatCallbackError(addError, "Could not add story to album."), true)
                            }
                        }
                    }
                }
            }.toMutableList()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_new_album)) {
                showCreateStoryAlbumDialog(
                    host,
                    chatId,
                    storyId,
                    detail,
                    onDetailUpdated,
                )
            },
        )
        if (albums.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_view_an_album)) { showViewStoryAlbumMenu(host, chatId, albums) },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_rename_an_album)) { showRenameStoryAlbumMenu(host, chatId, albums) },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_delete_an_album)) {
                    showDeleteStoryAlbumMenu(host, chatId, albums, detail, onDetailUpdated)
                },
            )
            if (albums.size > 1) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_reorder_albums)) {
                        showReorderStoryAlbumMenu(
                            host,
                            chatId,
                            albums,
                        )
                    },
                )
            }
        }
        OptionsMenuDialog(host.activity, "🗂 Story albums", options).show()
    }
}

private fun showCreateStoryAlbumDialog(
    host: StoryAlbumHost,
    chatId: Long,
    storyId: Int,
    detail: StorySummary.StoryDetail,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    host.commitInputEngines()
    KeypadTextDialog(
        context = host.activity,
        title = "➕ New story album",
        timeoutMs = host.telegramManager.keypadTimeoutMs,
        submitLabel = "Create",
        hint = "Album name",
    ) { name ->
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            host.notify("Album name cannot be empty", true)
        } else {
            host.telegramManager.createStoryAlbum(chatId, trimmed, storyId) { albumId, error ->
                if (error == null) {
                    onDetailUpdated(detail.copy(albumIds = detail.albumIds + listOfNotNull(albumId), albumCount = detail.albumCount + 1))
                    host.notify("Album created: $trimmed", false)
                } else {
                    host.notify(UserErrorFormatter.formatCallbackError(error, "Could not create story album."), true)
                }
            }
        }
    }.show()
}

/** Slice 556: pick an album to rename (management entry, distinct from filing). */
private fun showRenameStoryAlbumMenu(
    host: StoryAlbumHost,
    chatId: Long,
    albums: List<StorySummary.StoryAlbumChoice>,
) {
    val options =
        albums.mapIndexed { idx, album ->
            MenuOption(idx + 1, album.name) { showRenameStoryAlbumDialog(host, chatId, album) }
        }
    OptionsMenuDialog(host.activity, "✏️ Rename which album?", options).show()
}

private fun showRenameStoryAlbumDialog(
    host: StoryAlbumHost,
    chatId: Long,
    album: StorySummary.StoryAlbumChoice,
) {
    host.commitInputEngines()
    KeypadTextDialog(
        context = host.activity,
        title = "✏️ Rename album",
        initial = album.name,
        timeoutMs = host.telegramManager.keypadTimeoutMs,
        submitLabel = "Rename",
        hint = "Album name",
    ) { name ->
        val trimmed = name.trim()
        when {
            trimmed.isEmpty() -> host.notify("Album name cannot be empty", true)
            trimmed == album.name -> host.notify("Album name unchanged", false)
            else ->
                host.telegramManager.renameStoryAlbum(chatId, album.id, trimmed) { _, error ->
                    if (error == null) {
                        host.notify("Album renamed: $trimmed", false)
                    } else {
                        host.notify(UserErrorFormatter.formatCallbackError(error, "Could not rename story album."), true)
                    }
                }
        }
    }.show()
}

/** Slice 557: pick an album to delete (management entry, distinct from filing). */
private fun showDeleteStoryAlbumMenu(
    host: StoryAlbumHost,
    chatId: Long,
    albums: List<StorySummary.StoryAlbumChoice>,
    detail: StorySummary.StoryDetail,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    val options =
        albums.mapIndexed { idx, album ->
            MenuOption(idx + 1, album.name) { confirmDeleteStoryAlbum(host, chatId, album, detail, onDetailUpdated) }
        }
    OptionsMenuDialog(host.activity, "🗑️ Delete which album?", options).show()
}

private fun deleteStoryAlbumSpec(albumName: String): DeletionPromptSpec {
    val cleanName = albumName.trim().ifBlank { "this album" }
    return DeletionPromptSpec(
        title = "Delete Album?",
        message =
            "Delete story album \"$cleanName\"? The stories in it stay on your profile; " +
                "only the album grouping is removed.",
        confirmLabel = "Delete Album",
        cancelLabel = "Cancel",
        scopes =
            listOf(
                DeletionScopeOption(
                    label = "Delete album only",
                    description = "Removes \"$cleanName\". Its stories remain untouched.",
                    revoke = false,
                ),
            ),
        defaultScopeIndex = 0,
    )
}

private fun confirmDeleteStoryAlbum(
    host: StoryAlbumHost,
    chatId: Long,
    album: StorySummary.StoryAlbumChoice,
    detail: StorySummary.StoryDetail,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    DestructiveActionDialog(
        context = host.activity,
        spec = deleteStoryAlbumSpec(album.name),
        onConfirm = {
            host.telegramManager.deleteStoryAlbum(chatId, album.id) { deleted, error ->
                if (deleted) {
                    if (album.id in detail.albumIds) {
                        onDetailUpdated(detail.copy(albumIds = detail.albumIds - album.id, albumCount = (detail.albumCount - 1).coerceAtLeast(0)))
                    }
                    host.notify("Album deleted: ${album.name}", false)
                } else {
                    host.notify(UserErrorFormatter.formatCallbackError(error, "Could not delete story album."), true)
                }
            }
        },
    ).show()
}

/** Slice 558: pick an album, then move it one step up or down. */
private fun showReorderStoryAlbumMenu(
    host: StoryAlbumHost,
    chatId: Long,
    albums: List<StorySummary.StoryAlbumChoice>,
) {
    val options =
        albums.mapIndexed { idx, album ->
            MenuOption(idx + 1, UiText.resource(R.string.menu_stories_dialogs_option_2, idx + 1, album.name)) {
                showMoveStoryAlbumMenu(
                    host,
                    chatId,
                    albums,
                    idx,
                )
            }
        }
    OptionsMenuDialog(host.activity, "↕️ Move which album?", options).show()
}

private fun showMoveStoryAlbumMenu(
    host: StoryAlbumHost,
    chatId: Long,
    albums: List<StorySummary.StoryAlbumChoice>,
    index: Int,
) {
    val album = albums[index]
    val options = mutableListOf<MenuOption>()
    if (index > 0) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_move_up)) {
                moveStoryAlbum(
                    host,
                    chatId,
                    albums,
                    index,
                    index - 1,
                )
            },
        )
    }
    if (index < albums.lastIndex) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_move_down)) {
                moveStoryAlbum(
                    host,
                    chatId,
                    albums,
                    index,
                    index + 1,
                )
            },
        )
    }
    OptionsMenuDialog(host.activity, "↕️ ${album.name}", options).show()
}

private fun moveStoryAlbum(
    host: StoryAlbumHost,
    chatId: Long,
    albums: List<StorySummary.StoryAlbumChoice>,
    from: Int,
    to: Int,
) {
    val reordered = albums.toMutableList()
    reordered.add(to, reordered.removeAt(from))
    host.telegramManager.reorderStoryAlbums(chatId, reordered.map { it.id }) { moved, error ->
        if (moved) {
            host.notify("Album moved ${if (to < from) "up" else "down"}: ${albums[from].name}", false)
        } else {
            host.notify(UserErrorFormatter.formatCallbackError(error, "Could not reorder story albums."), true)
        }
    }
}

/** Slice 559: pick an album, then browse the stories filed in it. */
private fun showViewStoryAlbumMenu(
    host: StoryAlbumHost,
    chatId: Long,
    albums: List<StorySummary.StoryAlbumChoice>,
) {
    val options =
        albums.mapIndexed { idx, album ->
            MenuOption(idx + 1, album.name) { showAlbumStories(host, chatId, album) }
        }
    OptionsMenuDialog(host.activity, "👀 View which album?", options).show()
}

private fun showAlbumStories(
    host: StoryAlbumHost,
    chatId: Long,
    album: StorySummary.StoryAlbumChoice,
    loaded: List<StorySummary.AlbumStoryChoice> = emptyList(),
) {
    host.notify(if (loaded.isEmpty()) "Loading album stories..." else "Loading more album stories...", false)
    host.telegramManager.fetchStoryAlbumStories(chatId, album.id, loaded.size) { page, total, error ->
        if (host.activity.isFinishing || host.activity.isDestroyed) return@fetchStoryAlbumStories
        if (error != null) {
            return@fetchStoryAlbumStories host.notify(
                UserErrorFormatter.formatCallbackError(error, "Could not load album stories."),
                true,
            )
        }
        // Slice 560: append the next page, dropping any story
        // already listed (album changed between pages).
        val seen = loaded.map { it.storyId }.toSet()
        val entries = loaded + page.filter { it.storyId !in seen }
        if (entries.isEmpty()) return@fetchStoryAlbumStories host.notify("No stories in ${album.name}", false)
        val now = (System.currentTimeMillis() / 1000).toInt()
        val shownTotal = maxOf(total, entries.size)
        val options =
            entries.mapIndexed { idx, entry ->
                MenuOption(idx + 1, entry.label(idx, shownTotal, now)) {
                    host.openAlbumStory(chatId, album.name, entries, idx)
                }
            }.toMutableList()
        // Only offer another page when this one made progress,
        // so a stale total cannot loop the loader forever.
        if (total > entries.size && entries.size > loaded.size) {
            options +=
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_load_more_stories_of, entries.size, total)) {
                    showAlbumStories(host, chatId, album, entries)
                }
        }
        val title = if (total > entries.size) "🗂 ${album.name} (${entries.size} of $total)" else "🗂 ${album.name}"
        OptionsMenuDialog(host.activity, title, options).show()
    }
}

/** Slice 562: pin/unpin on the chat page; the flow fetches the full pinned list first. */
private fun togglePinnedStory(
    telegramManager: TelegramManager,
    notify: (String, Boolean) -> Unit,
    chatId: Long,
    storyId: Int,
) = telegramManager.togglePinnedStory(chatId, storyId) { pinned, error ->
    if (pinned != null) {
        notify(if (pinned) "Pinned on chat page" else "Unpinned from chat page", false)
    } else {
        notify(UserErrorFormatter.formatCallbackError(error, "Could not update pinned stories."), true)
    }
}

/** Slice 561: Stories-list entry for the archive browser. */
private fun archivedStoriesOption(
    index: Int,
    ownChatId: Long,
    host: StoryAlbumHost,
): MenuOption = MenuOption(index, UiText.resource(R.string.menu_stories_dialogs_my_archived_stories)) { showArchivedStories(host, ownChatId) }

/** Slice 561: browse own archived stories, paged by last id. */
private fun showArchivedStories(
    host: StoryAlbumHost,
    chatId: Long,
    loaded: List<StorySummary.AlbumStoryChoice> = emptyList(),
) {
    host.notify(if (loaded.isEmpty()) "Loading archived stories..." else "Loading more archived stories...", false)
    host.telegramManager.fetchArchivedStories(chatId, loaded.lastOrNull()?.storyId ?: 0) { page, total, error ->
        if (host.activity.isFinishing || host.activity.isDestroyed) return@fetchArchivedStories
        if (error != null) {
            return@fetchArchivedStories host.notify(
                UserErrorFormatter.formatCallbackError(error, "Could not load archived stories."),
                true,
            )
        }
        val seen = loaded.map { it.storyId }.toSet()
        val entries = loaded + page.filter { it.storyId !in seen }
        if (entries.isEmpty()) return@fetchArchivedStories host.notify("No archived stories", false)
        val now = (System.currentTimeMillis() / 1000).toInt()
        val shownTotal = maxOf(total, entries.size)
        val options =
            entries.mapIndexed { idx, entry ->
                MenuOption(idx + 1, entry.label(idx, shownTotal, now)) {
                    host.openAlbumStory(chatId, "Archived stories", entries, idx)
                }
            }.toMutableList()
        // Only offer another page when this one made progress,
        // so a stale total cannot loop the loader forever.
        if (total > entries.size && entries.size > loaded.size) {
            options +=
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_load_more_stories_of, entries.size, total)) {
                    showArchivedStories(host, chatId, entries)
                }
        }
        val title = if (total > entries.size) "🗄 Archived stories (${entries.size} of $total)" else "🗄 Archived stories"
        OptionsMenuDialog(host.activity, title, options).show()
    }
}

private const val STORY_CACHE_PREFIX = "story_"
private const val STORY_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

private sealed class StoryCopyResult {
    data class Success(
        val file: File,
        val kind: StorySummary.StoryKind,
    ) : StoryCopyResult()

    object UnsupportedType : StoryCopyResult()

    object Unreadable : StoryCopyResult()

    data class Failure(val error: Throwable) : StoryCopyResult()
}

private suspend fun copyStoryUriToCache(
    activity: AppCompatActivity,
    host: StoriesHost,
    uri: Uri,
    ioDispatcher: CoroutineDispatcher,
): StoryCopyResult =
    withContext(ioDispatcher) {
        var tempFile: File? = null
        try {
            host.takePickerUriPermission(uri)
            val mime = activity.contentResolver.getType(uri)
            val kind = StorySummary.postKind(mime, uri.lastPathSegment)
            if (kind == null) {
                StoryCopyResult.UnsupportedType
            } else {
                val cacheDir = StorageManager.getCacheDirectory(activity)
                sweepStaleStoryCacheFiles(cacheDir)
                val ext = if (kind == StorySummary.StoryKind.VIDEO) "mp4" else "jpg"
                val target = File(cacheDir, "$STORY_CACHE_PREFIX${System.currentTimeMillis()}.$ext")
                tempFile = target
                activity.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                if (target.exists() && target.length() > 0L) {
                    StoryCopyResult.Success(target, kind)
                } else {
                    target.delete()
                    StoryCopyResult.Unreadable
                }
            }
        } catch (e: Exception) {
            tempFile?.delete()
            if (e is CancellationException) throw e
            StoryCopyResult.Failure(e)
        }
    }

private fun sweepStaleStoryCacheFiles(
    cacheDir: File,
    nowMs: Long = System.currentTimeMillis(),
) {
    val files = cacheDir.listFiles() ?: return
    files.forEach { file ->
        if (file.isFile && file.name.startsWith(STORY_CACHE_PREFIX)) {
            val modified = file.lastModified()
            if (modified > 0L && nowMs - modified > STORY_CACHE_MAX_AGE_MS) {
                runCatching { file.delete() }
            }
        }
    }
}

private fun deleteStoryCacheFile(filePath: String) {
    if (filePath.isBlank()) return
    runCatching { File(filePath).delete() }
}

/** Slice 563: edit-caption row, moved out for LargeClass headroom. */
private fun addEditCaptionOption(
    options: MutableList<MenuOption>,
    detail: StorySummary.StoryDetail,
    onEdit: () -> Unit,
) {
    if (detail.canBeEdited) options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_edit_caption)) { onEdit() })
}

/** Slice 563: only someone else's story can be reported. */
private fun addReportStoryOption(
    options: MutableList<MenuOption>,
    detail: StorySummary.StoryDetail,
    onReport: () -> Unit,
) {
    if (!detail.canBeEdited && !detail.canBeDeleted) {
        options.add(MenuOption(options.size + 1, ReportChatPolicy.STORY_MENU_LABEL) { onReport() })
    }
}

/** Slice 563: seams for the story-report walk. */
private class StoryReportHost(
    val activity: AppCompatActivity,
    val telegramManager: TelegramManager,
    val notify: (String, Boolean) -> Unit,
    val commitInputEngines: () -> Unit,
)

/** Slice 563: confirm, then walk Telegram's story-report steps. */
private fun showReportStoryMenu(
    host: StoryReportHost,
    chatId: Long,
    storyId: Int,
) {
    host.commitInputEngines()
    val options =
        listOf(
            MenuOption(1, UiText.resource(R.string.menu_stories_dialogs_start_report)) { submitReportStoryStep(host, chatId, storyId, ByteArray(0), "", 0) },
            MenuOption(2, UiText.resource(R.string.menu_stories_dialogs_cancel)) {},
        )
    OptionsMenuDialog(host.activity, ReportChatPolicy.STORY_START_TITLE, options).show()
}

/** Slice 563: one ReportStory step; D-pad menus until done. */
private fun submitReportStoryStep(
    host: StoryReportHost,
    chatId: Long,
    storyId: Int,
    optionId: ByteArray,
    text: String,
    stepCount: Int,
) {
    if (stepCount > ReportChatPolicy.MAX_STEPS) {
        host.notify(ReportChatPolicy.TOO_MANY_STEPS_MESSAGE, true)
        return
    }
    host.telegramManager.reportStory(chatId, storyId, optionId, text) { step, error ->
        when {
            error != null ->
                host.notify(UserErrorFormatter.formatCallbackError(error, "Could not report this story."), true)
            step is ReportChatPolicy.Step.Done -> host.notify(ReportChatPolicy.STORY_DONE_MESSAGE, false)
            step is ReportChatPolicy.Step.ChooseOption -> {
                if (step.options.isEmpty()) {
                    host.notify("Telegram offered no report options", true)
                } else {
                    val options =
                        step.options.mapIndexed { idx, option ->
                            MenuOption(idx + 1, ReportChatPolicy.optionLabel(option)) {
                                submitReportStoryStep(host, chatId, storyId, option.id, "", stepCount + 1)
                            }
                        }
                    OptionsMenuDialog(host.activity, ReportChatPolicy.optionTitle(step.title), options).show()
                }
            }
            step is ReportChatPolicy.Step.EnterText ->
                KeypadTextDialog(host.activity, ReportChatPolicy.textPrompt(step.isOptional)) { value ->
                    val refusal = ReportChatPolicy.textRefusal(value, step.isOptional)
                    if (refusal != null) {
                        host.notify(refusal, true)
                    } else {
                        submitReportStoryStep(host, chatId, storyId, step.optionId, value.trim(), stepCount + 1)
                    }
                }.show()
            else -> host.notify("Could not report this story", true)
        }
    }
}

private fun buildStoryInteractionOptions(
    page: StorySummary.StoryInteractionsPage,
    notify: (String, Boolean) -> Unit,
    onLoadMore: (String) -> Unit,
): List<MenuOption> {
    val options = mutableListOf<MenuOption>()
    page.items.forEach { item ->
        val label = StoryActionsHelper.formatInteractionLabel(item)
        options.add(MenuOption(options.size + 1, label) { notify(label, false) })
    }
    if (page.nextOffset.isNotBlank()) {
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_load_more)) {
                onLoadMore(page.nextOffset)
            },
        )
    }
    return options
}

@Suppress("LongParameterList")
private fun showEditStoryCaption(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    chatId: Long,
    storyId: Int,
    detail: StorySummary.StoryDetail,
    notify: (String, Boolean) -> Unit,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    KeypadTextDialog(
        context = activity,
        title = "✏️ Edit story caption",
        initial = detail.caption.orEmpty(),
        timeoutMs = telegramManager.keypadTimeoutMs,
        submitLabel = "Save",
        hint = "Caption (optional)",
    ) { newCaption ->
        val trimmed = newCaption.trim()
        telegramManager.editStoryCaption(chatId, storyId, trimmed) { ok, error ->
            if (ok) {
                onDetailUpdated(detail.copy(caption = trimmed.ifBlank { null }))
                notify("Story caption updated", false)
            } else {
                notify(UserErrorFormatter.formatCallbackError(error, "Could not edit story caption."), true)
            }
        }
    }.show()
}

@Suppress("LongParameterList")
private fun toggleStoryChatPagePosting(
    telegramManager: TelegramManager,
    chatId: Long,
    storyId: Int,
    detail: StorySummary.StoryDetail,
    notify: (String, Boolean) -> Unit,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    val target = !detail.isPostedToChatPage
    telegramManager.toggleStoryPostedToChatPage(chatId, storyId, target) { ok, error ->
        if (ok) {
            onDetailUpdated(detail.copy(isPostedToChatPage = target))
            notify(if (target) "Posted to chat page" else "Removed from chat page", false)
        } else {
            notify(UserErrorFormatter.formatCallbackError(error, "Could not update chat page posting."), true)
        }
    }
}
