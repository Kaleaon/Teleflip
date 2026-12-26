package com.teleflip.app.ui

import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Live view getters for [PinnedBannerFlow]; the views are
 * re-bound on every conversation render, so they are read
 * through lambdas rather than captured once. */
class PinnedBannerViews(
    val layoutPinnedBanner: () -> View?,
    val tvPinnedBannerText: () -> TextView?,
    val messageAdapter: () -> MessageAdapter?,
)

/** Host seams [PinnedBannerFlow] needs back into
 * `MainActivity`: focus restore when the banner hides,
 * jumping to a loaded pinned message, and recording the
 * pending jump target while older history loads. */
interface PinnedBannerHost {
    fun restoreFocusAfterBannerHidden()

    fun focusMessageAt(position: Int)

    fun setPendingTargetMessageId(messageId: Long)

    fun recordJumpBackPosition(
        chatId: Long,
        targetMessageId: Long,
    ) {}
}

/**
 * Pinned-message banner above the conversation: shows the
 * current pinned snippet, cycles through pins on click,
 * jumps to the pinned message (loading older history first
 * when it is not in the loaded list), and hides with focus
 * restore when nothing is pinned. Extracted verbatim from
 * `MainActivity` (CODE-01 slice 38); a delegating stub there
 * keeps the call sites and the reflection test unchanged.
 */
class PinnedBannerFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val views: PinnedBannerViews,
    private val host: PinnedBannerHost,
    private val onTopBannerStateChanged: ((Boolean) -> Unit)? = null,
) {
    // Heap slice 9: one entry per chat whose pinned banner was
    // ever shown, retained for the life of the process. Bounded
    // LRU — an evicted chat simply restarts pin cycling at 0.
    private val activePinnedIndexMap = BoundedCache<Long, Int>(MAX_PINNED_INDEX_CHATS)

    fun updatePinnedMessageBanner(
        chat: ChatModel,
        messagesList: List<MessageModel>,
    ) {
        val pinnedIds = chat.getEffectivePinnedMessageIds()
        if (pinnedIds.isEmpty()) {
            if (onTopBannerStateChanged != null) {
                onTopBannerStateChanged.invoke(false)
            } else {
                val hadFocus = views.layoutPinnedBanner()?.hasFocus() == true
                views.layoutPinnedBanner()?.visibility = View.GONE
                if (hadFocus) {
                    host.restoreFocusAfterBannerHidden()
                }
            }
            return
        }

        if (onTopBannerStateChanged == null) {
            views.layoutPinnedBanner()?.visibility = View.VISIBLE
        }
        views.layoutPinnedBanner()?.isFocusable = true
        views.layoutPinnedBanner()?.isClickable = true
        val currentIndex = (activePinnedIndexMap[chat.id] ?: 0)
        val idx = if (currentIndex in pinnedIds.indices) currentIndex else 0
        activePinnedIndexMap[chat.id] = idx

        val targetId = pinnedIds[idx]
        val snippet = pinnedSnippet(messagesList, targetId)
        views.tvPinnedBannerText()?.let { it.text = it.context.getString(R.string.ui_pinnedbannerflow_pinned, snippet) }
        onTopBannerStateChanged?.invoke(true)

        views.layoutPinnedBanner()?.setOnClickListener {
            val currentPinnedIds = chat.getEffectivePinnedMessageIds()
            if (currentPinnedIds.isEmpty()) return@setOnClickListener

            val activeIdx = (activePinnedIndexMap[chat.id] ?: 0) % currentPinnedIds.size
            val currentTargetId = currentPinnedIds[activeIdx]

            host.recordJumpBackPosition(chat.id, currentTargetId)

            val pos = views.messageAdapter()?.getPositionForMessageId(currentTargetId) ?: -1
            if (pos >= 0) {
                host.focusMessageAt(pos)
            } else {
                host.setPendingTargetMessageId(currentTargetId)
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    kotlin.runCatching {
                        withTimeoutOrNull(PINNED_MESSAGE_LOAD_TIMEOUT_MS) {
                            telegramManager.loadMessages(
                                chat.id,
                                fromMessageId = currentTargetId,
                                limit = 50,
                                wholeChatHistory = true,
                            )
                        }
                    }
                }
            }

            val nextIdx = (activeIdx + 1) % currentPinnedIds.size
            activePinnedIndexMap[chat.id] = nextIdx
            val nextTargetId = currentPinnedIds[nextIdx]
            val nextSnippet = pinnedSnippet(messagesList, nextTargetId)
            views.tvPinnedBannerText()?.let { it.text = it.context.getString(R.string.ui_pinnedbannerflow_pinned, nextSnippet) }
        }
    }

    private fun pinnedSnippet(
        messagesList: List<MessageModel>,
        targetId: Long,
    ): String {
        val msg = messagesList.find { it.id == targetId }
        return if (msg != null) {
            msg.text.ifBlank { msg.mediaCaption }.ifBlank { "Attachment" }
        } else {
            "Message #$targetId"
        }
    }

    private companion object {
        const val PINNED_MESSAGE_LOAD_TIMEOUT_MS = 5000L
        const val MAX_PINNED_INDEX_CHATS = 64
    }
}
