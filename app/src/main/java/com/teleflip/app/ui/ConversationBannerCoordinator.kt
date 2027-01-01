package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.PaidMessagePolicy
import java.util.EnumSet
import java.util.Locale

/** Fixed priority order for top conversation notices inside `layout_top_banner_slot`. */
enum class TopBannerSlot {
    VOICE_CHAT,
    CHAT_ACTION,
    SAVED_FILTER,
    TRANSLATION,
    PINNED,
}

/** Fixed priority order for floating jump pills inside `layout_jump_controls`. */
enum class JumpPillKind {
    JUMP_BACK,
    UNREAD_MENTION,
    UNREAD_REACTION,
    JUMP_TO_BOTTOM,
}

/** Overflow jump action exposed in the conversation options menu when capped on 240dp screens. */
data class OverflowJumpAction(
    val kind: JumpPillKind,
    val label: String,
    val onInvoke: () -> Unit,
)

/** Live view providers for [ConversationBannerCoordinator]. */
@Suppress("LongParameterList")
class ConversationBannerViews(
    val layoutTopBannerSlot: () -> View?,
    val tvTopBannerCounter: () -> TextView?,
    val layoutChatActionBanner: () -> View?,
    val btnActionBannerDismiss: () -> Button?,
    val layoutSavedFilterBanner: () -> View?,
    val layoutTranslationBanner: () -> View?,
    val layoutPinnedBanner: () -> View?,
    val layoutJumpControls: () -> View?,
    val layoutUnreadJumpBar: () -> View?,
    val btnJumpBack: () -> Button?,
    val btnJumpUnreadMention: () -> Button?,
    val btnJumpUnreadReaction: () -> Button?,
    val btnJumpToBottom: () -> Button?,
    val layoutBottomContextSlot: () -> View?,
    val layoutReplyEditBar: () -> View?,
    val tvReplyEditPreview: () -> TextView?,
    val layoutSlowModeBanner: () -> View?,
    val tvSlowModeBannerText: () -> TextView?,
    val layoutPaidMessageBanner: () -> View?,
    val tvPaidMessageBannerText: () -> TextView?,
    val layoutVoiceChatBanner: () -> View? = { null },
)

/** Host callbacks and viewport metrics for [ConversationBannerCoordinator]. */
@Suppress("LongParameterList")
class ConversationBannerHost(
    val isCompactWidth240Dp: () -> Boolean,
    val isCompactLandscape320x240: () -> Boolean,
    val currentFocus: () -> View?,
    val focusChatActionPrimary: () -> Boolean,
    val clearFocusedMessageId: () -> Unit,
    val restoreFocusAfterTopBannerHidden: () -> Unit,
    val restoreFocusAfterJumpPillHidden: () -> Unit,
    val onInvokeJumpBack: () -> Unit,
    val onInvokeJumpUnreadMention: () -> Unit,
    val onInvokeJumpUnreadReaction: () -> Unit,
    val onInvokeJumpToBottom: () -> Unit,
)

/**
 * Coordinates the single-slot 32dp top banner container, unified 28dp horizontal
 * floating jump pill strip (with 2-pill cap on 240dp screens and menu overflow),
 * single 28dp compose-adjacent bottom context slot, and 320x240 landscape
 * auto-collapse behavior.
 */
class ConversationBannerCoordinator(
    private val views: ConversationBannerViews,
    private val host: ConversationBannerHost,
) {
    private val activeTopSlots = EnumSet.noneOf(TopBannerSlot::class.java)
    private var selectedTopSlot: TopBannerSlot? = null
    private var userCycledTopSlot = false
    private var topSlotCollapsedForLandscape = false

    private val activeJumpPills = EnumSet.noneOf(JumpPillKind::class.java)
    private var unreadMentionCount = 0
    private var unreadReactionCount = 0
    private var jumpToBottomLabel = ""

    private var replyEditBaseText: String? = null
    private var isEditingMessage = false
    private var slowModeRemainingSec = 0
    private var paidStarCount = 0L

    fun reset() {
        activeTopSlots.clear()
        selectedTopSlot = null
        userCycledTopSlot = false
        topSlotCollapsedForLandscape = false
        activeJumpPills.clear()
        unreadMentionCount = 0
        unreadReactionCount = 0
        jumpToBottomLabel = ""
        replyEditBaseText = null
        isEditingMessage = false
        slowModeRemainingSec = 0
        paidStarCount = 0L
        renderTopSlot(focusRestoredSlot = false)
        renderJumpStrip(hadFocusedPill = false)
        renderBottomContextSlot()
    }

    fun orderedActiveTopSlots(): List<TopBannerSlot> = TopBannerSlot.entries.filter { it in activeTopSlots }

    fun displayedTopSlot(): TopBannerSlot? = if (topSlotCollapsedForLandscape) null else selectedTopSlot

    fun hasActiveTopBanner(): Boolean = activeTopSlots.isNotEmpty()

    fun isTopBannerCollapsedForLandscape(): Boolean = topSlotCollapsedForLandscape

    fun setTopBannerActive(
        slot: TopBannerSlot,
        active: Boolean,
    ) {
        val hadFocusInSlot = isFocusInsideTopBanner(slot)
        if (active) {
            activeTopSlots.add(slot)
        } else {
            activeTopSlots.remove(slot)
        }
        val ordered = orderedActiveTopSlots()
        val previouslySelected = selectedTopSlot
        selectedTopSlot =
            when {
                ordered.isEmpty() -> {
                    userCycledTopSlot = false
                    null
                }
                userCycledTopSlot && previouslySelected != null && previouslySelected in activeTopSlots -> previouslySelected
                else -> {
                    userCycledTopSlot = false
                    ordered.first()
                }
            }
        val focusNextTop = hadFocusInSlot && !active && selectedTopSlot != null
        renderTopSlot(focusRestoredSlot = focusNextTop)
        if (hadFocusInSlot && !active && selectedTopSlot == null) {
            host.restoreFocusAfterTopBannerHidden()
        }
    }

    fun cycleTopBanner(delta: Int): Boolean {
        val ordered = orderedActiveTopSlots()
        if (ordered.size < 2) return false
        topSlotCollapsedForLandscape = false
        val currentIdx = ordered.indexOf(selectedTopSlot).coerceAtLeast(0)
        val nextIdx = (currentIdx + delta + ordered.size) % ordered.size
        selectedTopSlot = ordered[nextIdx]
        userCycledTopSlot = true
        renderTopSlot(focusRestoredSlot = true)
        return true
    }

    fun onComposeFocusChanged(hasFocus: Boolean) {
        if (!hasFocus || !host.isCompactLandscape320x240()) return
        if (!topSlotCollapsedForLandscape) {
            topSlotCollapsedForLandscape = true
            renderTopSlot(focusRestoredSlot = false)
        }
    }

    fun expandTopBannerAndFocus(): Boolean {
        val ordered = orderedActiveTopSlots()
        if (ordered.isEmpty()) return false
        topSlotCollapsedForLandscape = false
        if (selectedTopSlot == null || selectedTopSlot !in activeTopSlots) {
            selectedTopSlot = ordered.first()
        }
        renderTopSlot(focusRestoredSlot = true)
        return true
    }

    fun focusDisplayedTopBanner(): Boolean {
        val slot = displayedTopSlot() ?: return false
        return focusTopSlotView(slot)
    }

    fun setJumpBackActive(active: Boolean) {
        val hadFocus = !active && views.btnJumpBack()?.hasFocus() == true
        if (active) {
            activeJumpPills.add(JumpPillKind.JUMP_BACK)
        } else {
            activeJumpPills.remove(JumpPillKind.JUMP_BACK)
        }
        renderJumpStrip(hadFocusedPill = hadFocus)
    }

    fun setUnreadJumpCounts(
        mentionCount: Int,
        reactionCount: Int,
    ) {
        val safeMention = mentionCount.coerceAtLeast(0)
        val safeReaction = reactionCount.coerceAtLeast(0)
        val hadFocus =
            (safeMention == 0 && views.btnJumpUnreadMention()?.hasFocus() == true) ||
                (safeReaction == 0 && views.btnJumpUnreadReaction()?.hasFocus() == true)
        unreadMentionCount = safeMention
        unreadReactionCount = safeReaction
        if (safeMention > 0) {
            activeJumpPills.add(JumpPillKind.UNREAD_MENTION)
        } else {
            activeJumpPills.remove(JumpPillKind.UNREAD_MENTION)
        }
        if (safeReaction > 0) {
            activeJumpPills.add(JumpPillKind.UNREAD_REACTION)
        } else {
            activeJumpPills.remove(JumpPillKind.UNREAD_REACTION)
        }
        renderJumpStrip(hadFocusedPill = hadFocus)
    }

    fun setJumpToBottomActive(
        active: Boolean,
        label: String = "",
    ) {
        val hadFocus = !active && views.btnJumpToBottom()?.hasFocus() == true
        jumpToBottomLabel = label
        if (active) {
            activeJumpPills.add(JumpPillKind.JUMP_TO_BOTTOM)
        } else {
            activeJumpPills.remove(JumpPillKind.JUMP_TO_BOTTOM)
        }
        renderJumpStrip(hadFocusedPill = hadFocus)
    }

    fun visibleJumpPills(): List<Button> =
        JumpPillKind.entries.mapNotNull { kind ->
            pillButtonFor(kind)?.takeIf { it.visibility == View.VISIBLE }
        }

    fun overflowJumpActions(): List<OverflowJumpAction> {
        val ordered = JumpPillKind.entries.filter { it in activeJumpPills }
        val maxVisible = if (host.isCompactWidth240Dp()) MAX_COMPACT_JUMP_PILLS else ordered.size
        if (ordered.size <= maxVisible) return emptyList()
        return ordered.drop(maxVisible).map { kind -> overflowActionFor(kind) }
    }

    fun setReplyEditState(
        previewText: String?,
        editing: Boolean,
    ) {
        replyEditBaseText = previewText?.takeIf { it.isNotBlank() }
        isEditingMessage = editing
        renderBottomContextSlot()
    }

    fun setSlowModeRemainingSeconds(remainingSec: Int) {
        slowModeRemainingSec = remainingSec.coerceAtLeast(0)
        renderBottomContextSlot()
    }

    fun setPaidMessageStarCount(starCount: Long) {
        paidStarCount = starCount.coerceAtLeast(0L)
        renderBottomContextSlot()
    }

    private fun renderTopSlot(focusRestoredSlot: Boolean) {
        val ordered = orderedActiveTopSlots()
        val shown = if (topSlotCollapsedForLandscape) null else selectedTopSlot?.takeIf { it in activeTopSlots } ?: ordered.firstOrNull()
        selectedTopSlot = ordered.firstOrNull()?.let { shown ?: it }

        views.layoutVoiceChatBanner()?.visibility = if (shown == TopBannerSlot.VOICE_CHAT) View.VISIBLE else View.GONE
        views.layoutChatActionBanner()?.visibility = if (shown == TopBannerSlot.CHAT_ACTION) View.VISIBLE else View.GONE
        views.layoutSavedFilterBanner()?.visibility = if (shown == TopBannerSlot.SAVED_FILTER) View.VISIBLE else View.GONE
        views.layoutTranslationBanner()?.visibility = if (shown == TopBannerSlot.TRANSLATION) View.VISIBLE else View.GONE
        views.layoutPinnedBanner()?.visibility = if (shown == TopBannerSlot.PINNED) View.VISIBLE else View.GONE

        updateTopBannerCounter(shown, ordered)
        views.layoutTopBannerSlot()?.visibility = if (shown != null) View.VISIBLE else View.GONE

        if (focusRestoredSlot && shown != null) {
            focusTopSlotView(shown)
        }
    }

    private fun updateTopBannerCounter(
        shown: TopBannerSlot?,
        ordered: List<TopBannerSlot>,
    ) {
        val showCounter = shown != null && ordered.size >= 2
        views.btnActionBannerDismiss()?.visibility =
            if (shown == TopBannerSlot.CHAT_ACTION && !showCounter) View.VISIBLE else View.GONE
        val counter = views.tvTopBannerCounter()
        if (showCounter) {
            val idx = ordered.indexOf(shown).coerceAtLeast(0)
            counter?.let { it.text = it.context.getString(R.string.ui_conversationbannercoordinator_text, idx + 1, ordered.size) }
            counter?.contentDescription = "Notice ${idx + 1} of ${ordered.size}. Use Left or Right to switch."
            counter?.visibility = View.VISIBLE
        } else {
            counter?.visibility = View.GONE
        }
    }

    private fun focusTopSlotView(slot: TopBannerSlot): Boolean {
        host.clearFocusedMessageId()
        return when (slot) {
            TopBannerSlot.VOICE_CHAT -> requestFocusSafe(views.layoutVoiceChatBanner())
            TopBannerSlot.CHAT_ACTION -> host.focusChatActionPrimary()
            TopBannerSlot.SAVED_FILTER -> requestFocusSafe(views.layoutSavedFilterBanner())
            TopBannerSlot.TRANSLATION -> requestFocusSafe(views.layoutTranslationBanner())
            TopBannerSlot.PINNED -> requestFocusSafe(views.layoutPinnedBanner())
        }
    }

    private fun isFocusInsideTopBanner(slot: TopBannerSlot): Boolean {
        val focused = host.currentFocus()
        return when (slot) {
            TopBannerSlot.VOICE_CHAT -> views.layoutVoiceChatBanner()?.hasFocus() == true
            TopBannerSlot.CHAT_ACTION -> {
                val container = views.layoutChatActionBanner()
                container?.hasFocus() == true || (focused != null && isDescendantOf(focused, container))
            }
            TopBannerSlot.SAVED_FILTER -> views.layoutSavedFilterBanner()?.hasFocus() == true
            TopBannerSlot.TRANSLATION -> views.layoutTranslationBanner()?.hasFocus() == true
            TopBannerSlot.PINNED -> views.layoutPinnedBanner()?.hasFocus() == true
        }
    }

    private fun isDescendantOf(
        view: View,
        ancestor: View?,
    ): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent as? View
        }
        return false
    }

    private fun renderJumpStrip(hadFocusedPill: Boolean) {
        val ordered = JumpPillKind.entries.filter { it in activeJumpPills }
        val maxVisible = if (host.isCompactWidth240Dp()) MAX_COMPACT_JUMP_PILLS else ordered.size
        val visibleKinds = ordered.take(maxVisible).toSet()
        val compactWidth = host.isCompactWidth240Dp()

        val focusWasOnCappedPill =
            JumpPillKind.entries.any { kind ->
                kind !in visibleKinds && pillButtonFor(kind)?.hasFocus() == true
            }

        updateJumpBackPill(JumpPillKind.JUMP_BACK in visibleKinds, compactWidth)
        updateUnreadPill(
            pill = views.btnJumpUnreadMention(),
            visible = JumpPillKind.UNREAD_MENTION in visibleKinds,
            label = "@ $unreadMentionCount",
            description = "Jump to unread mention, $unreadMentionCount remaining",
        )
        updateUnreadPill(
            pill = views.btnJumpUnreadReaction(),
            visible = JumpPillKind.UNREAD_REACTION in visibleKinds,
            label = "♡ $unreadReactionCount",
            description = "Jump to unread reaction, $unreadReactionCount remaining",
        )
        updateJumpToBottomPill(JumpPillKind.JUMP_TO_BOTTOM in visibleKinds, compactWidth)

        val unreadVisible =
            JumpPillKind.UNREAD_MENTION in visibleKinds || JumpPillKind.UNREAD_REACTION in visibleKinds
        views.layoutUnreadJumpBar()?.visibility = if (unreadVisible) View.VISIBLE else View.GONE
        views.layoutJumpControls()?.visibility = if (visibleKinds.isNotEmpty()) View.VISIBLE else View.GONE

        if (hadFocusedPill || focusWasOnCappedPill) {
            val nextPill = visibleJumpPills().firstOrNull()
            if (nextPill != null) {
                requestFocusSafe(nextPill)
            } else {
                host.restoreFocusAfterJumpPillHidden()
            }
        }
    }

    private fun updateJumpBackPill(
        visible: Boolean,
        compactWidth: Boolean,
    ) {
        val btn = views.btnJumpBack() ?: return
        if (visible) {
            btn.text = if (compactWidth) "↩ Return" else "↩ Return to previous"
            btn.visibility = View.VISIBLE
        } else {
            btn.visibility = View.GONE
        }
    }

    private fun updateUnreadPill(
        pill: Button?,
        visible: Boolean,
        label: String,
        description: String,
    ) {
        if (pill == null) return
        if (visible) {
            pill.text = label
            pill.contentDescription = description
            pill.visibility = View.VISIBLE
        } else {
            pill.visibility = View.GONE
        }
    }

    private fun updateJumpToBottomPill(
        visible: Boolean,
        compactWidth: Boolean,
    ) {
        val btn = views.btnJumpToBottom() ?: return
        if (visible) {
            val resolvedLabel =
                if (compactWidth) {
                    "⬇ Bottom"
                } else {
                    jumpToBottomLabel.ifBlank { "⬇ Bottom" }
                }
            btn.text = resolvedLabel
            btn.visibility = View.VISIBLE
        } else {
            btn.visibility = View.GONE
        }
    }

    private fun pillButtonFor(kind: JumpPillKind): Button? =
        when (kind) {
            JumpPillKind.JUMP_BACK -> views.btnJumpBack()
            JumpPillKind.UNREAD_MENTION -> views.btnJumpUnreadMention()
            JumpPillKind.UNREAD_REACTION -> views.btnJumpUnreadReaction()
            JumpPillKind.JUMP_TO_BOTTOM -> views.btnJumpToBottom()
        }

    private fun overflowActionFor(kind: JumpPillKind): OverflowJumpAction =
        when (kind) {
            JumpPillKind.JUMP_BACK ->
                OverflowJumpAction(kind, "↩ Return to Previous") { host.onInvokeJumpBack() }
            JumpPillKind.UNREAD_MENTION ->
                OverflowJumpAction(kind, "@ Jump to Unread Mention ($unreadMentionCount)") {
                    host.onInvokeJumpUnreadMention()
                }
            JumpPillKind.UNREAD_REACTION ->
                OverflowJumpAction(kind, "♡ Jump to Unread Reaction ($unreadReactionCount)") {
                    host.onInvokeJumpUnreadReaction()
                }
            JumpPillKind.JUMP_TO_BOTTOM ->
                OverflowJumpAction(kind, jumpToBottomLabel.ifBlank { "⬇ Jump to Bottom" }) {
                    host.onInvokeJumpToBottom()
                }
        }

    private fun renderBottomContextSlot() {
        val replyBase = replyEditBaseText
        val showReply = replyBase != null
        val showSlowMode = !showReply && slowModeRemainingSec > 0
        val showPaid = !showReply && !showSlowMode && paidStarCount > 0L

        if (showReply) {
            val combined = buildReplyContextText(replyBase!!)
            views.tvReplyEditPreview()?.text = combined
            views.layoutReplyEditBar()?.visibility = View.VISIBLE
        } else {
            views.layoutReplyEditBar()?.visibility = View.GONE
        }

        if (showSlowMode) {
            val slowText = buildSlowModeBannerText()
            views.tvSlowModeBannerText()?.text = slowText
            views.tvSlowModeBannerText()?.contentDescription = slowText
            views.layoutSlowModeBanner()?.visibility = View.VISIBLE
        } else {
            views.layoutSlowModeBanner()?.visibility = View.GONE
        }

        if (showPaid) {
            val paidText = PaidMessagePolicy.bannerText(paidStarCount)
            views.tvPaidMessageBannerText()?.text = paidText
            views.tvPaidMessageBannerText()?.contentDescription = paidText
            views.layoutPaidMessageBanner()?.visibility = View.VISIBLE
        } else {
            views.layoutPaidMessageBanner()?.visibility = View.GONE
        }

        val anyVisible = showReply || showSlowMode || showPaid
        views.layoutBottomContextSlot()?.visibility = if (anyVisible) View.VISIBLE else View.GONE
    }

    private fun buildReplyContextText(baseText: String): String {
        val suffixes = mutableListOf<String>()
        if (slowModeRemainingSec > 0) {
            suffixes.add("Slow mode ${formatCompactCountdown(slowModeRemainingSec)}")
        }
        if (paidStarCount > 0L && !isEditingMessage) {
            suffixes.add("⭐ $paidStarCount")
        }
        return if (suffixes.isEmpty()) baseText else "$baseText · ${suffixes.joinToString(" · ")}"
    }

    private fun buildSlowModeBannerText(): String {
        val minutes = slowModeRemainingSec / SECONDS_PER_MINUTE
        val secs = slowModeRemainingSec % SECONDS_PER_MINUTE
        val formatted = String.format(Locale.US, "%02d:%02d", minutes, secs)
        val base = "Slow mode active: wait $formatted to send next message"
        return if (paidStarCount > 0L) "$base · ⭐ $paidStarCount" else base
    }

    private fun formatCompactCountdown(seconds: Int): String {
        val minutes = seconds / SECONDS_PER_MINUTE
        val secs = seconds % SECONDS_PER_MINUTE
        return String.format(Locale.US, "%d:%02d", minutes, secs)
    }

    private fun requestFocusSafe(view: View?): Boolean {
        if (view == null) return false
        return if (view.requestFocus()) true else view.requestFocusFromTouch()
    }

    private companion object {
        const val MAX_COMPACT_JUMP_PILLS = 2
        const val SECONDS_PER_MINUTE = 60
    }
}
