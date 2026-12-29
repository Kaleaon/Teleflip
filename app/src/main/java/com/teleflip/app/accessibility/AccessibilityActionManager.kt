package com.teleflip.app.accessibility

import android.os.Bundle
import android.view.View
import androidx.annotation.IdRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.teleflip.app.R
import com.teleflip.app.browser.MessageEntities
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.report.AdbReporter
import java.util.concurrent.ConcurrentHashMap

/**
 * Functional interface for handling accessibility action dispatches.
 */
fun interface AccessibilityActionListener<T> {
    fun onAccessibilityAction(
        actionId: Int,
        item: T,
    ): Boolean
}

/**
 * Encapsulates a custom accessibility action for an entity [T].
 */
data class AccessibilityAction<T>(
    @IdRes val id: Int,
    val label: String,
    val perform: (item: T) -> Boolean,
)

/**
 * Interface for entity action providers.
 */
interface AccessibilityActionProvider<T> {
    fun getActions(
        item: T,
        listener: AccessibilityActionListener<T>? = null,
    ): List<AccessibilityAction<T>>
}

/**
 * Default action provider for [ChatModel].
 */
class DefaultChatActionProvider : AccessibilityActionProvider<ChatModel> {
    override fun getActions(
        item: ChatModel,
        listener: AccessibilityActionListener<ChatModel>?,
    ): List<AccessibilityAction<ChatModel>> {
        val actions = mutableListOf<AccessibilityAction<ChatModel>>()

        // Open chat action
        actions.add(
            AccessibilityAction(R.id.action_chat_open, "Open Chat") { chat ->
                listener?.onAccessibilityAction(R.id.action_chat_open, chat) ?: false
            },
        )

        // Pin / Unpin chat action
        val pinId = if (item.isPinned) R.id.action_chat_unpin else R.id.action_chat_pin
        val pinLabel = if (item.isPinned) "Unpin Chat" else "Pin Chat"
        actions.add(
            AccessibilityAction(pinId, pinLabel) { chat ->
                listener?.onAccessibilityAction(pinId, chat) ?: false
            },
        )

        // Mute / Unmute chat action
        val muteId = if (item.isMuted) R.id.action_chat_unmute else R.id.action_chat_mute
        val muteLabel = if (item.isMuted) "Unmute Notifications" else "Mute Notifications"
        actions.add(
            AccessibilityAction(muteId, muteLabel) { chat ->
                listener?.onAccessibilityAction(muteId, chat) ?: false
            },
        )

        // Archive / Unarchive chat action
        val archiveId = if (item.isArchived) R.id.action_chat_unarchive else R.id.action_chat_archive
        val archiveLabel = if (item.isArchived) "Unarchive Chat" else "Archive Chat"
        actions.add(
            AccessibilityAction(archiveId, archiveLabel) { chat ->
                listener?.onAccessibilityAction(archiveId, chat) ?: false
            },
        )

        return actions
    }
}

/**
 * Default action provider for [MessageModel].
 */
class DefaultMessageActionProvider : AccessibilityActionProvider<MessageModel> {
    private fun MutableList<AccessibilityAction<MessageModel>>.addMessageAction(
        @IdRes id: Int,
        label: String,
        listener: AccessibilityActionListener<MessageModel>?,
    ) {
        add(
            AccessibilityAction(id, label) { msg ->
                listener?.onAccessibilityAction(id, msg) ?: false
            },
        )
    }

    override fun getActions(
        item: MessageModel,
        listener: AccessibilityActionListener<MessageModel>?,
    ): List<AccessibilityAction<MessageModel>> {
        val actions = mutableListOf<AccessibilityAction<MessageModel>>()

        // Reply to message
        actions.addMessageAction(R.id.action_message_reply, "Reply to Message", listener)

        // Jump to quoted message (when this message is a reply)
        if (item.replyToMessageId != 0L) {
            actions.addMessageAction(R.id.action_message_jump_to_quoted, "Jump to Quoted Message", listener)
        }

        // React to message
        actions.addMessageAction(R.id.action_message_react, "React to Message", listener)

        // Copy text (if message contains text)
        if (item.text.isNotBlank()) {
            actions.addMessageAction(R.id.action_message_copy, "Copy Text", listener)
        }

        // Delete message
        actions.addMessageAction(R.id.action_message_delete, "Delete Message", listener)

        // Voice message actions
        if (item.mediaType == MediaType.VOICE) {
            actions.addMessageAction(R.id.action_message_transcribe, "Transcribe Voice Message", listener)
            actions.addMessageAction(R.id.action_message_play_voice, "Play Voice Note", listener)
        }

        // Open a link in the message (if it contains one)
        if (MessageEntities.hasUrl(item)) {
            actions.addMessageAction(R.id.action_message_open_link, "Open Link", listener)
        }

        // Pin / Unpin message
        val pinId = if (item.isPinned) R.id.action_message_unpin else R.id.action_message_pin
        val pinLabel = if (item.isPinned) "Unpin Message" else "Pin Message"
        actions.addMessageAction(pinId, pinLabel, listener)

        return actions
    }
}

/**
 * Default action provider for [MessageSearchResult].
 */
class DefaultSearchResultActionProvider : AccessibilityActionProvider<MessageSearchResult> {
    override fun getActions(
        item: MessageSearchResult,
        listener: AccessibilityActionListener<MessageSearchResult>?,
    ): List<AccessibilityAction<MessageSearchResult>> {
        val actions = mutableListOf<AccessibilityAction<MessageSearchResult>>()

        actions.add(
            AccessibilityAction(R.id.action_search_jump, "Jump to Message") { searchResult ->
                listener?.onAccessibilityAction(R.id.action_search_jump, searchResult) ?: false
            },
        )

        return actions
    }
}

/**
 * Centralized application-wide accessibility action manager.
 */
object AccessibilityActionManager {
    private const val TAG = "AccessibilityActionManager"
    private val providers = ConcurrentHashMap<Class<*>, AccessibilityActionProvider<*>>()

    init {
        registerDefaultProviders()
    }

    fun registerDefaultProviders() {
        registerProvider(ChatModel::class.java, DefaultChatActionProvider())
        registerProvider(MessageModel::class.java, DefaultMessageActionProvider())
        registerProvider(MessageSearchResult::class.java, DefaultSearchResultActionProvider())
    }

    fun <T : Any> registerProvider(
        clazz: Class<T>,
        provider: AccessibilityActionProvider<T>,
    ) {
        providers[clazz] = provider
    }

    fun <T : Any> unregisterProvider(clazz: Class<T>) {
        providers.remove(clazz)
    }

    fun resetProviders() {
        providers.clear()
        registerDefaultProviders()
    }

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getProvider(clazz: Class<T>): AccessibilityActionProvider<T>? {
        return providers[clazz] as? AccessibilityActionProvider<T>
    }

    private class BoundActionState(
        var item: Any? = null,
        var entityClass: Class<*>? = null,
        var listener: AccessibilityActionListener<Any>? = null,
        var extraActions: List<AccessibilityAction<Any>> = emptyList(),
    )

    private class LazyAccessibilityActionDelegate(
        private val state: BoundActionState,
    ) : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat,
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            val item = state.item ?: return
            val entityClass = state.entityClass ?: return
            val actions = resolveActions(entityClass, item, state.listener) + state.extraActions
            for (action in actions) {
                info.addAction(
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat(action.id, action.label),
                )
            }
        }

        override fun performAccessibilityAction(
            host: View,
            action: Int,
            args: Bundle?,
        ): Boolean {
            val item = state.item
            val entityClass = state.entityClass
            val matched =
                if (item != null && entityClass != null) {
                    (resolveActions(entityClass, item, state.listener) + state.extraActions).find { it.id == action }
                } else {
                    null
                }
            return if (matched != null && item != null) {
                dispatchAction(matched, item)
            } else {
                super.performAccessibilityAction(host, action, args)
            }
        }
    }

    fun <T : Any> bindActions(
        view: View,
        item: T?,
        listener: AccessibilityActionListener<T>? = null,
    ) = bindActions(view, item, listener, emptyList())

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> bindActions(
        view: View,
        item: T?,
        listener: AccessibilityActionListener<T>?,
        extraActions: List<AccessibilityAction<T>>,
    ) {
        if (item == null) {
            clearActions(view)
            return
        }

        val typedListener = listener as? AccessibilityActionListener<Any>
        val typedExtras = extraActions as List<AccessibilityAction<Any>>
        val existingState = view.getTag(R.id.tag_accessibility_action_state) as? BoundActionState
        if (existingState != null) {
            existingState.item = item
            existingState.entityClass = item::class.java
            existingState.listener = typedListener
            existingState.extraActions = typedExtras
            return
        }

        val state =
            BoundActionState(
                item = item,
                entityClass = item::class.java,
                listener = typedListener,
                extraActions = typedExtras,
            )
        try {
            ViewCompat.setAccessibilityDelegate(view, LazyAccessibilityActionDelegate(state))
            view.setTag(R.id.tag_accessibility_action_state, state)
        } catch (e: Exception) {
            AdbReporter.reportError(TAG, "Failed to install accessibility delegate on view", e)
        }
    }

    fun clearActions(view: View) {
        val state = view.getTag(R.id.tag_accessibility_action_state) as? BoundActionState ?: return
        state.item = null
        state.entityClass = null
        state.listener = null
        state.extraActions = emptyList()
    }

    @Suppress("UNCHECKED_CAST")
    private fun resolveActions(
        entityClass: Class<*>,
        item: Any,
        listener: AccessibilityActionListener<Any>?,
    ): List<AccessibilityAction<Any>> {
        val provider = providers[entityClass] as? AccessibilityActionProvider<Any>
        return if (provider == null) {
            emptyList()
        } else {
            try {
                provider.getActions(item, listener)
            } catch (e: Exception) {
                AdbReporter.reportError(TAG, "Failed to resolve actions for item $item", e)
                emptyList()
            }
        }
    }

    private fun <T : Any> dispatchAction(
        action: AccessibilityAction<T>,
        item: T,
    ): Boolean {
        return try {
            AdbReporter.reportInfo(TAG, "Dispatched action ${action.id} (${action.label}) for item: $item")
            val result = action.perform(item)
            if (!result) {
                AdbReporter.reportWarning(TAG, "Action ${action.id} (${action.label}) returned false")
            }
            result
        } catch (e: Exception) {
            AdbReporter.reportError(TAG, "Error executing accessibility action ${action.id} (${action.label})", e)
            false
        }
    }
}
