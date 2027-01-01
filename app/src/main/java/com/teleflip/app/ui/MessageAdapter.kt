package com.teleflip.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ImageSpan
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.Disposable
import coil.request.ImageRequest
import coil.size.Scale
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityActionListener
import com.teleflip.app.accessibility.AccessibilityActionManager
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.media.RaiseToListenPolicy
import com.teleflip.app.media.TgsDecoder
import com.teleflip.app.media.VoiceOutputRoute
import com.teleflip.app.media.formatElapsedTotal
import com.teleflip.app.model.AuthorSignatureLabel
import com.teleflip.app.model.AutoDeleteLabel
import com.teleflip.app.model.BooleanMetadataLabel
import com.teleflip.app.model.BusinessBotLabel
import com.teleflip.app.model.ChecklistPolicy
import com.teleflip.app.model.DateDividerPolicy
import com.teleflip.app.model.DocumentMediaPolicy
import com.teleflip.app.model.FactCheckLabel
import com.teleflip.app.model.ForwardNavigationPolicy
import com.teleflip.app.model.ImportedMessageLabel
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.LiveLocationLabel
import com.teleflip.app.model.LiveLocationViewedLabel
import com.teleflip.app.model.MediaAlbumLabel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageEffectLabel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.MessageSummaryLabel
import com.teleflip.app.model.PaidMessageLabel
import com.teleflip.app.model.PaidSuggestedPostLabel
import com.teleflip.app.model.PollBeingChosenLabel
import com.teleflip.app.model.PollCloseDateLabel
import com.teleflip.app.model.PollCountryCodesLabel
import com.teleflip.app.model.PollDescriptionLabel
import com.teleflip.app.model.PollMediaLabel
import com.teleflip.app.model.PollMembersOnlyLabel
import com.teleflip.app.model.PollOptionAddedLabel
import com.teleflip.app.model.PollOptionMediaLabel
import com.teleflip.app.model.PollOptionOrderPolicy
import com.teleflip.app.model.PollRecentVotersLabel
import com.teleflip.app.model.PollResultsHiddenLabel
import com.teleflip.app.model.PollRevotingLabel
import com.teleflip.app.model.PollVoteRestrictionLabel
import com.teleflip.app.model.PollVotersVisibleLabel
import com.teleflip.app.model.ProtectedContentLabel
import com.teleflip.app.model.RestrictionLabel
import com.teleflip.app.model.SelfDestructLabel
import com.teleflip.app.model.SenderBoostLabel
import com.teleflip.app.model.SenderTagLabel
import com.teleflip.app.model.SuggestedPostLabel
import com.teleflip.app.model.TimestampedMediaLabel
import com.teleflip.app.model.TranslationLanguagePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UnreadDividerPolicy
import com.teleflip.app.model.UnreadReactionsLabel
import com.teleflip.app.model.VenuePolicy
import com.teleflip.app.model.ViaBotLabel
import com.teleflip.app.model.ViewCountLabel
import com.teleflip.app.telegram.DownloadProgress
import com.teleflip.app.telegram.DownloadProgressFormatter
import com.teleflip.app.telegram.ReactionMapper
import com.teleflip.app.telegram.TelegramManager
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

class MessageAdapter(
    private val onMessageFocused: ((MessageModel) -> Unit)? = null,
    private val onMessageAction: ((MessageModel) -> Unit)? = null,
    private val onTranscribeClick: ((MessageModel) -> Unit)? = null,
    private val customEmojiResolver: ((String) -> String?)? = null,
    private val onMessageAccessibilityAction: ((actionId: Int, message: MessageModel) -> Boolean)? = null,
    private val onQuoteClick: ((Long) -> Unit)? = null,
    private val onReactionsClick: ((MessageModel) -> Unit)? = null,
    private val onInlineControlFocused: ((MessageModel, Int) -> Unit)? = null,
    private val onForwardHeaderClick: ((MessageModel) -> Unit)? = null,
) : RecyclerView.Adapter<MessageAdapter.MessageViewHolder>() {
    private val differ = BoundedListDiffer(this, MessageDiffCallback())

    private val messageAccessibilityActionListener =
        AccessibilityActionListener<MessageModel> { actionId, item ->
            onMessageAccessibilityAction?.invoke(actionId, item) ?: false
        }

    val currentList: List<MessageModel>
        get() = differ.currentList

    override fun getItemCount(): Int = currentList.size

    private fun getItem(position: Int): MessageModel = currentList[position]

    companion object {
        const val PAYLOAD_PLAYBACK_STATE = "PAYLOAD_PLAYBACK_STATE"
        const val PAYLOAD_DOWNLOAD_PROGRESS = "PAYLOAD_DOWNLOAD_PROGRESS"
        const val PAYLOAD_TRANSLATION_STATE = "PAYLOAD_TRANSLATION_STATE"
        private val REDUNDANT_MEDIA_TAGS =
            setOf(
                "📷 [Photo]",
                "📹 [Video]",
                "🎞️ [GIF]",
                "🎤 [Voice Note]",
                "🎵 [Audio]",
                "📍 [Location]",
                "📍 [Live location]",
                "📍 [Live location ended]",
                "📊 [Poll]",
            )
    }

    private var playingMessageId: Long? = null
    private var pausedMessageId: Long? = null
    private var currentSpeed: Float = 1.0f
    private var currentOutputRoute: VoiceOutputRoute = VoiceOutputRoute.SPEAKER

    /** Latest playback position per message id (phase110 step 2): current/total ms from VoicePlayer's 500 ms `onProgress` tick. */
    private val playbackProgressById = mutableMapOf<Long, Pair<Int, Int>>()

    /** Latest download progress by file id; written on Main by MainActivity. */
    var progressByFileId: Map<Int, DownloadProgress> = emptyMap()

    /** Index from positive [MessageModel.mediaFileId] to adapter positions, rebuilt on list commit. */
    private var positionsByMediaFileId: Map<Int, List<Int>> = emptyMap()

    /** Optional inline translation resolver returning `(translatedText, languageCode)` when active. */
    var translationResolver: ((MessageModel) -> Pair<String, String>?)? = null

    /** Message IDs whose spoiler media has been revealed in this session. */
    private val revealedMediaSpoilerIds = mutableSetOf<Long>()

    /** Stable opening-session unread anchor for the in-row Unread Messages divider. */
    private var unreadDividerLastReadId: Long = 0L
    private var unreadDividerCount: Int = 0

    private val focusRestorer = RecyclerViewFocusRestorer()

    internal var dateContextCache = DateContextCache()

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        focusRestorer.onAttachedToRecyclerView(recyclerView)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        super.onDetachedFromRecyclerView(recyclerView)
        focusRestorer.onDetachedFromRecyclerView(recyclerView)
    }

    fun submitList(newItems: List<MessageModel>?) {
        submitList(newItems, null)
    }

    fun submitList(
        newItems: List<MessageModel>?,
        commitCallback: Runnable?,
    ) {
        val rv = focusRestorer.attachedRecyclerView
        var focusedMessageId: Long? = null
        var oldPos = -1

        if (rv != null && rv.hasFocus()) {
            val focusedChild = rv.focusedChild
            if (focusedChild != null) {
                oldPos = rv.getChildAdapterPosition(focusedChild)
                if (oldPos in 0 until currentList.size) {
                    focusedMessageId = getItem(oldPos)?.id
                }
            }
        }

        val oldFirstUnreadIdx =
            UnreadDividerPolicy.firstUnreadIndex(currentList, unreadDividerLastReadId, unreadDividerCount)
        val oldFirstUnreadId = if (oldFirstUnreadIdx in currentList.indices) currentList[oldFirstUnreadIdx].id else 0L

        differ.submitList(
            newItems,
            Runnable {
                rebuildMediaFileIdIndex(currentList)
                if (rv != null && focusedMessageId != null) {
                    val list = currentList
                    var targetPos = list.indexOfFirst { it.id == focusedMessageId }
                    if (targetPos == -1 && list.isNotEmpty() && oldPos != -1) {
                        targetPos = oldPos.coerceIn(0, list.size - 1)
                    }

                    if (targetPos != -1 && list.isNotEmpty()) {
                        focusRestorer.restoreFocusTo(rv, targetPos)
                    }
                }
                // Date-divider headers depend on the previous
                // row, so rebind the head rows: a prepended
                // older page changes the first old row's
                // predecessor without changing the row itself.
                if (currentList.isNotEmpty()) {
                    notifyItemRangeChanged(0, minOf(2, currentList.size))
                }
                rebindUnreadDividerIfMoved(oldFirstUnreadId)
                commitCallback?.run()
            },
        )
    }

    fun setUnreadDividerAnchor(
        lastReadInboxMessageId: Long,
        unreadCount: Int,
    ) {
        val oldPos = UnreadDividerPolicy.firstUnreadIndex(currentList, unreadDividerLastReadId, unreadDividerCount)
        unreadDividerLastReadId = lastReadInboxMessageId
        unreadDividerCount = unreadCount
        val newPos = UnreadDividerPolicy.firstUnreadIndex(currentList, unreadDividerLastReadId, unreadDividerCount)
        if (oldPos != newPos) {
            if (oldPos in currentList.indices) notifyItemChanged(oldPos)
            if (newPos in currentList.indices) notifyItemChanged(newPos)
        }
    }

    private fun rebindUnreadDividerIfMoved(oldFirstUnreadId: Long) {
        val newFirstUnreadIdx =
            UnreadDividerPolicy.firstUnreadIndex(currentList, unreadDividerLastReadId, unreadDividerCount)
        val newFirstUnreadId = if (newFirstUnreadIdx in currentList.indices) currentList[newFirstUnreadIdx].id else 0L
        if (oldFirstUnreadId != newFirstUnreadId) {
            if (oldFirstUnreadId != 0L) {
                val stalePos = currentList.indexOfFirst { it.id == oldFirstUnreadId }
                if (stalePos in currentList.indices) notifyItemChanged(stalePos)
            }
            if (newFirstUnreadIdx in currentList.indices) {
                notifyItemChanged(newFirstUnreadIdx)
            }
        }
    }

    private fun notifyPlaybackPositions(vararg ids: Long?) {
        val seen = mutableSetOf<Int>()
        for (id in ids) {
            val pos = id?.let { getPositionForMessageId(it) } ?: -1
            if (pos != -1 && seen.add(pos)) {
                notifyItemChanged(pos, PAYLOAD_PLAYBACK_STATE)
            }
        }
    }

    fun setPlayingMessageId(
        id: Long?,
        speed: Float = currentSpeed,
    ) {
        val previousId = playingMessageId
        val previousPausedId = pausedMessageId
        playingMessageId = id
        currentSpeed = speed
        // A note starting to play supersedes any paused one.
        if (id != null) pausedMessageId = null
        // A finished, failed or superseded note drops its stored position
        // with its playing mark (phase110 step 2). Pausing keeps it:
        // setPausedMessageId assigns the field directly, not via this fun.
        if (previousId != null && previousId != id) {
            playbackProgressById.remove(previousId)
        }
        notifyPlaybackPositions(previousId, previousPausedId, id)
    }

    /** Mark a voice note paused (position kept) or clear the paused mark. */
    fun setPausedMessageId(id: Long?) {
        val previousPausedId = pausedMessageId
        val previousPlayingId = playingMessageId
        pausedMessageId = id
        if (id != null) playingMessageId = null
        notifyPlaybackPositions(previousPausedId, previousPlayingId, id)
    }

    /**
     * Record the latest playback position for a voice/audio row
     * (phase110 step 2): the 500 ms `onProgress` tick from VoicePlayer.
     * Rebinds only that row through the playback payload, so a tick
     * never disturbs D-pad focus.
     */
    fun setPlaybackProgress(
        messageId: Long,
        currentMs: Int,
        totalMs: Int,
    ) {
        playbackProgressById[messageId] = currentMs to totalMs
        val pos = getPositionForMessageId(messageId)
        if (pos != -1) {
            notifyItemChanged(pos, PAYLOAD_PLAYBACK_STATE)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        currentSpeed = speed
        val activeId = playingMessageId ?: pausedMessageId ?: return
        val activePos = getPositionForMessageId(activeId)
        if (activePos != -1) {
            notifyItemChanged(activePos, PAYLOAD_PLAYBACK_STATE)
        }
    }

    fun setOutputRoute(route: VoiceOutputRoute) {
        currentOutputRoute = route
        val activeId = playingMessageId ?: pausedMessageId ?: return
        val activePos = getPositionForMessageId(activeId)
        if (activePos != -1) {
            notifyItemChanged(activePos, PAYLOAD_PLAYBACK_STATE)
        }
    }

    fun notifyTranslationChanged(messageId: Long) {
        val pos = getPositionForMessageId(messageId)
        if (pos != -1) {
            notifyItemChanged(pos, PAYLOAD_TRANSLATION_STATE)
        }
    }

    fun notifyAllTranslationsChanged() {
        if (itemCount > 0) {
            notifyItemRangeChanged(0, itemCount, PAYLOAD_TRANSLATION_STATE)
        }
    }

    fun isMediaSpoilerRevealed(messageId: Long): Boolean = messageId in revealedMediaSpoilerIds

    fun revealMediaSpoiler(messageId: Long) {
        if (revealedMediaSpoilerIds.add(messageId)) {
            val pos = getPositionForMessageId(messageId)
            if (pos != -1) {
                notifyItemChanged(pos)
            }
        }
    }

    fun getItemAt(position: Int): MessageModel? {
        return if (position in 0 until currentList.size) getItem(position) else null
    }

    fun getPositionForMessageId(messageId: Long): Int {
        return currentList.indexOfFirst { it.id == messageId }
    }

    fun getPositionsForMediaFileId(fileId: Int): List<Int> = positionsByMediaFileId[fileId].orEmpty()

    private fun rebuildMediaFileIdIndex(list: List<MessageModel>) {
        if (list.isEmpty()) {
            positionsByMediaFileId = emptyMap()
            return
        }
        val index = HashMap<Int, MutableList<Int>>()
        list.forEachIndexed { pos, message ->
            val fileId = message.mediaFileId
            if (fileId > 0) {
                index.getOrPut(fileId) { ArrayList(1) }.add(pos)
            }
        }
        positionsByMediaFileId = index
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): MessageViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.view_message_item, parent, false)
        return MessageViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: MessageViewHolder,
        position: Int,
    ) {
        val message = getItem(position)
        val previousDateSeconds =
            if (position > 0) getItem(position - 1).dateSeconds else 0
        val dateContext = dateContextCache.current()
        val dividerLabel =
            DateDividerPolicy.dividerLabel(
                previousDateSeconds,
                message.dateSeconds,
                dateContext.today,
                dateContext.zone,
                dateContext.locale,
            )
        val unreadDividerLabel =
            UnreadDividerPolicy.dividerLabel(
                currentList,
                position,
                unreadDividerLastReadId,
                unreadDividerCount,
            )
        holder.bind(message)
        holder.bindDivider(dividerLabel)
        holder.bindUnreadDivider(unreadDividerLabel)
    }

    override fun onBindViewHolder(
        holder: MessageViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads)
        } else {
            val message = getItem(position)
            var handled = false
            for (payload in payloads) {
                if (payload == PAYLOAD_PLAYBACK_STATE) {
                    holder.bindPlaybackState(message)
                    handled = true
                }
                if (payload == PAYLOAD_DOWNLOAD_PROGRESS) {
                    holder.bindDownloadProgress(message, progressByFileId[message.mediaFileId])
                    handled = true
                }
                if (payload == PAYLOAD_TRANSLATION_STATE) {
                    holder.bindTranslationState(message)
                    handled = true
                }
            }
            if (handled) {
                holder.updateBoundMessage(message)
            } else {
                super.onBindViewHolder(holder, position, payloads)
            }
        }
    }

    override fun onViewRecycled(holder: MessageViewHolder) {
        super.onViewRecycled(holder)
        holder.clearBoundMessage()
        holder.clearImage()
        holder.clearDownloadProgress()
        AccessibilityActionManager.clearActions(holder.itemView)
    }

    private fun bindInlineControlFocus(
        view: View?,
        message: MessageModel,
        visible: Boolean,
    ) {
        if (visible) {
            view?.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    onInlineControlFocused?.invoke(message, v.id)
                }
            }
        } else {
            view?.onFocusChangeListener = null
        }
    }

    private fun bindForwardedHeader(
        tvForwarded: TextView?,
        message: MessageModel,
    ) {
        if (tvForwarded == null) return
        if (message.forwardedFrom.isBlank()) {
            tvForwarded.visibility = View.GONE
            tvForwarded.contentDescription = null
            tvForwarded.setOnClickListener(null)
            tvForwarded.isFocusable = false
            tvForwarded.isClickable = false
            bindInlineControlFocus(tvForwarded, message, visible = false)
            return
        }
        val context = tvForwarded.context
        val isNavigable = ForwardNavigationPolicy.isNavigable(message)
        tvForwarded.visibility = View.VISIBLE
        if (isNavigable) {
            val density = context.resources.displayMetrics.density
            val padH = (6 * density).toInt()
            val padV = (2 * density).toInt()
            tvForwarded.text = context.getString(R.string.ui_messageadapter_forwarded_from_navigable, message.forwardedFrom)
            tvForwarded.contentDescription =
                context.getString(R.string.ui_messageadapter_forwarded_from_navigable_cd, message.forwardedFrom)
            tvForwarded.background = ContextCompat.getDrawable(context, R.drawable.bg_tab_indicator)
            tvForwarded.setPadding(padH, padV, padH, padV)
            tvForwarded.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfFocusGold))
            tvForwarded.setTypeface(null, Typeface.BOLD)
            tvForwarded.isFocusable = true
            tvForwarded.isClickable = true
            tvForwarded.setOnClickListener {
                onForwardHeaderClick?.invoke(message)
            }
            bindInlineControlFocus(tvForwarded, message, visible = true)
        } else {
            tvForwarded.text = context.getString(R.string.ui_messageadapter_forwarded_from, message.forwardedFrom)
            tvForwarded.contentDescription = null
            tvForwarded.background = null
            tvForwarded.setPadding(0, 0, 0, 0)
            tvForwarded.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextSecondary))
            tvForwarded.setTypeface(null, Typeface.ITALIC)
            tvForwarded.setOnClickListener(null)
            tvForwarded.isFocusable = false
            tvForwarded.isClickable = false
            bindInlineControlFocus(tvForwarded, message, visible = false)
        }
    }

    private fun bindTranscribeButton(
        btnTranscribe: TextView?,
        tvTranscript: TextView?,
        message: MessageModel,
    ) {
        if (message.mediaType == MediaType.VOICE) {
            btnTranscribe?.visibility = View.VISIBLE
            btnTranscribe?.isFocusable = true
            btnTranscribe?.isFocusableInTouchMode = true
            btnTranscribe?.isClickable = true
            btnTranscribe?.setOnClickListener {
                onTranscribeClick?.invoke(message)
            }
            bindInlineControlFocus(btnTranscribe, message, visible = true)
            if (message.transcript.isNotBlank()) {
                tvTranscript?.visibility = View.VISIBLE
                tvTranscript?.let { it.text = it.context.getString(R.string.ui_messageadapter_text, message.transcript) }
            } else {
                tvTranscript?.visibility = View.GONE
            }
        } else {
            btnTranscribe?.visibility = View.GONE
            btnTranscribe?.setOnClickListener(null)
            btnTranscribe?.isFocusable = false
            btnTranscribe?.isFocusableInTouchMode = false
            btnTranscribe?.isClickable = false
            bindInlineControlFocus(btnTranscribe, message, visible = false)
            tvTranscript?.visibility = View.GONE
        }
    }

    inner class MessageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val rootLayout: LinearLayout = itemView.findViewById(R.id.layout_message_root)
        private val tvDateDivider: TextView? = itemView.findViewById(R.id.tv_date_divider)
        private val layoutUnreadDivider: LinearLayout? = itemView.findViewById(R.id.layout_unread_divider)
        private val tvUnreadDivider: TextView? = itemView.findViewById(R.id.tv_unread_divider)
        private val bubbleLayout: LinearLayout = itemView.findViewById(R.id.layout_bubble)
        private val tvSender: TextView = itemView.findViewById(R.id.tv_sender_name)
        private val tvForwarded: TextView? = itemView.findViewById(R.id.tv_forwarded_header)
        private val tvReplyQuote: TextView? = itemView.findViewById(R.id.tv_reply_quote)
        private val tvMedia: TextView = itemView.findViewById(R.id.tv_media_indicator)
        private val layoutVoiceRouteStatus: LinearLayout? = itemView.findViewById(R.id.layout_voice_route_status)
        private val tvVoiceRouteBadge: TextView? = itemView.findViewById(R.id.tv_voice_route_badge)
        private val tvVoiceRaiseCue: TextView? = itemView.findViewById(R.id.tv_voice_raise_cue)
        private val ivPhoto: ImageView = itemView.findViewById(R.id.iv_message_photo)
        private val tvStarBadge: TextView? = itemView.findViewById(R.id.tv_star_badge)
        private val layoutDownloadProgress: LinearLayout? = itemView.findViewById(R.id.layout_download_progress)
        private val pbDownload: ProgressBar? = itemView.findViewById(R.id.pb_download_progress)
        private val tvDownloadProgress: TextView? = itemView.findViewById(R.id.tv_download_progress)
        private val tvText: TextView = itemView.findViewById(R.id.tv_message_text)
        private val btnTranscribe: TextView? = itemView.findViewById(R.id.btn_transcribe)
        private val tvTranscript: TextView? = itemView.findViewById(R.id.tv_transcript)
        private val tvReactions: TextView? = itemView.findViewById(R.id.tv_reactions)
        private val tvTranslationFooter: TextView? = itemView.findViewById(R.id.tv_translation_footer)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_message_time)
        private val tvStatus: TextView = itemView.findViewById(R.id.tv_read_status)

        private val reactionDisposables = mutableListOf<Disposable>()
        private var boundMessage: MessageModel? = null

        init {
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundMessage?.let { onMessageFocused?.invoke(it) }
                }
            }

            itemView.setOnClickListener {
                boundMessage?.let { onMessageAction?.invoke(it) }
            }
        }

        fun updateBoundMessage(message: MessageModel) {
            boundMessage = message
        }

        fun clearBoundMessage() {
            boundMessage = null
        }

        fun clearReactionDisposables() {
            reactionDisposables.forEach { it.dispose() }
            reactionDisposables.clear()
        }

        // Voice/audio row state text lives at file level (detekt
        // LargeClass: this holder crossed 600 lines in slice 250);
        // this wrapper only binds the adapter's playback fields.
        // Shared by [bindPlaybackState] and [bind] so the payload
        // rebind and the full bind can never drift apart.
        private fun playbackStateText(message: MessageModel): String =
            playbackStateText(
                message,
                playingMessageId,
                pausedMessageId,
                currentSpeed,
                playbackProgressById[message.id],
            )

        fun bindPlaybackState(message: MessageModel) {
            if (message.mediaType in setOf(MediaType.VOICE, MediaType.AUDIO)) {
                tvMedia.visibility = View.VISIBLE
                val icon = playbackStateText(message)
                tvMedia.text =
                    if (message.mediaType == MediaType.AUDIO && message.mediaCaption.isNotBlank()) {
                        val translatedCaption = translationResolver?.invoke(message)?.first
                        mediaTextWithCaption("🎵 [Audio] ", message, " $icon", translatedCaption)
                    } else if (message.mediaType == MediaType.AUDIO) {
                        "🎵 [Audio] $icon"
                    } else {
                        val listened = TimestampedMediaLabel.voiceListenedSuffix(message.voiceNoteListened).resolve(itemView.context)
                        "🎤 [Voice Message] $icon$listened"
                    }
                bindVoiceRouteStatusViews(
                    container = layoutVoiceRouteStatus,
                    badgeView = tvVoiceRouteBadge,
                    cueView = tvVoiceRaiseCue,
                    isActive = playingMessageId == message.id || pausedMessageId == message.id,
                    outputRoute = currentOutputRoute,
                )
            } else {
                layoutVoiceRouteStatus?.visibility = View.GONE
            }
        }

        fun bindTranslationState(message: MessageModel) {
            val resolved = translationResolver?.invoke(message)
            val isViewOnceHidden = message.isViewOnce && !message.isExpiredMedia
            val isSpoilerHidden = !isViewOnceHidden && isUnrevealedMediaSpoiler(message, isMediaSpoilerRevealed(message.id))
            bindTranslatedMediaCaption(
                tvMedia = tvMedia,
                message = message,
                translatedCaption = resolved?.first,
                playbackIcon = if (message.mediaType == MediaType.AUDIO) playbackStateText(message) else "",
                isSpoilerHidden = isSpoilerHidden,
            )
            bindTextBodyWithTranslation(tvText, message, resolved?.first, REDUNDANT_MEDIA_TAGS, appendFactCheck = true)
            bindTranslationFooterView(tvTranslationFooter, resolved?.second)
        }

        /**
         * Download progress row (1.0.6c): visible only while the row's file is
         * downloading (progress entry present, file not yet local). Never
         * focusable — status, not an action. The payload path calls this alone
         * so a progress tick never disturbs D-pad focus.
         */
        fun bindDownloadProgress(
            message: MessageModel,
            progress: DownloadProgress?,
        ) {
            bindDownloadProgressRow(message, progress, layoutDownloadProgress, pbDownload, tvDownloadProgress)
        }

        fun clearDownloadProgress() {
            layoutDownloadProgress?.visibility = View.GONE
        }

        fun bindDivider(dividerLabel: String?) {
            if (dividerLabel != null) {
                tvDateDivider?.text = dividerLabel
                tvDateDivider?.contentDescription = dividerLabel
                tvDateDivider?.visibility = View.VISIBLE
            } else {
                tvDateDivider?.text = null
                tvDateDivider?.contentDescription = null
                tvDateDivider?.visibility = View.GONE
            }
        }

        fun bindUnreadDivider(unreadLabel: String?) {
            if (unreadLabel != null) {
                tvUnreadDivider?.text = unreadLabel
                tvUnreadDivider?.contentDescription = unreadLabel
                tvUnreadDivider?.visibility = View.VISIBLE
                layoutUnreadDivider?.visibility = View.VISIBLE
            } else {
                tvUnreadDivider?.text = null
                tvUnreadDivider?.contentDescription = null
                tvUnreadDivider?.visibility = View.GONE
                layoutUnreadDivider?.visibility = View.GONE
            }
        }

        fun bind(message: MessageModel) {
            clearReactionDisposables()
            val context = itemView.context

            if (message.isOutbound) {
                rootLayout.gravity = Gravity.END
                bubbleLayout.background = ContextCompat.getDrawable(context, R.drawable.bg_outbound_bubble)
                tvSender.visibility = View.GONE
                tvStatus.visibility = View.VISIBLE
                tvStatus.text =
                    when (message.status) {
                        MessageStatus.SENDING -> " ⏱"
                        MessageStatus.SENT -> " ✓"
                        MessageStatus.READ -> " ✓✓"
                        MessageStatus.FAILED -> " ⚠"
                    }
            } else {
                rootLayout.gravity = Gravity.START
                bubbleLayout.background = ContextCompat.getDrawable(context, R.drawable.bg_inbound_bubble)
                tvSender.visibility =
                    if (message.senderName.isNotBlank() && message.senderName != "You") {
                        val tagSuffix =
                            SenderTagLabel.senderSuffix(
                                message.senderTag,
                                message.senderName,
                            )?.resolve(context).orEmpty()
                        tvSender.text = context.getString(R.string.ui_two_part_concat, message.senderName, tagSuffix)
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
                tvStatus.visibility = View.GONE
            }

            bindForwardedHeader(tvForwarded, message)

            if (message.replyToPreview.isNotBlank()) {
                tvReplyQuote?.visibility = View.VISIBLE
                val text = "↩ ${message.replyToPreview}"
                tvReplyQuote?.text = text
                tvReplyQuote?.contentDescription = "Quoted reply: ${message.replyToPreview}"
            } else if (message.replyToMessageId != 0L) {
                tvReplyQuote?.visibility = View.VISIBLE
                val text = "↩ Reply to #${message.replyToMessageId}"
                tvReplyQuote?.text = text
                tvReplyQuote?.contentDescription = "Quoted reply to message #${message.replyToMessageId}"
            } else {
                tvReplyQuote?.visibility = View.GONE
                tvReplyQuote?.contentDescription = null
            }

            if (message.replyToMessageId != 0L || !message.replyToPreview.isNullOrBlank()) {
                tvReplyQuote?.isFocusable = true
                tvReplyQuote?.isClickable = true
                tvReplyQuote?.setOnClickListener {
                    onQuoteClick?.invoke(message.replyToMessageId)
                }
                bindInlineControlFocus(tvReplyQuote, message, visible = true)
            } else {
                tvReplyQuote?.setOnClickListener(null)
                tvReplyQuote?.isFocusable = false
                tvReplyQuote?.isClickable = false
                bindInlineControlFocus(tvReplyQuote, message, visible = false)
            }

            val isViewOnceHidden = message.isViewOnce && !message.isExpiredMedia
            val isMediaSpoilerHidden = !isViewOnceHidden && isUnrevealedMediaSpoiler(message, isMediaSpoilerRevealed(message.id))

            // Media attachment preview
            if (message.mediaType !in setOf(MediaType.VOICE, MediaType.AUDIO)) {
                layoutVoiceRouteStatus?.visibility = View.GONE
            }
            when (message.mediaType) {
                MediaType.VOICE, MediaType.AUDIO -> {
                    tvMedia.visibility = View.VISIBLE
                    val isPlaying = (playingMessageId == message.id)
                    val isPaused = (pausedMessageId == message.id)
                    val speedStr = formatVoiceSpeedLabel(currentSpeed)
                    val icon = playbackStateText(message)
                    tvMedia.text =
                        if (isViewOnceHidden && message.mediaType == MediaType.VOICE) {
                            "🔒 [1x View-once voice] $icon"
                        } else if (message.mediaType == MediaType.AUDIO && message.mediaCaption.isNotBlank()) {
                            mediaTextWithCaption("🎵 [Audio] ", message, " $icon")
                        } else if (message.mediaType == MediaType.AUDIO) {
                            "🎵 [Audio] $icon"
                        } else {
                            val listened = TimestampedMediaLabel.voiceListenedSuffix(message.voiceNoteListened).resolve(context)
                            "🎤 [Voice Message] $icon$listened"
                        }
                    bindVoiceRouteStatusViews(
                        container = layoutVoiceRouteStatus,
                        badgeView = tvVoiceRouteBadge,
                        cueView = tvVoiceRaiseCue,
                        isActive = isPlaying || isPaused,
                        outputRoute = currentOutputRoute,
                    )

                    val stateDesc =
                        ContentDescriptionFormatter.getVoiceStateDescription(
                            context,
                            isPlaying,
                            speedStr,
                            message.durationSeconds,
                        )
                    ViewCompat.setStateDescription(tvMedia, stateDesc)
                    tvMedia.contentDescription =
                        ContentDescriptionFormatter.getVoiceMessageDescription(
                            context,
                            isPlaying,
                            message.durationSeconds,
                        )
                }
                MediaType.LOCATION -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.visibility = View.VISIBLE
                    val isVenue =
                        message.venueTitle.isNotBlank() || message.venueAddress.isNotBlank() ||
                            message.venueType.isNotBlank()
                    val viewed = message.liveLocationViewed && !isVenue
                    val locationLabel =
                        if (isVenue) {
                            VenuePolicy.rowLabel(
                                message.venueTitle,
                                message.venueAddress,
                                message.latitude,
                                message.longitude,
                                message.locationAccuracyMeters,
                                message.venueType,
                            ).resolve(context)
                        } else {
                            LiveLocationLabel.format(
                                message.latitude,
                                message.longitude,
                                message.livePeriodSeconds,
                                message.liveExpiresInSeconds,
                                message.locationAccuracyMeters,
                                message.liveHeadingDegrees,
                                message.liveProximityRadiusMeters,
                            ).resolve(context)
                        }
                    val viewedSuffix = LiveLocationViewedLabel.metaSuffix(viewed)?.resolve(context).orEmpty()
                    tvMedia.text = context.getString(R.string.ui_two_part_concat, locationLabel, viewedSuffix)
                    tvMedia.contentDescription = LiveLocationViewedLabel.contentDescription(viewed, locationLabel)?.resolve(context)
                }
                MediaType.PHOTO -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    tvMedia.text =
                        when {
                            isViewOnceHidden -> "🔒 [1x View-once photo • OK to View]"
                            isMediaSpoilerHidden -> formatSpoilerMediaLabel(message)
                            else -> "📷 [Photo • OK to Zoom]"
                        }
                }
                MediaType.DOCUMENT -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    val docKind = DocumentMediaPolicy.classify(message.mediaMimeType, message.mediaFilePath ?: message.text)
                    tvMedia.text =
                        if (message.mediaCaption.isNotBlank()) {
                            mediaTextWithCaption(
                                DocumentMediaPolicy.rowLabel(docKind) + " ",
                                message,
                            )
                        } else {
                            DocumentMediaPolicy.rowLabel(docKind)
                        }
                }
                MediaType.STICKER -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    tvMedia.text = StickerEffectDecorator.formatStickerHeader(message)
                }
                MediaType.VIDEO -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    val dur =
                        TimestampedMediaLabel.videoRowSuffix(
                            message.durationSeconds,
                            message.videoStartTimestampSeconds,
                            message.videoNoteViewed,
                            message.videoSupportsStreaming,
                            message.videoHasStickers,
                        ).resolve(context)
                    tvMedia.text =
                        when {
                            isViewOnceHidden -> "🔒 [1x View-once video$dur • OK to View]"
                            isMediaSpoilerHidden -> formatSpoilerMediaLabel(message)
                            message.mediaCaption.isNotBlank() -> mediaTextWithCaption("📹 [Video$dur] ", message)
                            else -> "📹 [Video$dur] ▶ Press OK to Play"
                        }
                }
                MediaType.ANIMATION -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    tvMedia.text =
                        when {
                            isMediaSpoilerHidden -> formatSpoilerMediaLabel(message)
                            message.mediaCaption.isNotBlank() -> mediaTextWithCaption("🎞️ [GIF] ", message)
                            else -> "🎞️ [GIF] ▶ Press OK to Play"
                        }
                }
                MediaType.POLL -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    val icon = if (message.pollIsQuiz) "💡" else "📊"
                    val actionLabel =
                        if (message.pollIsClosed) {
                            "Closed"
                        } else if (message.pollIsQuiz) {
                            "Press OK to Answer"
                        } else {
                            "Press OK to Vote"
                        }
                    val modeTag =
                        when {
                            message.pollIsQuiz -> "Quiz Mode"
                            message.pollAllowsMultipleAnswers -> "Multiple Choice"
                            message.pollIsAnonymous -> "Anonymous Poll"
                            else -> "Public Poll"
                        }
                    val membersOnlySuffix = PollMembersOnlyLabel.badgeSuffix(message.pollMembersOnly)?.resolve(context).orEmpty()
                    val restrictionSuffix = PollVoteRestrictionLabel.badgeSuffix(message.pollVoteRestriction)?.resolve(context).orEmpty()
                    val countrySuffix = PollCountryCodesLabel.badgeSuffix(message.pollCountryCodes)?.resolve(context).orEmpty()
                    val revotingSuffix = PollRevotingLabel.badgeSuffix(message.pollAllowsRevoting, message.pollIsClosed)?.resolve(context).orEmpty()
                    val votersSuffix = PollVotersVisibleLabel.badgeSuffix(message.pollCanGetVoters)?.resolve(context).orEmpty()
                    val resultsSuffix =
                        PollResultsHiddenLabel.badgeSuffix(message.pollResultsHidden)?.resolve(context).orEmpty()
                    val closeSuffix =
                        PollCloseDateLabel.badgeSuffix(
                            message.pollCloseDate,
                            message.pollIsClosed,
                        )?.resolve(context).orEmpty()
                    val badgeBody =
                        "$modeTag$membersOnlySuffix$countrySuffix$restrictionSuffix" +
                            "$revotingSuffix$votersSuffix$resultsSuffix$closeSuffix"
                    tvMedia.text = context.getString(R.string.ui_poll_badge, icon, badgeBody, actionLabel)
                }
                MediaType.CHECKLIST -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    tvMedia.text = ChecklistPolicy.formatBubbleBadge(message)
                }
                MediaType.PAID_MEDIA -> {
                    tvMedia.visibility = View.VISIBLE
                    val countTag = if (message.paidMediaCount > 1) " • ${message.paidMediaCount} items" else ""
                    if (message.isPaidMediaLocked) {
                        tvMedia.text = tvMedia.context.getString(R.string.ui_messageadapter_paid_media_stars_press_ok_to_unlock, message.starCount, countTag)
                    } else {
                        tvMedia.text =
                            if (message.mediaCaption.isNotBlank()) {
                                val prefix = if (message.paidMediaCount > 1) "🔓 [${message.paidMediaCount} items] " else "🔓 "
                                mediaTextWithCaption(prefix, message)
                            } else {
                                "🔓 [Unlocked Media$countTag • Press OK to View]"
                            }
                    }
                }
                MediaType.INVOICE -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    tvMedia.text =
                        InvoicePaymentPolicy.formatInvoiceBadge(
                            currency = message.invoiceCurrency,
                            totalAmount = message.invoiceTotalAmount,
                            isTest = message.invoiceIsTest,
                            isPaid = message.invoiceReceiptMessageId != 0L,
                            needShippingAddress = message.invoiceNeedShippingAddress,
                        )
                }
                MediaType.PAYMENT_RECEIPT -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.VISIBLE
                    tvMedia.text =
                        InvoicePaymentPolicy.formatReceiptBadge(
                            isRecurring = message.paymentReceiptIsRecurring,
                            isFirstRecurring = message.paymentReceiptIsFirstRecurring,
                        )
                }
                MediaType.NONE, MediaType.CONTACT, MediaType.PREMIUM_GIFT_CODE, MediaType.STAR_GIFT -> {
                    ViewCompat.setStateDescription(tvMedia, null)
                    tvMedia.contentDescription = null
                    tvMedia.visibility = View.GONE
                }
            }

            // Photo, Sticker, GIF, Paid Media, Invoice, and masked spoiler media display with accessibility contentDescription.
            // Unviewed view-once photos and videos never load thumbnail bitmaps through Coil.
            val isVisualMedia = !isViewOnceHidden && isVisualMediaSlot(message.mediaType, isMediaSpoilerHidden)
            if (isVisualMedia) {
                ivPhoto.contentDescription =
                    if (isMediaSpoilerHidden) {
                        spoilerMediaContentDescription(message.mediaType)
                    } else {
                        when (message.mediaType) {
                            MediaType.STICKER -> StickerEffectDecorator.formatStickerContentDescription(message)
                            MediaType.ANIMATION -> "GIF Animation"
                            MediaType.PAID_MEDIA -> {
                                val countDesc = if (message.paidMediaCount > 1) ", ${message.paidMediaCount} items" else ""
                                if (message.isPaidMediaLocked) {
                                    "Paid Media post, ${message.starCount} Stars$countDesc"
                                } else {
                                    "Unlocked Paid Media$countDesc"
                                }
                            }
                            MediaType.INVOICE -> "Product photo: ${message.invoiceTitle.ifBlank { "Invoice" }}"
                            else -> ContentDescriptionFormatter.getPhotoDescription(context, message.mediaCaption)
                        }
                    }
                val density = context.resources.displayMetrics.density
                val lp = ivPhoto.layoutParams
                if (message.mediaType == MediaType.STICKER) {
                    ivPhoto.scaleType = ImageView.ScaleType.FIT_CENTER
                    lp.width = (120 * density).toInt()
                    lp.height = (120 * density).toInt()
                } else {
                    ivPhoto.scaleType = ImageView.ScaleType.CENTER_CROP
                    lp.width = (160 * density).toInt()
                    lp.height = (120 * density).toInt()
                }
                ivPhoto.layoutParams = lp

                if (isMediaSpoilerHidden) {
                    ivPhoto.dispose()
                    ivPhoto.setImageResource(R.drawable.bg_inbound_bubble)
                    ivPhoto.visibility = View.VISIBLE
                } else if (!message.mediaFilePath.isNullOrEmpty()) {
                    ivPhoto.loadMediaFromFile(message.mediaFilePath, tvMedia)
                } else if (message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked) {
                    ivPhoto.dispose()
                    ivPhoto.setImageResource(R.drawable.bg_inbound_bubble)
                    ivPhoto.visibility = View.VISIBLE
                } else {
                    ivPhoto.dispose()
                    ivPhoto.setImageDrawable(null)
                    ivPhoto.visibility = View.GONE
                }

                if (message.mediaType == MediaType.PAID_MEDIA && message.isPaidMediaLocked) {
                    tvStarBadge?.visibility = View.VISIBLE
                    tvStarBadge?.let { it.text = it.context.getString(R.string.ui_messageadapter_stars, message.starCount) }
                } else if (message.mediaType == MediaType.INVOICE &&
                    message.invoiceReceiptMessageId == 0L &&
                    InvoicePaymentPolicy.isStarsCurrency(message.invoiceCurrency)
                ) {
                    tvStarBadge?.visibility = View.VISIBLE
                    tvStarBadge?.let { it.text = it.context.getString(R.string.ui_messageadapter_stars, message.invoiceTotalAmount) }
                } else {
                    tvStarBadge?.visibility = View.GONE
                }
            } else if (message.linkPreview?.hasPhoto == true) {
                // B2 step 3: link-preview photo in the same slot a
                // message photo uses. Until the download lands the
                // text card alone shows (no empty box, no spinner).
                val preview = message.linkPreview
                val density = context.resources.displayMetrics.density
                ivPhoto.scaleType = ImageView.ScaleType.CENTER_CROP
                val lp = ivPhoto.layoutParams
                lp.width = (160 * density).toInt()
                lp.height = (120 * density).toInt()
                ivPhoto.layoutParams = lp
                ivPhoto.contentDescription =
                    listOf("Link preview image", preview.title, preview.siteName)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString(": ")
                ivPhoto.loadMediaFromFile(preview.photoFilePath)
                tvStarBadge?.visibility = View.GONE
            } else {
                ivPhoto.dispose()
                ivPhoto.setImageDrawable(null)
                ivPhoto.visibility = View.GONE
                tvStarBadge?.visibility = View.GONE
            }

            val resolvedTranslation = translationResolver?.invoke(message)
            if (message.mediaType == MediaType.POLL && message.pollOptions.isNotEmpty()) {
                val pollBody =
                    buildString {
                        val headerPrefix = if (message.pollIsQuiz && !message.pollQuestion.startsWith("💡")) "💡 Quiz: " else ""
                        appendLine("$headerPrefix${message.pollQuestion.ifBlank { message.text }}")
                        listOfNotNull(PollDescriptionLabel.line(message.pollDescription), PollMediaLabel.line(message.pollMediaKind))
                            .forEach { appendLine(it.resolve(context)) }
                        message.pollOptions.forEachIndexed { idx, opt ->
                            val isCorrect =
                                message.pollIsQuiz &&
                                    PollOptionOrderPolicy.optionId(opt, idx) ==
                                    message.pollCorrectOptionIndex
                            val mark =
                                when {
                                    opt.isChosen && isCorrect -> "[✓ Correct]"
                                    opt.isChosen -> "[✓]"
                                    isCorrect && (opt.isChosen || message.pollOptions.any { it.isChosen } || message.pollIsClosed) -> "[Correct Answer]"
                                    else -> "[ ]"
                                }
                            appendLine(
                                "${idx + 1}. $mark ${opt.text} (${opt.votePercentage}% • ${opt.voterCount})" +
                                    PollOptionAddedLabel.lineSuffix(opt.additionDate).resolve(context) +
                                    PollRecentVotersLabel.lineSuffix(opt.recentVoterCount).resolve(context) +
                                    PollBeingChosenLabel.lineSuffix(opt.isBeingChosen).resolve(context) +
                                    PollOptionMediaLabel.lineSuffix(opt.mediaKind).resolve(context),
                            )
                        }
                        if (message.pollAllowsMultipleAnswers && !message.pollIsQuiz) appendLine("Multiple answers allowed")
                        if (message.pollIsQuiz && message.pollExplanation.isNotBlank()) {
                            appendLine("Explanation: ${message.pollExplanation}")
                        }
                        append("Total votes: ${message.pollTotalVoters}")
                    }
                tvText.text = pollBody
                tvText.visibility = View.VISIBLE
            } else if (message.mediaType == MediaType.CHECKLIST && message.checklistTasks.isNotEmpty()) {
                tvText.text = ChecklistPolicy.formatBubbleBody(message)
                tvText.visibility = View.VISIBLE
            } else {
                bindTextBodyWithTranslation(tvText, message, resolvedTranslation?.first, REDUNDANT_MEDIA_TAGS)
            }

            if (resolvedTranslation != null) {
                bindTranslatedMediaCaption(
                    tvMedia = tvMedia,
                    message = message,
                    translatedCaption = resolvedTranslation.first,
                    playbackIcon = if (message.mediaType == MediaType.AUDIO) playbackStateText(message) else "",
                    isSpoilerHidden = isMediaSpoilerHidden,
                )
            }
            bindTranslationFooterView(tvTranslationFooter, resolvedTranslation?.second)

            FactCheckLabel.bodyBlock(
                message.factCheckText,
                message.factCheckCountryCode,
            )?.resolve(context)?.let { block ->
                val existing = tvText.text?.toString().orEmpty()
                tvText.text =
                    if (existing.isBlank()) {
                        block
                    } else {
                        android.text.SpannableStringBuilder(tvText.text)
                            .append("\n\n")
                            .append(block)
                    }
                tvText.visibility = View.VISIBLE
            }

            bindTranscribeButton(btnTranscribe, tvTranscript, message)

            bindMessageReactions(tvReactions, message, reactionDisposables)
            if (message.reactions.isNotEmpty()) {
                bindInlineControlFocus(tvReactions, message, visible = true)
            } else {
                tvReactions?.text = null
                tvReactions?.tag = null
                tvReactions?.visibility = View.GONE
                tvReactions?.setOnClickListener(null)
                tvReactions?.isFocusable = false
                tvReactions?.isClickable = false
                tvReactions?.contentDescription = null
                bindInlineControlFocus(tvReactions, message, visible = false)
            }

            boundMessage = message
            tvTime.text = formatMessageMetaLine(context, message)
            tvTime.contentDescription =
                metaContentDescription(context, message)

            bindMessageStatusIndicator(tvStatus, message)

            AccessibilityActionManager.bindActions(itemView, message, messageAccessibilityActionListener)

            bindDownloadProgress(message, progressByFileId[message.mediaFileId])
        }

        fun clearImage() {
            clearReactionDisposables()
            tvReactions?.text = null
            tvReactions?.tag = null
            ivPhoto.dispose()
            ivPhoto.setImageDrawable(null)
        }
    }

    private fun bindMessageReactions(
        tvReactions: TextView?,
        message: MessageModel,
        reactionDisposables: MutableList<coil.request.Disposable>,
    ) {
        if (message.reactions.isEmpty() || tvReactions == null) return
        val context = tvReactions.context
        tvReactions.visibility = View.VISIBLE
        tvReactions.isFocusable = true
        tvReactions.isClickable = true
        tvReactions.contentDescription =
            StickerEffectDecorator.formatReactionsContentDescription(message.reactions)
        tvReactions.setOnClickListener {
            onReactionsClick?.invoke(message)
        }
        val ssb = SpannableStringBuilder()
        tvReactions.tag = ssb
        val density = context.resources.displayMetrics.density
        val targetSize = (16 * density).toInt().coerceAtLeast(1)

        message.reactions.forEachIndexed { idx, reaction ->
            if (idx > 0) ssb.append("  ")
            val chipStart = ssb.length
            if (reaction.isChosen) ssb.append("✓")
            val key = reaction.key

            if (key.startsWith("custom_emoji_")) {
                val sticker = TelegramManager.getCustomEmojiSticker(key)
                val fallbackSymbol = sticker?.emoji?.ifBlank { "✨" } ?: "✨"
                val startPos = ssb.length
                ssb.append(fallbackSymbol)
                enqueueCustomEmojiReactionSpan(
                    tvReactions = tvReactions,
                    ssb = ssb,
                    key = key,
                    startPos = startPos,
                    endPos = ssb.length,
                    targetSize = targetSize,
                    reactionDisposables = reactionDisposables,
                )
            } else {
                ssb.append(ReactionMapper.displaySymbol(key) ?: key)
            }
            ssb.append(" ")
            ssb.append(com.teleflip.app.model.ViewCountLabel.compact(reaction.totalCount.coerceAtLeast(1)))
            if (key == ReactionMapper.PAID_KEY) {
                ssb.setSpan(
                    android.text.style.ForegroundColorSpan(
                        ThemeApplier.resolveColor(context, R.attr.tfFocusGold),
                    ),
                    chipStart,
                    ssb.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            if (reaction.isChosen) {
                ssb.setSpan(
                    android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    chipStart,
                    ssb.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        tvReactions.text = ssb
    }

    private fun enqueueCustomEmojiReactionSpan(
        tvReactions: TextView,
        ssb: SpannableStringBuilder,
        key: String,
        startPos: Int,
        endPos: Int,
        targetSize: Int,
        reactionDisposables: MutableList<coil.request.Disposable>,
    ) {
        val context = tvReactions.context
        val filePath = customEmojiResolver?.invoke(key) ?: TelegramManager.getCustomEmojiFilePath(key)
        if (filePath.isNullOrBlank()) return
        val memoryCache = context.imageLoader.memoryCache
        val cacheKey = MemoryCache.Key("custom_emoji_reaction:$filePath:${targetSize}x$targetSize")
        val cachedBitmap = memoryCache?.get(cacheKey)?.bitmap
        if (cachedBitmap != null && cachedBitmap.width <= targetSize && cachedBitmap.height <= targetSize) {
            applyReactionImageSpan(context, ssb, cachedBitmap, startPos, endPos, targetSize)
            return
        }
        val request =
            ImageRequest.Builder(context)
                .data(File(filePath))
                // 16dp slot: cap the decode instead
                // of full sticker size per bind
                // (perf round 2, Dec 12 2026).
                .size(targetSize, targetSize)
                .scale(Scale.FIT)
                .allowHardware(false)
                .setParameter(TgsDecoder.PARAM_STATIC_FRAME, true)
                .listener(
                    onError = { _, _ ->
                        com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(filePath)
                    },
                )
                .target(
                    onSuccess = { drawable ->
                        if (tvReactions.tag !== ssb) return@target
                        val bitmap = resolveBoundedReactionBitmap(drawable, targetSize, memoryCache, cacheKey)
                        if (applyReactionImageSpan(context, ssb, bitmap, startPos, endPos, targetSize)) {
                            tvReactions.text = ssb
                        }
                    },
                )
                .build()
        reactionDisposables.add(context.imageLoader.enqueue(request))
    }

    private fun resolveBoundedReactionBitmap(
        drawable: Drawable,
        targetSize: Int,
        memoryCache: MemoryCache?,
        cacheKey: MemoryCache.Key,
    ): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val raw = drawable.bitmap
            if (raw.width <= targetSize && raw.height <= targetSize) {
                return raw
            }
        }
        memoryCache?.get(cacheKey)?.bitmap?.let { cached ->
            if (cached.width <= targetSize && cached.height <= targetSize) {
                return cached
            }
        }
        val (w, h) = boundedReactionDimensions(drawable.intrinsicWidth, drawable.intrinsicHeight, targetSize)
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bm)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        memoryCache?.set(cacheKey, MemoryCache.Value(bm))
        return bm
    }

    private fun boundedReactionDimensions(
        intrinsicWidth: Int,
        intrinsicHeight: Int,
        targetSize: Int,
    ): Pair<Int, Int> {
        if (intrinsicWidth <= 0 || intrinsicHeight <= 0) {
            return targetSize to targetSize
        }
        val scale =
            minOf(
                targetSize.toFloat() / intrinsicWidth,
                targetSize.toFloat() / intrinsicHeight,
                1f,
            )
        val w = (intrinsicWidth * scale).toInt().coerceIn(1, targetSize)
        val h = (intrinsicHeight * scale).toInt().coerceIn(1, targetSize)
        return w to h
    }

    private fun applyReactionImageSpan(
        context: Context,
        ssb: SpannableStringBuilder,
        bitmap: Bitmap,
        startPos: Int,
        endPos: Int,
        targetSize: Int,
    ): Boolean {
        if (startPos >= ssb.length || endPos > ssb.length) return false
        val bitmapDrawable =
            BitmapDrawable(context.resources, bitmap).apply {
                setBounds(0, 0, targetSize, targetSize)
            }
        val imageSpan = ImageSpan(bitmapDrawable, ImageSpan.ALIGN_BOTTOM)
        ssb.setSpan(imageSpan, startPos, endPos, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        return true
    }
}

private fun isSpoilerMediaType(mediaType: MediaType): Boolean {
    return mediaType == MediaType.PHOTO || mediaType == MediaType.VIDEO || mediaType == MediaType.ANIMATION
}

private fun isUnrevealedMediaSpoiler(
    message: MessageModel,
    isRevealed: Boolean,
): Boolean = message.hasSpoiler && isSpoilerMediaType(message.mediaType) && !isRevealed

private fun isVisualMediaSlot(
    mediaType: MediaType,
    isMediaSpoilerHidden: Boolean,
): Boolean =
    when (mediaType) {
        MediaType.PHOTO,
        MediaType.STICKER,
        MediaType.ANIMATION,
        MediaType.PAID_MEDIA,
        MediaType.INVOICE,
        -> true
        MediaType.VIDEO -> isMediaSpoilerHidden
        else -> false
    }

private fun formatSpoilerMediaLabel(message: MessageModel): String =
    when (message.mediaType) {
        MediaType.PHOTO -> "🙈 [Spoiler Photo • Press OK to Reveal]"
        MediaType.VIDEO -> {
            val dur = if (message.durationSeconds > 0) " (${message.durationSeconds}s)" else ""
            "🙈 [Spoiler Video$dur • Press OK to Reveal]"
        }
        MediaType.ANIMATION -> "🙈 [Spoiler GIF • Press OK to Reveal]"
        else -> "🙈 [Spoiler Media • Press OK to Reveal]"
    }

private fun spoilerMediaContentDescription(mediaType: MediaType): String =
    when (mediaType) {
        MediaType.PHOTO -> "Spoiler photo, press OK to reveal"
        MediaType.VIDEO -> "Spoiler video, press OK to reveal"
        MediaType.ANIMATION -> "Spoiler GIF, press OK to reveal"
        else -> "Spoiler media, press OK to reveal"
    }

private fun bindDownloadProgressRow(
    message: MessageModel,
    progress: DownloadProgress?,
    layoutDownloadProgress: LinearLayout?,
    pbDownload: ProgressBar?,
    tvDownloadProgress: TextView?,
) {
    val row = layoutDownloadProgress ?: return
    if (progress == null || message.mediaFileId <= 0 || message.mediaFilePath != null) {
        row.visibility = View.GONE
        return
    }
    if (!progress.isActive && !progress.isFailed) {
        row.visibility = View.GONE
        return
    }
    row.visibility = View.VISIBLE
    val context = row.context
    if (progress.isFailed) {
        pbDownload?.visibility = View.GONE
        val reason = progress.errorMessage?.trim().orEmpty()
        tvDownloadProgress?.text =
            if (reason.isNotEmpty()) {
                context.getString(R.string.download_failed_with_reason, reason)
            } else {
                context.getString(R.string.download_failed_label)
            }
        row.contentDescription =
            if (reason.isNotEmpty()) {
                context.getString(R.string.download_failed_description_with_reason, reason)
            } else {
                context.getString(R.string.download_failed_description)
            }
        return
    }
    pbDownload?.visibility = View.VISIBLE
    val downloaded = DownloadProgressFormatter.formatBytes(progress.downloadedBytes)
    if (progress.totalBytes > 0) {
        val percent = DownloadProgressFormatter.percentOf(progress.downloadedBytes, progress.totalBytes)
        val total = DownloadProgressFormatter.formatBytes(progress.totalBytes)
        pbDownload?.isIndeterminate = false
        pbDownload?.max = 100
        pbDownload?.progress = percent
        tvDownloadProgress?.text = context.getString(R.string.download_progress_label, downloaded, total, percent)
        row.contentDescription = context.getString(R.string.download_progress_description, percent, downloaded, total)
    } else {
        pbDownload?.isIndeterminate = true
        tvDownloadProgress?.text = context.getString(R.string.download_progress_unknown_total, downloaded)
        row.contentDescription = context.getString(R.string.download_progress_unknown_description, downloaded)
    }
}

/**
 * Media-row text with a formatted caption: plain prefix + the caption
 * with its entities applied (links underlined) + plain suffix. Only
 * call when the caption is non-blank; the plain-text branches stay
 * byte-identical to before.
 */
private fun mediaTextWithCaption(
    prefix: String,
    message: MessageModel,
    suffix: String = "",
    translatedCaption: String? = null,
): CharSequence =
    SpannableStringBuilder()
        .append(prefix)
        .append(translatedCaption ?: MessageTextFormatter.formatCaption(message))
        .append(suffix)

private fun isRedundantMediaBody(
    message: MessageModel,
    redundantMediaTags: Set<String>,
): Boolean {
    if (message.mediaType == MediaType.NONE) return false
    val trimmed = message.text.trim()
    return trimmed in redundantMediaTags ||
        (message.mediaType == MediaType.STICKER && trimmed.startsWith("🎨 [Sticker")) ||
        (message.mediaType == MediaType.DOCUMENT && trimmed == "📄 ${message.mediaCaption}".trim())
}

private fun composeBodyWithLinkPreview(
    body: CharSequence,
    message: MessageModel,
): CharSequence {
    val previewBlock = message.linkPreview?.blockText().orEmpty()
    return when {
        previewBlock.isEmpty() -> body
        body.isEmpty() -> previewBlock
        message.linkPreview?.showAboveText == true ->
            SpannableStringBuilder(previewBlock).append("\n\n").append(body)
        else ->
            SpannableStringBuilder(body).append("\n\n").append(previewBlock)
    }
}

private fun appendFactCheckToView(
    tvText: TextView,
    message: MessageModel,
) {
    val block = FactCheckLabel.bodyBlock(message.factCheckText, message.factCheckCountryCode)?.resolve(tvText.context) ?: return
    val existing = tvText.text?.toString().orEmpty()
    tvText.text =
        if (existing.isBlank()) {
            block
        } else {
            SpannableStringBuilder(tvText.text).append("\n\n").append(block)
        }
    tvText.visibility = View.VISIBLE
}

private fun bindTextBodyWithTranslation(
    tvText: TextView,
    message: MessageModel,
    translatedText: String?,
    redundantMediaTags: Set<String>,
    appendFactCheck: Boolean = false,
) {
    val isPollOrChecklist =
        (message.mediaType == MediaType.POLL && message.pollOptions.isNotEmpty()) ||
            (message.mediaType == MediaType.CHECKLIST && message.checklistTasks.isNotEmpty())
    if (isPollOrChecklist) return
    if (isRedundantMediaBody(message, redundantMediaTags)) {
        tvText.text = ""
        tvText.visibility = View.GONE
    } else {
        val body: CharSequence = translatedText?.takeIf { it.isNotBlank() } ?: MessageTextFormatter.format(message)
        val composed = composeBodyWithLinkPreview(body, message)
        tvText.text = composed
        tvText.visibility = if (composed.isNotBlank()) View.VISIBLE else View.GONE
    }
    if (appendFactCheck) {
        appendFactCheckToView(tvText, message)
    }
}

private fun bindTranslatedMediaCaption(
    tvMedia: TextView,
    message: MessageModel,
    translatedCaption: String?,
    playbackIcon: String,
    isSpoilerHidden: Boolean,
) {
    if (message.mediaCaption.isBlank()) return
    val updated =
        formatMediaCaptionLine(message, translatedCaption, playbackIcon, isSpoilerHidden) ?: return
    tvMedia.text = updated
}

private fun formatMediaCaptionLine(
    message: MessageModel,
    translatedCaption: String?,
    playbackIcon: String,
    isSpoilerHidden: Boolean,
): CharSequence? =
    when (message.mediaType) {
        MediaType.AUDIO ->
            mediaTextWithCaption("🎵 [Audio] ", message, " $playbackIcon", translatedCaption)
        MediaType.DOCUMENT -> {
            val docKind = DocumentMediaPolicy.classify(message.mediaMimeType, message.mediaFilePath ?: message.text)
            mediaTextWithCaption(DocumentMediaPolicy.rowLabel(docKind) + " ", message, translatedCaption = translatedCaption)
        }
        MediaType.VIDEO ->
            if (!message.isViewOnce && !isSpoilerHidden) {
                val dur = if (message.durationSeconds > 0) " (${message.durationSeconds}s)" else ""
                mediaTextWithCaption("📹 [Video$dur] ", message, translatedCaption = translatedCaption)
            } else {
                null
            }
        MediaType.ANIMATION ->
            if (!isSpoilerHidden) mediaTextWithCaption("🎞️ [GIF] ", message, translatedCaption = translatedCaption) else null
        MediaType.PAID_MEDIA ->
            if (!message.isPaidMediaLocked) {
                val prefix = if (message.paidMediaCount > 1) "🔓 [${message.paidMediaCount} items] " else "🔓 "
                mediaTextWithCaption(prefix, message, translatedCaption = translatedCaption)
            } else {
                null
            }
        else -> null
    }

private fun bindTranslationFooterView(
    tvFooter: TextView?,
    languageCode: String?,
) {
    if (tvFooter == null) return
    if (!languageCode.isNullOrBlank()) {
        tvFooter.text = TranslationLanguagePolicy.messageFooterLabel(languageCode)
        tvFooter.visibility = View.VISIBLE
    } else {
        tvFooter.visibility = View.GONE
    }
}

/**
 * The voice/audio row's elapsed/total suffix (phase110 step 2):
 * " 1:23 / 4:56" while the row is playing or paused and a position
 * is stored. Unknown total (<= 0) shows no position — a
 * "1:23 / 0:00" readout would be worse than none.
 */
private fun playbackPositionSuffix(
    message: MessageModel,
    playingMessageId: Long?,
    pausedMessageId: Long?,
    progress: Pair<Int, Int>?,
): String {
    val isActive = playingMessageId == message.id || pausedMessageId == message.id
    if (!isActive) return ""
    if (progress == null || progress.second <= 0) return ""
    return " ${formatElapsedTotal(progress.first, progress.second)}"
}

/**
 * Voice/audio row state text (phase110 step 2): state + speed, with
 * elapsed/total while a position is stored — "⏸ Playing 1:23 /
 * 4:56 (1.5x)".
 */
internal fun formatVoiceSpeedLabel(speed: Float): String {
    return if (speed == 1.25f) {
        String.format(Locale.US, "%.2fx", speed)
    } else {
        String.format(Locale.US, "%.1fx", speed)
    }
}

private fun playbackStateText(
    message: MessageModel,
    playingMessageId: Long?,
    pausedMessageId: Long?,
    currentSpeed: Float,
    progress: Pair<Int, Int>?,
): String {
    val isPlaying = (playingMessageId == message.id)
    val isPaused = (pausedMessageId == message.id)
    val speedStr = formatVoiceSpeedLabel(currentSpeed)
    val position = playbackPositionSuffix(message, playingMessageId, pausedMessageId, progress)
    return when {
        isPlaying -> "⏸ Playing$position ($speedStr)"
        isPaused -> "⏸ Paused$position ($speedStr)"
        else -> "▶ Play (${message.durationSeconds}s)"
    }
}

private fun bindMessageStatusIndicator(
    tvStatus: TextView,
    message: MessageModel,
) {
    if (!message.isOutbound) {
        tvStatus.visibility = View.GONE
        return
    }
    val context = tvStatus.context
    tvStatus.visibility = View.VISIBLE
    when (message.status) {
        MessageStatus.SENDING -> {
            tvStatus.text = " 🕒"
            tvStatus.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextSecondary))
        }
        MessageStatus.SENT -> {
            tvStatus.text = " ✓"
            tvStatus.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextSecondary))
        }
        MessageStatus.READ -> {
            tvStatus.text = " ✓✓"
            tvStatus.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfFocus))
        }
        MessageStatus.FAILED -> {
            tvStatus.text = " ⚠️"
            tvStatus.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextError))
        }
    }
}

private fun bindVoiceRouteStatusViews(
    container: LinearLayout?,
    badgeView: TextView?,
    cueView: TextView?,
    isActive: Boolean,
    outputRoute: VoiceOutputRoute,
) {
    if (container == null) return
    if (!isActive) {
        container.visibility = View.GONE
        return
    }
    val context = container.context
    val isEarpiece = outputRoute == VoiceOutputRoute.EARPIECE
    val routeRes = if (isEarpiece) R.string.voice_route_earpiece else R.string.voice_route_speaker
    badgeView?.text = context.getString(routeRes)
    val cueRes =
        resolveVoiceRaiseCueRes(
            raiseEnabled = RaiseToListenPolicy.isEnabled(context),
            shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context),
            isEarpiece = isEarpiece,
        )
    cueView?.text = context.getString(cueRes)
    container.visibility = View.VISIBLE
}

private fun resolveVoiceRaiseCueRes(
    raiseEnabled: Boolean,
    shortcutsEnabled: Boolean,
    isEarpiece: Boolean,
): Int {
    if (!shortcutsEnabled) {
        return if (raiseEnabled) R.string.voice_raise_to_ear_auto_only else R.string.voice_raise_to_ear_off_only
    }
    return when {
        raiseEnabled && isEarpiece -> R.string.voice_raise_to_ear_auto_for_speaker
        raiseEnabled -> R.string.voice_raise_to_ear_auto_for_earpiece
        isEarpiece -> R.string.voice_raise_to_ear_off_for_speaker
        else -> R.string.voice_raise_to_ear_off_for_earpiece
    }
}

internal class DateContextCache(
    private val nowMillisProvider: () -> Long = System::currentTimeMillis,
    private val zoneProvider: () -> ZoneId = ZoneId::systemDefault,
    private val localeProvider: () -> Locale = Locale::getDefault,
) {
    internal class Snapshot(
        val today: LocalDate,
        val zone: ZoneId,
        val locale: Locale,
    ) {
        fun matches(
            otherZone: ZoneId,
            otherLocale: Locale,
        ): Boolean = zone == otherZone && locale == otherLocale
    }

    private var cachedSnapshot: Snapshot? = null
    private var cachedDayStartMillis: Long = Long.MIN_VALUE
    private var cachedNextDayStartMillis: Long = Long.MIN_VALUE

    fun current(): Snapshot {
        val nowMillis = nowMillisProvider()
        val currentZone = zoneProvider()
        val currentLocale = localeProvider()
        val existing = cachedSnapshot
        val sameDay = nowMillis in cachedDayStartMillis until cachedNextDayStartMillis
        if (existing != null && sameDay && existing.matches(currentZone, currentLocale)) {
            return existing
        }
        val today = Instant.ofEpochMilli(nowMillis).atZone(currentZone).toLocalDate()
        cachedDayStartMillis = today.atStartOfDay(currentZone).toInstant().toEpochMilli()
        cachedNextDayStartMillis = today.plusDays(1).atStartOfDay(currentZone).toInstant().toEpochMilli()
        return Snapshot(today, currentZone, currentLocale).also { cachedSnapshot = it }
    }
}

internal fun messageMetaPrefix(
    context: Context,
    message: MessageModel,
): String {
    val effectPrefix = MessageEffectLabel.metaPrefix(message.effectId, message.effectEmoji)?.resolve(context)
    val hasTimingOrEffect = message.isViewOnce || message.selfDestructSeconds > 0 || effectPrefix != null
    val hasBadge = message.isPinned || message.isEdited
    if (!hasTimingOrEffect && !hasBadge) return ""
    return buildString {
        if (message.isViewOnce) append("1x ")
        if (message.selfDestructSeconds > 0) append("⏱️${message.selfDestructSeconds}s ")
        if (effectPrefix != null) append(effectPrefix)
        if (message.isPinned) append("📌 ")
        if (message.isEdited) append("edited ")
    }
}

internal fun formatMessageMetaLine(
    context: Context,
    message: MessageModel,
): String {
    val metaPrefix = messageMetaPrefix(context, message)
    val suffixes = metaLineSuffixes(context, message)
    return if (metaPrefix.isEmpty() && suffixes.isEmpty()) {
        message.time
    } else {
        "$metaPrefix${message.time}$suffixes"
    }
}

internal fun StringBuilder.appendIfNotNull(
    context: Context,
    value: UiText?,
) {
    if (value != null) append(value.resolve(context))
}

internal fun StringBuilder.appendCommaSeparated(
    context: Context,
    value: UiText?,
) {
    if (value != null) {
        if (isNotEmpty()) append(", ")
        append(value.resolve(context))
    }
}

/**
 * Meta-line suffixes after the time (counts, signature,
 * paid/boost/via-bot/mention/poll/restriction/imported),
 * assembled at file level so MessageViewHolder stays
 * under detekt's LargeClass limit.
 */
internal fun metaLineSuffixes(
    context: Context,
    message: MessageModel,
): String {
    val sb = StringBuilder()
    sb.appendIfNotNull(context, ViewCountLabel.metaSuffix(message.viewCount, message.forwardCount, message.replyCount))
    sb.appendIfNotNull(context, AuthorSignatureLabel.metaSuffix(message.authorSignature, message.senderName))
    sb.appendIfNotNull(context, PaidMessageLabel.metaSuffix(message.paidMessageStarCount))
    sb.appendIfNotNull(context, SenderBoostLabel.metaSuffix(message.senderBoostCount))
    sb.appendIfNotNull(context, ViaBotLabel.metaSuffix(message.viaBotUsername))
    sb.appendIfNotNull(context, BooleanMetadataLabel.UNREAD_MENTION.metaSuffix(message.containsUnreadMention))
    sb.appendIfNotNull(context, BooleanMetadataLabel.UNREAD_POLL_VOTES.metaSuffix(message.containsUnreadPollVotes))
    sb.appendIfNotNull(context, RestrictionLabel.metaSuffix(message.hasSensitiveContent, message.restrictionReason))
    sb.appendIfNotNull(context, ImportedMessageLabel.metaSuffix(message.importedSenderName, message.importedDateSeconds))
    sb.appendIfNotNull(context, TimestampedMediaLabel.metaSuffix(message.hasTimestampedMedia))
    sb.appendIfNotNull(context, UnreadReactionsLabel.metaSuffix(message.unreadReactionCount))
    sb.appendIfNotNull(context, AutoDeleteLabel.metaSuffix(message.autoDeleteInSeconds))
    sb.appendIfNotNull(context, BusinessBotLabel.metaSuffix(message.senderBusinessBotUserId))
    sb.appendIfNotNull(context, BooleanMetadataLabel.OFFLINE_MESSAGE.metaSuffix(message.isFromOffline))
    sb.appendIfNotNull(context, BooleanMetadataLabel.CHANNEL_POST.metaSuffix(message.isChannelPost))
    sb.appendIfNotNull(context, ProtectedContentLabel.metaSuffix(message.canBeSaved))
    sb.appendIfNotNull(context, MediaAlbumLabel.metaSuffix(message.mediaAlbumId))
    sb.appendIfNotNull(context, BooleanMetadataLabel.GUEST_BOT.metaSuffix(message.hasGuestBotCaller))
    sb.appendIfNotNull(
        context,
        PaidSuggestedPostLabel.metaSuffix(
            message.isPaidStarSuggestedPost,
            message.isPaidGramSuggestedPost,
        ),
    )
    sb.appendIfNotNull(
        context,
        SuggestedPostLabel.metaSuffix(
            message.suggestedPostState,
            message.suggestedPostStarCount,
            message.suggestedPostGramCentCount,
        ),
    )
    sb.appendIfNotNull(context, MessageSummaryLabel.metaSuffix(message.summaryLanguageCode))
    sb.appendIfNotNull(context, SelfDestructLabel.metaSuffix(message.selfDestructInSeconds))
    sb.appendIfNotNull(context, BooleanMetadataLabel.EPHEMERAL.metaSuffix(message.isEphemeral))
    return if (sb.isEmpty()) "" else sb.toString()
}

/** Spoken form of the meta line; see [metaLineSuffixes]. */
internal fun metaContentDescription(
    context: Context,
    message: MessageModel,
): String? {
    val sb = StringBuilder()
    sb.appendCommaSeparated(
        context,
        MessageEffectLabel.contentDescription(
            message.effectId,
            message.effectEmoji,
            message.effectIsPremium,
        ),
    )
    sb.appendCommaSeparated(
        context,
        ViewCountLabel.contentDescription(
            message.viewCount,
            message.forwardCount,
            message.replyCount,
        ),
    )
    sb.appendCommaSeparated(
        context,
        AuthorSignatureLabel.contentDescription(
            message.authorSignature,
            message.senderName,
        ),
    )
    sb.appendCommaSeparated(
        context,
        SenderTagLabel.contentDescription(
            message.senderTag,
            message.senderName,
        ),
    )
    sb.appendCommaSeparated(context, PaidMessageLabel.contentDescription(message.paidMessageStarCount))
    sb.appendCommaSeparated(context, SenderBoostLabel.contentDescription(message.senderBoostCount))
    sb.appendCommaSeparated(
        context,
        FactCheckLabel.contentDescription(
            message.factCheckText,
            message.factCheckCountryCode,
        ),
    )
    sb.appendCommaSeparated(context, ViaBotLabel.contentDescription(message.viaBotUsername))
    sb.appendCommaSeparated(context, BooleanMetadataLabel.UNREAD_MENTION.contentDescription(message.containsUnreadMention))
    sb.appendCommaSeparated(context, BooleanMetadataLabel.UNREAD_POLL_VOTES.contentDescription(message.containsUnreadPollVotes))
    sb.appendCommaSeparated(
        context,
        RestrictionLabel.contentDescription(
            message.hasSensitiveContent,
            message.restrictionReason,
        ),
    )
    sb.appendCommaSeparated(
        context,
        ImportedMessageLabel.contentDescription(
            message.importedSenderName,
            message.importedDateSeconds,
        ),
    )
    sb.appendCommaSeparated(context, TimestampedMediaLabel.contentDescription(message.hasTimestampedMedia))
    sb.appendCommaSeparated(context, UnreadReactionsLabel.contentDescription(message.unreadReactionCount))
    sb.appendCommaSeparated(context, AutoDeleteLabel.contentDescription(message.autoDeleteInSeconds))
    sb.appendCommaSeparated(context, BusinessBotLabel.contentDescription(message.senderBusinessBotUserId))
    sb.appendCommaSeparated(context, BooleanMetadataLabel.OFFLINE_MESSAGE.contentDescription(message.isFromOffline))
    sb.appendCommaSeparated(context, BooleanMetadataLabel.CHANNEL_POST.contentDescription(message.isChannelPost))
    sb.appendCommaSeparated(context, ProtectedContentLabel.contentDescription(message.canBeSaved))
    sb.appendCommaSeparated(context, MediaAlbumLabel.contentDescription(message.mediaAlbumId))
    sb.appendCommaSeparated(context, BooleanMetadataLabel.GUEST_BOT.contentDescription(message.hasGuestBotCaller))
    sb.appendCommaSeparated(
        context,
        PaidSuggestedPostLabel.contentDescription(
            message.isPaidStarSuggestedPost,
            message.isPaidGramSuggestedPost,
        ),
    )
    sb.appendCommaSeparated(
        context,
        SuggestedPostLabel.contentDescription(
            message.suggestedPostState,
            message.suggestedPostStarCount,
            message.suggestedPostGramCentCount,
        ),
    )
    sb.appendCommaSeparated(context, MessageSummaryLabel.contentDescription(message.summaryLanguageCode))
    sb.appendCommaSeparated(context, SelfDestructLabel.contentDescription(message.selfDestructInSeconds))
    sb.appendCommaSeparated(context, BooleanMetadataLabel.EPHEMERAL.contentDescription(message.isEphemeral))
    return if (sb.isEmpty()) null else sb.toString()
}
