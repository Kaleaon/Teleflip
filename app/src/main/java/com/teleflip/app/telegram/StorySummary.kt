// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

/**
 * Stories pure layer (parity queue A2, step 1): the poster/story
 * summary model the D-pad stories list will render, with no Android
 * and no TDLib types so it is plain-JUnit testable off-device.
 *
 * Field shapes mirror the bundled TDLib (tdlib-android core 0.1.3,
 * verified by javap against its classes.jar on Dec 10, 2026):
 * `TdApi.ChatActiveStories` carries chatId, list (StoryListMain /
 * StoryListArchive), order, canBeArchived, maxReadStoryId and
 * stories; each `TdApi.StoryInfo` carries storyId, date (unix
 * seconds), isForCloseFriends and isLive. Step 2 maps those types
 * onto [PosterInput] / [StoryInput] in TelegramManager (fetch via
 * LoadActiveStories + UpdateChatActiveStories updates); step 3 is
 * the D-pad list/viewer. Caption and photo/video kind are NOT on
 * StoryInfo — they come from the full `TdApi.Story` (GetStory:
 * content is StoryContentPhoto / StoryContentVideo /
 * StoryContentLive / StoryContentUnsupported, plus caption), so
 * [StoryEntry.kind] starts as [StoryKind.LIVE] or
 * [StoryKind.UNKNOWN] here and step 2 fills the rest in.
 */
object StorySummary {
    /** Regular stories live 24 hours; live stories are exempt. */
    const val STORY_TTL_SECONDS = 24 * 60 * 60

    /** Selectable story expiration periods in seconds (6h, 12h, 24h, 48h). */
    val STORY_PERIOD_OPTIONS_SECONDS: List<Int> =
        listOf(
            6 * 60 * 60,
            12 * 60 * 60,
            24 * 60 * 60,
            48 * 60 * 60,
        )

    enum class StoryKind { UNKNOWN, PHOTO, VIDEO, LIVE, UNSUPPORTED }

    /** One story as TDLib's StoryInfo reports it. */
    data class StoryInput(
        val storyId: Int,
        val dateSeconds: Int,
        val isForCloseFriends: Boolean = false,
        val isLive: Boolean = false,
    )

    /** One poster's active stories as ChatActiveStories reports them. */
    data class PosterInput(
        val chatId: Long,
        val order: Long,
        val maxReadStoryId: Int,
        val stories: List<StoryInput>,
        val isArchivedList: Boolean = false,
    )

    data class StoryEntry(
        val storyId: Int,
        val dateSeconds: Int,
        val isForCloseFriends: Boolean,
        val isLive: Boolean,
        val isUnseen: Boolean,
        val kind: StoryKind,
        val caption: String? = null,
    )

    data class PosterSummary(
        val chatId: Long,
        val order: Long,
        val stories: List<StoryEntry>,
        val unseenCount: Int,
        val hasLive: Boolean,
        val hasCloseFriends: Boolean,
        val latestDateSeconds: Int,
        /** Where Center should open: first unseen, else the oldest. */
        val firstUnseenStoryId: Int?,
    ) {
        val hasUnseen: Boolean get() = unseenCount > 0
    }

    /**
     * Build the render-ready poster list: expired stories dropped
     * (live exempt), duplicate storyIds collapsed to the newest
     * report, each poster's stories oldest-first (viewing order),
     * posters with nothing left dropped, archived-list posters
     * excluded unless [includeArchived], and posters ordered
     * unseen-first, then by TDLib order (higher first), then by
     * latest story, then chatId for a stable D-pad list.
     */
    fun summarize(
        posters: List<PosterInput>,
        nowSeconds: Int,
        includeArchived: Boolean = false,
    ): List<PosterSummary> =
        posters
            .filter { includeArchived || !it.isArchivedList }
            .mapNotNull { summarizePoster(it, nowSeconds) }
            .sortedWith(
                compareByDescending<PosterSummary> { it.hasUnseen }
                    .thenByDescending { it.order }
                    .thenByDescending { it.latestDateSeconds }
                    .thenBy { it.chatId },
            )

    fun summarizePoster(
        poster: PosterInput,
        nowSeconds: Int,
    ): PosterSummary? {
        val live =
            poster.stories
                .filter {
                    // Expired = not live and at/past the 24 h TTL.
                    it.isLive || it.dateSeconds <= 0 ||
                        nowSeconds - it.dateSeconds < STORY_TTL_SECONDS
                }
                .groupBy { it.storyId }
                .values
                .map { reports -> reports.maxByOrNull { it.dateSeconds }!! }
                .sortedWith(compareBy<StoryInput> { it.dateSeconds }.thenBy { it.storyId })
        if (live.isEmpty()) return null
        val entries =
            live.map { story ->
                StoryEntry(
                    storyId = story.storyId,
                    dateSeconds = story.dateSeconds,
                    isForCloseFriends = story.isForCloseFriends,
                    isLive = story.isLive,
                    isUnseen = story.storyId > poster.maxReadStoryId,
                    kind = if (story.isLive) StoryKind.LIVE else StoryKind.UNKNOWN,
                )
            }
        return PosterSummary(
            chatId = poster.chatId,
            order = poster.order,
            stories = entries,
            unseenCount = entries.count { it.isUnseen },
            hasLive = entries.any { it.isLive },
            hasCloseFriends = entries.any { it.isForCloseFriends },
            latestDateSeconds = entries.maxOf { it.dateSeconds },
            firstUnseenStoryId =
                entries.firstOrNull { it.isUnseen }?.storyId
                    ?: entries.first().storyId,
        )
    }

    /**
     * Fold one ChatActiveStories report into the poster map (A2
     * step 2): a poster whose story list came back empty is removed
     * (all expired or deleted), otherwise the newest report replaces
     * the old one wholesale — TDLib sends the full list each time,
     * never a delta.
     */
    fun applyUpdate(
        current: Map<Long, PosterInput>,
        update: PosterInput,
    ): Map<Long, PosterInput> =
        if (update.stories.isEmpty()) {
            current - update.chatId
        } else {
            current + (update.chatId to update)
        }

    /**
     * Full-story detail fetched via GetStory (kind + caption, step 3;
     * step 4 adds the media file: [fileId] is the TDLib file to
     * download and [localPath] where the download landed, null when
     * the story has no downloadable media or the download failed —
     * the viewer then falls back to the kind + caption dialog).
     */
    data class StoryDetail(
        val kind: StoryKind,
        val caption: String?,
        val dateSeconds: Int,
        val fileId: Int = 0,
        val localPath: String? = null,
        val durationSeconds: Int = 0,
        val canBeDeleted: Boolean = false,
        val canBeReplied: Boolean = false,
        val canBeEdited: Boolean = false,
        val canGetInteractions: Boolean = false,
        val chosenReactionKey: String? = null,
        val viewCount: Int = 0,
        val reactionCount: Int = 0,
        // Slice 540: TdApi.Story.isVisibleOnlyForSelf.
        // Positive-only: false = visible to its audience
        // (or unknown) and stays silent; true means only
        // Joe can see this story, which looked identical
        // to a public one in the viewer.
        val isVisibleOnlyForSelf: Boolean = false,
        // Slice 541: TdApi.Story.hasExpiredViewers.
        // Positive-only: false = the viewers list is
        // complete (or unknown) and stays silent; true
        // means some viewers have expired, so the list
        // Joe opens is shorter than the view count.
        val hasExpiredViewers: Boolean = false,
        // Slice 542: TdApi.Story.isPostedToChatPage.
        // Positive-only: false = story lives only in
        // the stories list (or unknown) and stays
        // silent; true means it is also posted to the
        // chat page, which looked identical before.
        val isPostedToChatPage: Boolean = false,
        // Slice 543: TdApi.Story.isBeingPosted /
        // isBeingEdited. Positive-only: false = the
        // story is settled (or unknown) and stays
        // silent; true means TDLib is still posting
        // or editing it, which looked identical to a
        // finished story in the viewer.
        val isBeingPosted: Boolean = false,
        val isBeingEdited: Boolean = false,
        // Slice 544: TdApi.Story.repostInfo.
        // Positive-only: null repostInfo = an original
        // story (or unknown) and stays silent; present
        // means this story was reposted from another
        // poster, which looked identical to an original
        // in the viewer. Origin name is the hidden-user
        // poster name, or the public origin chat title
        // when it resolves; content-modified names that
        // the repost changed the original content.
        val isRepost: Boolean = false,
        val repostOriginName: String? = null,
        val repostContentModified: Boolean = false,
        // Slice 545: TdApi.Story.isEdited.
        // Positive-only: false = never edited (or
        // unknown) and stays silent; true means the
        // poster edited the story after posting,
        // which looked identical to an original.
        val isEdited: Boolean = false,
        // Slice 546: TdApi.Story.music (Audio).
        // Positive-only: null = no soundtrack (or
        // unknown) and stays silent; present means
        // the story carries music, which looked
        // silent in the viewer. Pre-formatted
        // "Title — Performer" (either part may be
        // missing); the audio file itself is never
        // downloaded or played from this label.
        val musicLabel: String? = null,
        // Slice 547: TdApi.Story.albumIds.
        // Positive-only: 0 = in no album (or
        // unknown) and stays silent; positive
        // means the story is filed in that many
        // story albums, which looked identical
        // to an unfiled story in the viewer.
        // Count only; album ids never shown.
        val albumCount: Int = 0,
        // Slice 548: TdApi.Story.privacySettings.
        // Positive-only: null = everyone (or
        // unknown) and stays silent; a restricted
        // audience (contacts, close friends,
        // selected users, or everyone with
        // exclusions) looked identical to a public
        // story in the viewer. Pre-formatted label;
        // user ids are counted, never shown.
        val privacyLabel: String? = null,
        // Slice 549: TdApi.Story.areas.
        // Positive-only: null = no interactive
        // stickers (or unknown) and stays silent;
        // present means the story carries tappable
        // areas (link, location, reaction, ...)
        // a keypad viewer cannot tap, which looked
        // like a plain story. Pre-formatted label
        // naming the sticker kinds only; urls,
        // coordinates and counts never shown.
        val areasLabel: String? = null,
        // Slice 550: TdApi.Story.canGetStatistics.
        // Positive-only: false = no story statistics
        // access (or unknown) and stays silent; true
        // means statistics exist for this story, which
        // looked identical to a story without them.
        // Display only; statistics are never fetched.
        val canGetStatistics: Boolean = false,
        // Slice 551: TdApi.Story.canBeForwarded.
        // Positive-only: false = forwarding not
        // allowed (or unknown) and stays silent;
        // true means the poster allows this story
        // to be forwarded, which looked identical
        // to a forward-blocked story in the viewer.
        // Display only; never forwards anything.
        val canBeForwarded: Boolean = false,
        // Slice 552: TdApi.Story.canToggleIsPostedToChatPage.
        // Gates the Story Actions toggle that posts this
        // story to (or removes it from) the chat page;
        // false = toggle not allowed (or unknown) and the
        // menu item stays hidden.
        val canToggleIsPostedToChatPage: Boolean = false,
        // Slice 553: TdApi.Story.canSetPrivacySettings.
        // Gates the Story Actions privacy menu; false =
        // audience not changeable (or unknown) and the
        // menu item stays hidden. [privacy] is the
        // current coarse audience (null = selected
        // users / unknown, not offered in the menu);
        // [privacyExceptUserIds] is carried only so a
        // change preserves existing exclusions — the
        // ids are never shown.
        val canSetPrivacySettings: Boolean = false,
        val privacy: PostPrivacy? = null,
        val privacyExceptUserIds: List<Long> = emptyList(),
        val privacySelectedUserIds: List<Long> = emptyList(),
        // Slice 554: TdApi.Story.canBeAddedToAlbum.
        // Gates the Story Actions album picker;
        // [albumIds] (never shown raw) check-marks
        // albums this story is already filed in.
        val canBeAddedToAlbum: Boolean = false,
        val albumIds: List<Int> = emptyList(),
        val links: List<StoryLink> = emptyList(),
        val locations: List<StoryLocation> = emptyList(),
    )

    /** Outbound URL preserved from a story link sticker or caption URL entity. */
    data class StoryLink(
        val url: String,
        val label: String = url,
    )

    /** Geographic coordinates preserved from a story location or venue sticker. */
    data class StoryLocation(
        val latitude: Double,
        val longitude: Double,
        val label: String,
        val address: String? = null,
    )

    /** Slice 554: one story album in the album picker. */
    data class StoryAlbumChoice(val id: Int, val name: String)

    /** Slice 559: one story filed in an album, for the album browser. */
    data class AlbumStoryChoice(
        val storyId: Int,
        val dateSeconds: Int,
        val kind: StoryKind,
        val caption: String? = null,
    ) {
        /** Slice 559: one D-pad row in the album story list. */
        fun label(
            position: Int,
            total: Int,
            nowSeconds: Int,
        ): String {
            val kindLabel =
                when (kind) {
                    StoryKind.PHOTO -> "photo"
                    StoryKind.VIDEO -> "video"
                    StoryKind.LIVE -> "live"
                    else -> "story"
                }
            val clean = caption?.trim()?.replace(Regex("\\s+"), " ")?.takeIf { it.isNotEmpty() }
            val suffix = if (clean != null) " — ${clean.take(40)}" else ""
            return "Story ${position + 1}/$total — $kindLabel, ${ageLabel(dateSeconds, nowSeconds)} ago$suffix"
        }
    }

    data class StoryInteractionItem(
        val actorName: String,
        val reactionKey: String? = null,
        val isForward: Boolean = false,
        val isRepost: Boolean = false,
        val dateSeconds: Int = 0,
    )

    data class StoryInteractionsPage(
        val totalCount: Int,
        val totalReactionCount: Int = 0,
        val items: List<StoryInteractionItem>,
        val nextOffset: String = "",
    )

    /** One PhotoSize as the manager maps it for [pickPhotoFileId]. */
    data class PhotoSizeInput(
        val fileId: Int,
        val width: Int,
        val height: Int,
    )

    /**
     * Which photo size to download for the viewer (A2 step 4): the
     * largest by area, ties broken by width then fileId so the pick
     * is stable. Sizes with no file are ignored; 0 = nothing usable.
     * Full size over a thumbnail: the flip screen is small, but the
     * viewer's zoom steps need real pixels behind them.
     */
    fun pickPhotoFileId(sizes: List<PhotoSizeInput>): Int =
        sizes
            .filter { it.fileId > 0 }
            .maxWithOrNull(
                compareBy<PhotoSizeInput> { it.width.toLong() * it.height }
                    .thenBy { it.width }
                    .thenBy { it.fileId },
            )?.fileId ?: 0

    /** Relative age for list rows: "now", "5m", "3h", "1d". */
    fun ageLabel(
        dateSeconds: Int,
        nowSeconds: Int,
    ): String {
        val age = (nowSeconds - dateSeconds).coerceAtLeast(0)
        return when {
            age < 60 -> "now"
            age < 3600 -> "${age / 60}m"
            age < STORY_TTL_SECONDS -> "${age / 3600}h"
            else -> "${age / STORY_TTL_SECONDS}d"
        }
    }

    /**
     * One D-pad row in the stories list (A2 step 3): unseen dot,
     * live / close-friends markers, title, story count, how many
     * are new, and the newest story's age. Plain text so the row
     * reads correctly through accessibility announcement too.
     */
    fun rowLabel(
        poster: PosterSummary,
        title: String,
        nowSeconds: Int,
    ): String {
        val markers =
            buildString {
                if (poster.hasUnseen) append("● ")
                if (poster.hasLive) append("🔴 LIVE ")
                if (poster.hasCloseFriends) append("💚 ")
            }
        val count = poster.stories.size
        val parts = mutableListOf("$count ${if (count == 1) "story" else "stories"}")
        if (poster.unseenCount > 0) parts.add("${poster.unseenCount} new")
        parts.add(ageLabel(poster.latestDateSeconds, nowSeconds))
        return "$markers$title — ${parts.joinToString(", ")}"
    }

    /** One row in a poster's story list: position, age, state. */
    fun storyLabel(
        entry: StoryEntry,
        position: Int,
        total: Int,
        nowSeconds: Int,
    ): String {
        val state =
            when {
                entry.isLive -> "🔴 LIVE"
                entry.isUnseen -> "new"
                else -> "seen"
            }
        val close = if (entry.isForCloseFriends) ", 💚 close friends" else ""
        return "Story ${position + 1}/$total — ${ageLabel(entry.dateSeconds, nowSeconds)}, $state$close"
    }

    /**
     * Where "View stories" opens (A2 step 5): the first unseen
     * story, else the oldest — the index form of
     * [PosterSummary.firstUnseenStoryId], 0 for an empty poster.
     */
    fun openIndex(poster: PosterSummary): Int {
        val target = poster.firstUnseenStoryId ?: return 0
        val index = poster.stories.indexOfFirst { it.storyId == target }
        return if (index >= 0) index else 0
    }

    /**
     * Left/Right stepping across one poster's stories (A2 step 5):
     * the neighbouring index, or null at either end so the viewer
     * stays put and announces first/last instead of wrapping.
     */
    fun neighborIndex(
        current: Int,
        total: Int,
        delta: Int,
    ): Int? {
        val next = current + delta
        return if (next in 0 until total) next else null
    }

    /**
     * Who may see a story TeleFlip posts (A2 step 6). Maps onto
     * TDLib's StoryPrivacySettingsEveryone / Contacts /
     * CloseFriends / SelectedUsers in StoriesFlow.
     */
    enum class PostPrivacy(val label: String) {
        EVERYONE("🌍 Everyone"),
        CONTACTS("👥 My contacts"),
        CLOSE_FRIENDS("💚 Close friends"),
        SELECTED_USERS("👤 Selected users"),
        ;

        /**
         * Viewer label for this audience (slices
         * 548/553): null for everyone with no
         * exclusions so public stories stay silent;
         * exclusions and selected users are counted, never named.
         * Shared by the detail fetch and the privacy
         * menu's detail update so they cannot drift.
         */
        fun viewerLabel(
            exceptCount: Int,
            selectedCount: Int = 0,
        ): String? {
            val except =
                exceptCount.takeIf { it > 0 }
                    ?.let { "except $it ${if (it == 1) "person" else "people"}" }
            return when (this) {
                EVERYONE -> except?.let { "🌍 Everyone $it" }
                CONTACTS -> "👥 Contacts only" + (except?.let { " · $it" } ?: "")
                CLOSE_FRIENDS -> "💚 Close friends only"
                SELECTED_USERS -> "👤 Selected users" + (selectedCount.takeIf { it > 0 }?.let { " ($it)" } ?: "")
            }
        }
    }

    /** Pre-publish options for [TdApi.PostStory]. */
    data class PostOptions(
        val activePeriodSeconds: Int = STORY_TTL_SECONDS,
        val privacy: PostPrivacy = PostPrivacy.EVERYONE,
        val selectedUserIds: List<Long> = emptyList(),
        val isPostedToChatPage: Boolean = false,
        val protectContent: Boolean = false,
    ) {
        fun normalizedPeriodSeconds(): Int =
            if (activePeriodSeconds in STORY_PERIOD_OPTIONS_SECONDS) {
                activePeriodSeconds
            } else {
                STORY_TTL_SECONDS
            }

        fun nextPeriod(): PostOptions {
            val current = normalizedPeriodSeconds()
            val idx = STORY_PERIOD_OPTIONS_SECONDS.indexOf(current)
            val next = STORY_PERIOD_OPTIONS_SECONDS[(idx + 1) % STORY_PERIOD_OPTIONS_SECONDS.size]
            return copy(activePeriodSeconds = next)
        }

        fun periodLabel(): String = "${normalizedPeriodSeconds() / 3600} hours"
    }

    /**
     * Which story content a picked file becomes (A2 step 6), from
     * the picker's MIME type with the file name as fallback when a
     * picker reports a generic type. Null = not postable as a
     * story (only photo/video stories exist).
     */
    fun postKind(
        mimeType: String?,
        fileName: String?,
    ): StoryKind? {
        val mime = mimeType?.lowercase().orEmpty()
        if (mime.startsWith("image/")) return StoryKind.PHOTO
        if (mime.startsWith("video/")) return StoryKind.VIDEO
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif" -> StoryKind.PHOTO
            "mp4", "mov", "mkv", "webm", "3gp", "avi" -> StoryKind.VIDEO
            else -> null
        }
    }
}

/**
 * Pure-Kotlin helpers for story actions, viewer lists, local
 * deletion pruning, and shared-story chat labels (separate from
 * [StorySummary] to keep object function counts under detekt limits).
 */
object StoryActionsHelper {
    /**
     * Prune a single deleted story from the local poster map.
     * Drops the poster entirely if no stories remain.
     */
    fun removeStory(
        current: Map<Long, StorySummary.PosterInput>,
        chatId: Long,
        storyId: Int,
    ): Map<Long, StorySummary.PosterInput> {
        val poster = current[chatId] ?: return current
        val remaining = poster.stories.filterNot { it.storyId == storyId }
        return if (remaining.isEmpty()) {
            current - chatId
        } else {
            current + (chatId to poster.copy(stories = remaining))
        }
    }

    /** Format one row in the story viewers and reactions menu. */
    fun formatInteractionLabel(item: StorySummary.StoryInteractionItem): String {
        val name = item.actorName.ifBlank { "Unknown" }
        val suffix =
            when {
                !item.reactionKey.isNullOrBlank() -> " ${item.reactionKey}"
                item.isRepost -> " 🔁 Reposted"
                item.isForward -> " ↪ Forwarded"
                else -> ""
            }
        return "$name$suffix"
    }

    /**
     * Viewer suffix for a self-only story (slice 540):
     * a line naming that only Joe can see it, or null
     * when the story is visible to its audience.
     * Display only; never changes privacy settings.
     */
    fun selfOnlySuffix(isVisibleOnlyForSelf: Boolean): String? = if (isVisibleOnlyForSelf) "\n\n🔒 Visible only to you" else null

    /**
     * Viewers-row suffix for expired viewers (slice
     * 541): names that some viewers have expired so a
     * short list next to a higher view count does not
     * read as missing people, or empty when complete.
     * Display only; never fetches interactions.
     */
    fun expiredViewersSuffix(hasExpiredViewers: Boolean): String = if (hasExpiredViewers) " · some viewers expired" else ""

    /**
     * Viewer suffix for a story also posted to the
     * chat page (slice 542): a line naming that it
     * lives on the chat page too, or null when it
     * only sits in the stories list. Display only;
     * never posts or unposts anything.
     */
    fun postedToChatPageSuffix(isPostedToChatPage: Boolean): String? = if (isPostedToChatPage) "\n\n📌 Posted to chat page" else null

    /**
     * Viewer suffix for a story TDLib is still
     * posting or editing (slice 543): a line naming
     * the in-flight state, both lines when both
     * hold, or null when the story is settled.
     * Display only; never posts or edits anything.
     */
    fun postingStateSuffix(
        isBeingPosted: Boolean,
        isBeingEdited: Boolean,
    ): String? {
        val lines =
            listOfNotNull(
                if (isBeingPosted) "\n\n⏳ Posting…" else null,
                if (isBeingEdited) "\n\n✏️ Editing…" else null,
            )
        return lines.joinToString("").ifEmpty { null }
    }

    /**
     * Viewer suffix for a reposted story (slice
     * 544): a line naming the repost, its origin
     * when known, and whether the content was
     * modified, or null for an original story.
     * Display only; never reposts anything.
     */
    fun repostSuffix(
        isRepost: Boolean,
        originName: String?,
        contentModified: Boolean,
    ): String? {
        if (!isRepost) return null
        val origin = originName?.trim()?.takeIf { it.isNotEmpty() }
        val from = if (origin != null) " from $origin" else ""
        val modified = if (contentModified) " · content modified" else ""
        return "\n\n🔁 Reposted$from$modified"
    }

    /**
     * Caption (or body) text with the display-only
     * story suffixes appended: posting state (slice
     * 543), self-only (slice 540),
     * posted-to-chat-page (slice 542), repost
     * attribution (slice 544), edited
     * (slice 545), soundtrack (slice 546),
     * album filing (slice 547, inlined
     * like edited — a new suffix function
     * would breach detekt TooManyFunctions),
     * restricted audience (slice 548), then
     * interactive stickers (slice 549), then
     * statistics access (slice 550, inlined), then
     * forwarding allowed (slice 551, inlined).
     * Takes the detail so
     * callers stay one short line and the Elvis
     * chain stays out of the dialogs, keeping their
     * complexity and size in budget.
     */
    fun detailCaption(
        caption: String?,
        detail: StorySummary.StoryDetail,
    ): String =
        (caption ?: "") + (postingStateSuffix(detail.isBeingPosted, detail.isBeingEdited) ?: "") +
            (selfOnlySuffix(detail.isVisibleOnlyForSelf) ?: "") + (postedToChatPageSuffix(detail.isPostedToChatPage) ?: "") +
            (repostSuffix(detail.isRepost, detail.repostOriginName, detail.repostContentModified) ?: "") +
            (if (detail.isEdited) "\n\n✏️ Edited" else "") +
            labelLine(detail.musicLabel, "🎵 ") +
            when {
                detail.albumCount == 1 -> "\n\n📚 In album"
                detail.albumCount > 1 -> "\n\n📚 In ${detail.albumCount} albums"
                else -> ""
            } +
            labelLine(detail.privacyLabel) + labelLine(detail.areasLabel) +
            (if (detail.canGetStatistics) "\n\n📊 Statistics available" else "") +
            (if (detail.canBeForwarded) "\n\n➡️ Can be forwarded" else "")

    /** Chat preview label for a shared [org.drinkless.tdlib.TdApi.MessageStory]. */
    fun sharedStoryLabel(viaMention: Boolean): String = if (viaMention) "📖 [Mentioned in story]" else "📖 [Story]"

    /** User-facing message when a shared story can no longer be loaded. */
    fun expiredStoryMessage(error: String?): String {
        val msg = error?.trim().orEmpty()
        return if (msg.isBlank() || msg.contains("not found", ignoreCase = true) || msg.contains("expired", ignoreCase = true)) {
            "Story has expired or is no longer available"
        } else {
            msg
        }
    }
}

/** One pre-formatted label as its own viewer line, or empty. */
private fun labelLine(
    label: String?,
    prefix: String = "",
): String = label?.trim()?.takeIf { it.isNotEmpty() }?.let { "\n\n$prefix$it" } ?: ""
