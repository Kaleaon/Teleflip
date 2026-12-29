package com.teleflip.app.ui

import android.content.Context
import android.os.Build
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Host seams back into `MainActivity` for [UndoFlow]. */
interface UndoHost {
    fun currentScreen(): Screen

    fun activeDialogCount(): Int

    fun showToast(msg: String)

    fun refreshVisibleChats()

    fun refreshVisibleFolders()

    fun refreshVisibleConversationMessages(chatId: Long)
}

/**
 * Live views for [UndoFlow]; getters because `MainActivity` rebinds
 * them on every screen render.
 */
class UndoViews(
    val rvChats: () -> View?,
    val rvMessages: () -> View?,
    val etComposeInput: () -> View?,
    val mainContainer: () -> View,
)

/**
 * Pending-action undo: archive-with-undo scheduling, commit/cancel
 * execution for delete-chat / clear-history / archive, the undo
 * banner + softkey override, accessibility announcement, and focus
 * restore after the banner clears. Extracted verbatim from
 * `MainActivity` (CODE-01 slice 25); the controller and the
 * last-announced stamp live here, `MainActivity` reaches the
 * controller through its delegating `pendingUndoController`
 * property and starts the state collector via [startCollecting].
 * The softkey manager and scope arrive as lambdas because both are
 * only ready after `onCreate` wiring.
 */
class UndoFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val softkeyManager: () -> SoftkeyManager,
    private val scope: () -> CoroutineScope,
    private val host: UndoHost,
    private val views: UndoViews,
) {
    val controller: PendingActionUndoController by lazy {
        PendingActionUndoController(
            scope = scope(),
            onCommit = { action -> executePendingUndoCommit(action) },
            onUndo = { action -> handlePendingUndoCancel(action) },
            countdownSecondsProvider = { resolveEffectiveUndoTimeoutSeconds() },
        )
    }

    internal fun resolveEffectiveUndoTimeoutSeconds(): Int? {
        val configuredSeconds = telegramManager.undoTimeoutSeconds
        if (configuredSeconds <= 0) return null
        val configuredMs = configuredSeconds * MILLIS_PER_SECOND
        val effectiveMs =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val am = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                val recommendedMs =
                    am?.getRecommendedTimeoutMillis(
                        configuredMs,
                        AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS,
                    ) ?: configuredMs
                maxOf(configuredMs, recommendedMs)
            } else {
                configuredMs
            }
        return ((effectiveMs + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND).coerceAtLeast(1)
    }

    private var lastAnnouncedUndoAction: PendingUndoAction? = null

    fun startCollecting() {
        scope().launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                controller.state.collectLatest { state ->
                    updateUndoBannerAndSoftkey(state)
                    if (state != null && state.action != lastAnnouncedUndoAction) {
                        lastAnnouncedUndoAction = state.action
                        val announceTarget = activity.findViewById<View>(R.id.layout_undo_banner) ?: views.mainContainer()
                        AccessibilityAnnouncer.announce(announceTarget, state.initialAnnouncement)
                    } else if (state == null && lastAnnouncedUndoAction != null) {
                        lastAnnouncedUndoAction = null
                        restoreFocusAfterUndoIfNeeded()
                    }
                }
            }
        }
    }

    fun archiveOrUnarchiveChatWithUndo(chat: ChatModel) {
        val wasArchived = chat.isArchived
        val wasPinned = chat.isPinned
        telegramManager.toggleChatArchived(chat.id, wasArchived) { isNowArchived ->
            if (!wasArchived && isNowArchived) {
                controller.schedule(
                    PendingUndoAction.ArchiveChat(
                        chatId = chat.id,
                        chatTitle = chat.title,
                        wasPinned = wasPinned,
                    ),
                )
            } else if (wasArchived && !isNowArchived) {
                host.showToast("Unarchived ${chat.title}")
            }
        }
    }

    fun deleteMessageWithUndo(msg: MessageModel) {
        controller.schedule(
            PendingUndoAction.DeleteMessage(
                chatId = msg.chatId,
                messageId = msg.id,
            ),
        )
        host.refreshVisibleConversationMessages(msg.chatId)
    }

    fun archiveOrUnarchiveChatsWithUndo(chats: List<ChatModel>) {
        if (chats.isEmpty()) return
        val shouldArchive = ChatListSelectionPolicy.shouldArchive(chats)
        val targets =
            if (shouldArchive) {
                chats.filter { !it.isArchived }
            } else {
                chats.filter { it.isArchived }
            }
        if (targets.isEmpty()) return
        val remaining = java.util.concurrent.atomic.AtomicInteger(targets.size)
        val archivedItems = java.util.Collections.synchronizedList(mutableListOf<PendingUndoAction.ArchiveChat>())
        val unarchivedCount = java.util.concurrent.atomic.AtomicInteger(0)

        targets.forEach { chat ->
            telegramManager.toggleChatArchived(chat.id, chat.isArchived) { isNowArchived ->
                if (shouldArchive && isNowArchived) {
                    archivedItems.add(
                        PendingUndoAction.ArchiveChat(
                            chatId = chat.id,
                            chatTitle = chat.title,
                            wasPinned = chat.isPinned,
                        ),
                    )
                } else if (!shouldArchive && !isNowArchived) {
                    unarchivedCount.incrementAndGet()
                }
                if (remaining.decrementAndGet() == 0) {
                    if (shouldArchive) {
                        val snapshot = synchronized(archivedItems) { archivedItems.toList() }
                        if (snapshot.isNotEmpty()) {
                            controller.schedule(PendingUndoAction.ArchiveChats(snapshot))
                        }
                    } else {
                        val count = unarchivedCount.get()
                        if (count > 0) {
                            val chatWord = if (count == 1) "chat" else "chats"
                            host.showToast("Unarchived $count $chatWord")
                        }
                    }
                }
            }
        }
    }

    private fun executePendingUndoCommit(action: PendingUndoAction) {
        when (action) {
            is PendingUndoAction.DeleteChat -> {
                telegramManager.deleteChat(
                    chatId = action.chatId,
                    chatType = action.chatType,
                    isSecretChat = action.isSecretChat,
                    secretChatId = action.secretChatId,
                    revoke = action.revoke,
                    deleteForAllMembers = action.deleteForAllMembers,
                )
            }
            is PendingUndoAction.ClearHistory -> {
                telegramManager.deleteChatHistory(
                    chatId = action.chatId,
                    revoke = action.revoke,
                    removeFromChatList = false,
                )
            }
            is PendingUndoAction.ArchiveChat,
            is PendingUndoAction.ArchiveChats,
            -> {
                // Already archived when scheduled; countdown expiry confirms archive.
            }
            is PendingUndoAction.DeleteFolder -> {
                telegramManager.deleteChatFolder(action.folderId) { ok, err ->
                    if (!ok) {
                        host.refreshVisibleFolders()
                        host.showToast(err ?: "Could not delete folder")
                    }
                }
            }
            is PendingUndoAction.DeleteMessage -> {
                telegramManager.deleteMessage(action.chatId, action.messageId)
            }
        }
    }

    private fun handlePendingUndoCancel(action: PendingUndoAction) {
        when (action) {
            is PendingUndoAction.DeleteChat -> {
                host.refreshVisibleChats()
                host.showToast("Deletion of ${action.chatTitle} cancelled")
            }
            is PendingUndoAction.ClearHistory -> {
                host.refreshVisibleConversationMessages(action.chatId)
                host.showToast("History clearing for ${action.chatTitle} cancelled")
            }
            is PendingUndoAction.ArchiveChat -> {
                telegramManager.toggleChatArchived(action.chatId, currentArchived = true) { isStillArchived ->
                    if (!isStillArchived) {
                        host.showToast("Unarchived ${action.chatTitle}")
                    }
                }
            }
            is PendingUndoAction.ArchiveChats -> {
                cancelArchiveChats(action.chats)
            }
            is PendingUndoAction.DeleteFolder -> {
                host.refreshVisibleFolders()
                announceUndoCancellation("Deletion of folder ${action.folderTitle} cancelled")
            }
            is PendingUndoAction.DeleteMessage -> {
                host.refreshVisibleConversationMessages(action.chatId)
                announceUndoCancellation("Message deletion cancelled")
            }
        }
        restoreFocusAfterUndoIfNeeded()
    }

    private fun cancelArchiveChats(targets: List<PendingUndoAction.ArchiveChat>) {
        if (targets.isEmpty()) return
        val remaining = java.util.concurrent.atomic.AtomicInteger(targets.size)
        val restored = java.util.concurrent.atomic.AtomicInteger(0)
        targets.forEach { item ->
            telegramManager.toggleChatArchived(item.chatId, currentArchived = true) { isStillArchived ->
                if (!isStillArchived) {
                    restored.incrementAndGet()
                }
                if (remaining.decrementAndGet() == 0) {
                    val count = restored.get()
                    if (count > 0) {
                        val chatWord = if (count == 1) "chat" else "chats"
                        host.showToast("Unarchived $count $chatWord")
                    }
                }
            }
        }
    }

    private fun announceUndoCancellation(msg: String) {
        host.showToast(msg)
        val announceTarget = activity.findViewById<View>(R.id.layout_undo_banner) ?: views.mainContainer()
        AccessibilityAnnouncer.announce(announceTarget, msg)
    }

    fun updateUndoBannerAndSoftkey(state: PendingUndoState? = controller.state.value) {
        val banner = activity.findViewById<View>(R.id.layout_undo_banner)
        val tvText = activity.findViewById<TextView>(R.id.tv_undo_banner_text)
        val tvAction = activity.findViewById<TextView>(R.id.tv_undo_banner_action)
        val screen = host.currentScreen()
        val isProtectedScreen =
            screen == Screen.PASSCODE_LOCK ||
                screen == Screen.LOGIN ||
                screen == Screen.IN_CALL ||
                screen == Screen.GROUP_VOICE_CHAT
        val shouldShow =
            state != null &&
                host.activeDialogCount() <= 0 &&
                !isProtectedScreen

        if (shouldShow && state != null) {
            banner?.visibility = View.VISIBLE
            tvText?.text = state.bannerText
            tvAction?.text = if (state.isManualMode) "LSK: Confirm | RSK: Undo" else "RSK: Undo"
            banner?.contentDescription = state.initialAnnouncement
            banner?.setOnClickListener { controller.undo() }
            softkeyManager().setRightOverride(state.undoSoftkeyLabel) {
                controller.undo()
            }
            if (state.isManualMode) {
                softkeyManager().setLeftOverride("Confirm") {
                    controller.commitPendingImmediately()
                }
            } else {
                softkeyManager().clearLeftOverride()
            }
        } else {
            banner?.visibility = View.GONE
            softkeyManager().clearRightOverride()
            softkeyManager().clearLeftOverride()
        }
    }

    private fun restoreFocusAfterUndoIfNeeded() {
        if (host.activeDialogCount() > 0 || activity.currentFocus != null) return
        when (host.currentScreen()) {
            Screen.CHAT_LIST -> views.rvChats()?.requestFocus()
            Screen.CONVERSATION -> (views.etComposeInput() ?: views.rvMessages())?.requestFocus()
            else -> views.mainContainer().requestFocus()
        }
    }

    companion object {
        private const val MILLIS_PER_SECOND = 1_000
    }
}
