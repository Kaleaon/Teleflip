package com.teleflip.app.ui

import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager

/** Live MainActivity state the chat-list folder cluster reads/writes. */
class ChatListFolderState(
    val telegramManager: () -> TelegramManager,
    val currentScreen: () -> Screen,
    val isFoldersTabSelected: () -> Boolean,
    val activeFolderId: () -> Int?,
    val setActiveFolderId: (Int?) -> Unit,
    val setActiveFolderFilter: (String?) -> Unit,
    val activeDialogCount: () -> Int,
    val savedFocusView: () -> View?,
    val setSavedFocusView: (View?) -> Unit,
)

/** Live MainActivity views the chat-list folder cluster renders into. */
class ChatListFolderViews(
    val mainContainer: () -> FrameLayout,
)

/** MainActivity actions the chat-list folder cluster calls back into. */
class ChatListFolderActions(
    val renderChatFolderTabs: (View, List<ChatFolderModel>) -> Unit,
    val applyChatFilterAndDebounce: (ChatType?, Boolean, Boolean) -> Unit,
)

/** Sibling flows the chat-list folder cluster reaches. */
class ChatListFolderSiblings(
    val pendingUndoController: () -> PendingActionUndoController,
)

/**
 * Chat-list folder cluster (visible folders, folder-tab refresh,
 * delete-folder-with-undo, folders manager dialog) plus the shared
 * toast helper, verbatim. Extracted from `MainActivity` (CODE-01
 * slice 64); the delegating stubs there keep call sites unchanged,
 * and live state/views/sibling flows arrive as providers so
 * constructing this holder forces nothing early.
 */
class ChatListFolderFlow(
    private val activity: AppCompatActivity,
    private val state: ChatListFolderState,
    private val views: ChatListFolderViews,
    private val actions: ChatListFolderActions,
    private val siblings: ChatListFolderSiblings,
) {
    fun visibleFolders(folders: List<ChatFolderModel>): List<ChatFolderModel> {
        return folders.filterNot { siblings.pendingUndoController().isFolderHidden(it.id) }
    }

    fun refreshVisibleFolders() {
        if (state.currentScreen() != Screen.CHAT_LIST) return
        val visible = visibleFolders(state.telegramManager().chatFolders.value)
        val view = views.mainContainer().getChildAt(0)
        if (view != null) {
            actions.renderChatFolderTabs(view, visible)
        }
        if (state.isFoldersTabSelected() && state.activeFolderId() != null) {
            val activeFolder = visible.find { it.id == state.activeFolderId() }
            if (activeFolder != null) {
                state.setActiveFolderFilter(activeFolder.title)
                actions.applyChatFilterAndDebounce(null, false, true)
            } else {
                state.setActiveFolderId(null)
                state.setActiveFolderFilter(null)
                actions.applyChatFilterAndDebounce(null, false, false)
            }
        } else if (state.isFoldersTabSelected()) {
            actions.applyChatFilterAndDebounce(null, false, true)
        }
    }

    fun scheduleFolderDeletionWithUndo(
        folderId: Int,
        folderTitle: String,
    ) {
        siblings.pendingUndoController().schedule(
            PendingUndoAction.DeleteFolder(
                folderId = folderId,
                folderTitle = folderTitle,
            ),
        )
        refreshVisibleFolders()
    }

    fun showChatFoldersManagerDialog(
        startInCreateMode: Boolean = false,
        initialIncludedChatId: Long? = null,
        openerView: View? = null,
        onChanged: (() -> Unit)? = null,
    ) {
        if (openerView != null && state.activeDialogCount() == 0 && state.savedFocusView() == null) {
            state.setSavedFocusView(openerView)
        }
        com.teleflip.app.ui.ChatFoldersDialog(
            context = activity,
            telegramManager = state.telegramManager(),
            timeoutMs = state.telegramManager().keypadTimeoutMs,
            startInCreateMode = startInCreateMode,
            initialIncludedChatId = initialIncludedChatId,
            onFoldersChanged = onChanged,
            onRequestDeleteFolder = { folderId, folderTitle ->
                scheduleFolderDeletionWithUndo(folderId, folderTitle)
                onChanged?.invoke()
            },
            isFolderHidden = { folderId -> siblings.pendingUndoController().isFolderHidden(folderId) },
        ).show()
    }

    fun showToast(
        msg: String,
        isError: Boolean = false,
    ) {
        com.teleflip.app.report.AdbReporter.reportPopup("UI_Popup", msg, isError)
        val displayMsg =
            if (isError) {
                com.teleflip.app.model.UserErrorFormatter.sanitizeErrorAlert(msg)
            } else {
                msg
            }
        android.widget.Toast.makeText(
            activity,
            displayMsg,
            if (isError) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT,
        ).show()
        com.teleflip.app.ui.StatusMessageDispatcher.showStatus(activity, displayMsg, isError)
    }
}
