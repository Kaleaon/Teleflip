package com.teleflip.app.ui

import android.app.Activity
import android.net.Uri
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.result.ActivityResult
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import java.io.File

/** Host seams for [StoriesDialogs] that stay in MainActivity. */
interface StoriesHost {
    fun launchStoryPicker(mimeType: String)

    fun takePickerUriPermission(uri: Uri): Boolean

    fun openMediaViewer(
        msg: MessageModel,
        onStepAdjacent: ((Int) -> Boolean)? = null,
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
        options.add(
            MenuOption(1, "➕ Post a story") { showPostStoryMenu() },
        )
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
                MenuOption(1, "🖼 Photo story") {
                    host.launchStoryPicker("image/*")
                },
                MenuOption(2, "🎬 Video story") {
                    host.launchStoryPicker("video/*")
                },
            )
        OptionsMenuDialog(activity, "➕ Post a story", options, onCancel = { showStoriesList() }).show()
    }

    /**
     * Copy the picked story file into the cache (same SAF route as
     * attach, no storage permission), then caption → privacy →
     * post. Runs without an active chat, unlike handlePickerResult.
     */
    fun handleStoryPickerResult(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK || result.data?.data == null) return
        val uri = result.data?.data ?: return
        try {
            host.takePickerUriPermission(uri)
            val mime = activity.contentResolver.getType(uri)
            val kind = StorySummary.postKind(mime, uri.lastPathSegment)
            if (kind == null) {
                notify("Only photos and videos can be stories", true)
                return
            }
            val ext = if (kind == StorySummary.StoryKind.VIDEO) "mp4" else "jpg"
            val tempFile = File(StorageManager.getCacheDirectory(activity), "story_${System.currentTimeMillis()}.$ext")
            activity.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (tempFile.exists() && tempFile.length() > 0L) {
                showStoryCaptionDialog(tempFile.absolutePath, kind)
            } else {
                notify("Could not read that file", true)
            }
        } catch (e: Exception) {
            notify("Failed to load story file: ${e.message}", true)
        }
    }

    /** Caption entry for a story being posted (A2 step 6); empty is fine. */
    private fun showStoryCaptionDialog(
        filePath: String,
        kind: StorySummary.StoryKind,
    ) {
        commitInputEngines()
        val container =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(40, 20, 40, 20)
            }
        val etCaption =
            EditText(activity).apply {
                hint = "Caption (optional)"
                setTextColor(ContextCompat.getColor(activity, R.color.text_primary))
                setHintTextColor(ContextCompat.getColor(activity, R.color.text_hint))
                background = ContextCompat.getDrawable(activity, R.drawable.bg_edittext_selector)
                setPadding(24, 20, 24, 20)
            }
        container.addView(etCaption)
        AlertDialog.Builder(activity)
            .setTitle("📖 Story caption")
            .setView(container)
            .setPositiveButton("Next") { dialog, _ ->
                dialog.dismiss()
                showStoryPrivacyMenu(filePath, kind, etCaption.text.toString().trim())
            }
            .setNegativeButton("Cancel") { dialog, _ -> dialog.dismiss() }
            .show()
        etCaption.post { etCaption.requestFocus() }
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
                            notify(error ?: "Could not post story", true)
                        }
                    }
                }
            }
        OptionsMenuDialog(activity, "Who can see this story?", options).show()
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
            MenuOption(1, "▶ View stories") {
                showStoryDetail(poster, title, StorySummary.openIndex(poster))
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
                    notify(error ?: "Could not load story", true)
                } else if (
                    detail.localPath != null &&
                    (detail.kind == StorySummary.StoryKind.PHOTO || detail.kind == StorySummary.StoryKind.VIDEO)
                ) {
                    // A2 step 4: the file is already downloaded, so
                    // the media viewer opens on the local path. The
                    // synthetic message id is negative — real message
                    // ids are positive, so no message update can
                    // ever match and swap this story out.
                    var viewer: MediaViewerDialog? = null
                    viewer =
                        host.openMediaViewer(
                            MessageModel(
                                id = -storyId.toLong(),
                                chatId = chatId,
                                senderName = title,
                                text = detail.caption ?: "",
                                time = "",
                                isOutbound = false,
                                mediaType =
                                    if (detail.kind == StorySummary.StoryKind.PHOTO) {
                                        MediaType.PHOTO
                                    } else {
                                        MediaType.VIDEO
                                    },
                                mediaCaption = detail.caption ?: "",
                                mediaFilePath = detail.localPath,
                                mediaFileId = detail.fileId,
                                durationSeconds = detail.durationSeconds,
                            ),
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
                        )
                } else {
                    showStoryTextDialog(poster, title, index, detail)
                }
            }
        }
    }

    /** Text fallback for a story with no local media file (A2 steps 3–5). */
    private fun showStoryTextDialog(
        poster: StorySummary.PosterSummary,
        title: String,
        index: Int,
        detail: StorySummary.StoryDetail,
    ) {
        val kindText =
            when (detail.kind) {
                StorySummary.StoryKind.PHOTO -> "🖼 Photo story"
                StorySummary.StoryKind.VIDEO -> "🎬 Video story"
                StorySummary.StoryKind.LIVE -> "🔴 Live story"
                else -> "Story"
            }
        val body =
            if (detail.caption.isNullOrBlank()) {
                kindText
            } else {
                "$kindText\n\n${detail.caption}"
            }
        // A2 step 5: live/unsupported/failed-download
        // stories step with Previous/Next buttons too.
        val builder =
            AlertDialog.Builder(activity)
                .setTitle("📖 $title (${index + 1}/${poster.stories.size})")
                .setMessage(body)
                .setNeutralButton("Back") { dialog, _ -> dialog.dismiss() }
        if (index > 0) {
            builder.setNegativeButton("◀ Previous") { dialog, _ ->
                dialog.dismiss()
                stepStory(poster, title, index, -1)
            }
        }
        if (index < poster.stories.size - 1) {
            builder.setPositiveButton("Next ▶") { dialog, _ ->
                dialog.dismiss()
                stepStory(poster, title, index, 1)
            }
        }
        builder.show()
    }
}
