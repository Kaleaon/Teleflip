package com.teleflip.app.telegram

import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPosition
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PinnedBannerPolicy
import com.teleflip.app.model.PinnedMessagePreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Chat-pin and message-pin toggling with optimistic local state
 * and rollback on server refusal, extracted verbatim from
 * TelegramManager (CODE-01 slice 95). TelegramManager keeps
 * delegating stubs; the scope, TDLib client provider, chat map
 * (by reference, so synchronized blocks guard the same object),
 * chat/folder/message state flows, chat-list sorter, and
 * operation-error reporting arrive as seams so behaviour is
 * unchanged.
 */
class PinFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val chatFolders: MutableStateFlow<List<ChatFolderModel>>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val mutateChat: (Long, Boolean, (ChatModel) -> ChatModel) -> Boolean,
    private val reportOperationError: (String) -> Unit,
    private val pinnedPreviewCache: PinnedPreviewCache? = null,
) {
    private fun ChatListTarget.toTdApiChatList(): TdApi.ChatList =
        when (this) {
            is ChatListTarget.Main -> TdApi.ChatListMain()
            is ChatListTarget.Archive -> TdApi.ChatListArchive()
            is ChatListTarget.Folder -> TdApi.ChatListFolder(folderId)
        }

    private fun applyMainOrArchivePin(
        chatId: Long,
        pinned: Boolean,
    ) {
        mutateChat(chatId, true) { it.copy(isPinned = pinned) }
    }

    private fun applyFolderPin(
        chatId: Long,
        folderId: Int,
        pinned: Boolean,
    ) {
        mutateChat(chatId, false) { existing ->
            val existingPos = existing.folderPositions[folderId]
            val order =
                when {
                    existingPos != null && existingPos.order > 0L -> existingPos.order
                    existing.order > 0L -> existing.order
                    existing.lastMessageDate > 0L -> existing.lastMessageDate
                    else -> 1L
                }
            val updatedPositions =
                existing.folderPositions.toMutableMap().apply {
                    put(folderId, ChatFolderPosition(order = order, isPinned = pinned))
                }
            existing.copy(folderPositions = updatedPositions)
        }
        chatFolders.update { folders ->
            folders.map { folder ->
                if (folder.id == folderId) {
                    val updatedPinned =
                        if (pinned) {
                            if (chatId in folder.pinnedChatIds) folder.pinnedChatIds else listOf(chatId) + folder.pinnedChatIds
                        } else {
                            folder.pinnedChatIds.filter { it != chatId }
                        }
                    folder.copy(pinnedChatIds = updatedPinned)
                } else {
                    folder
                }
            }
        }
    }

    private fun rollbackFolderPin(
        chatId: Long,
        folderId: Int,
        previousPosition: ChatFolderPosition?,
        previousPinnedChatIds: List<Long>?,
    ) {
        mutateChat(chatId, false) { existing ->
            val updatedPositions =
                existing.folderPositions.toMutableMap().apply {
                    if (previousPosition != null) {
                        put(folderId, previousPosition)
                    } else {
                        remove(folderId)
                    }
                }
            existing.copy(folderPositions = updatedPositions)
        }
        if (previousPinnedChatIds != null) {
            chatFolders.update { folders ->
                folders.map { folder ->
                    if (folder.id == folderId) folder.copy(pinnedChatIds = previousPinnedChatIds) else folder
                }
            }
        }
    }

    fun toggleChatPin(
        chatId: Long,
        currentPinned: Boolean,
        chatList: ChatListTarget = ChatListTarget.Main,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newValue = !currentPinned
        val previousFolderPosition =
            if (chatList is ChatListTarget.Folder) {
                synchronized(chatMap) { chatMap[chatId]?.folderPositions?.get(chatList.folderId) }
            } else {
                null
            }
        val previousFolderPinnedIds =
            if (chatList is ChatListTarget.Folder) {
                chatFolders.value.find { it.id == chatList.folderId }?.pinnedChatIds
            } else {
                null
            }

        when (chatList) {
            is ChatListTarget.Folder -> applyFolderPin(chatId, chatList.folderId, newValue)
            is ChatListTarget.Main, is ChatListTarget.Archive -> applyMainOrArchivePin(chatId, newValue)
        }

        val client = tdClient()
        if (client == null) {
            onResult?.invoke(newValue)
            return
        }

        val request =
            TdApi.ToggleChatIsPinned().apply {
                this.chatList = chatList.toTdApiChatList()
                this.chatId = chatId
                this.isPinned = newValue
            }
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                when (chatList) {
                    is ChatListTarget.Folder ->
                        rollbackFolderPin(chatId, chatList.folderId, previousFolderPosition, previousFolderPinnedIds)
                    is ChatListTarget.Main, is ChatListTarget.Archive ->
                        applyMainOrArchivePin(chatId, currentPinned)
                }
            }
            if (onResult != null) {
                val finalPinned = if (result is TdApi.Ok) newValue else currentPinned
                try {
                    scope.launch(Dispatchers.Main) { onResult.invoke(finalPinned) }
                } catch (e: Throwable) {
                    onResult.invoke(finalPinned)
                }
            }
        }
    }

    fun setChatsPinned(
        chatIds: Collection<Long>,
        pin: Boolean,
        chatList: ChatListTarget = ChatListTarget.Main,
        onResult: (succeeded: Int, failed: Int, firstError: String?) -> Unit,
    ) {
        val uniqueIds = chatIds.distinct()
        if (uniqueIds.isEmpty()) {
            onResult(0, 0, null)
            return
        }
        val remaining = AtomicInteger(uniqueIds.size)
        val succeeded = AtomicInteger(0)
        val failed = AtomicInteger(0)
        val firstError = AtomicReference<String?>(null)

        fun finishIfDone() {
            if (remaining.decrementAndGet() == 0) {
                val okCount = succeeded.get()
                val failCount = failed.get()
                val errMsg = firstError.get()
                try {
                    scope.launch(Dispatchers.Main) { onResult(okCount, failCount, errMsg) }
                } catch (_: Throwable) {
                    onResult(okCount, failCount, errMsg)
                }
            }
        }

        for (chatId in uniqueIds) {
            sendBatchPinForChat(
                chatId = chatId,
                pin = pin,
                chatList = chatList,
                succeeded = succeeded,
                failed = failed,
                firstError = firstError,
                onOneFinished = ::finishIfDone,
            )
        }
    }

    private fun sendBatchPinForChat(
        chatId: Long,
        pin: Boolean,
        chatList: ChatListTarget,
        succeeded: AtomicInteger,
        failed: AtomicInteger,
        firstError: AtomicReference<String?>,
        onOneFinished: () -> Unit,
    ) {
        val folderId = (chatList as? ChatListTarget.Folder)?.folderId
        val previousFolderPosition =
            folderId?.let { id -> synchronized(chatMap) { chatMap[chatId]?.folderPositions?.get(id) } }
        val previousFolderPinnedIds =
            folderId?.let { id -> chatFolders.value.find { it.id == id }?.pinnedChatIds }
        when (chatList) {
            is ChatListTarget.Folder -> applyFolderPin(chatId, chatList.folderId, pin)
            is ChatListTarget.Main, is ChatListTarget.Archive -> applyMainOrArchivePin(chatId, pin)
        }
        val client = tdClient()
        if (client == null) {
            succeeded.incrementAndGet()
            onOneFinished()
            return
        }
        val request =
            TdApi.ToggleChatIsPinned().apply {
                this.chatList = chatList.toTdApiChatList()
                this.chatId = chatId
                this.isPinned = pin
            }
        client.send(request) { result ->
            if (result is TdApi.Ok) {
                succeeded.incrementAndGet()
            } else {
                failed.incrementAndGet()
                val err = (result as? TdApi.Error)?.message
                if (!err.isNullOrBlank()) {
                    firstError.compareAndSet(null, err)
                    reportOperationError(err)
                }
                when (chatList) {
                    is ChatListTarget.Folder ->
                        rollbackFolderPin(chatId, chatList.folderId, previousFolderPosition, previousFolderPinnedIds)
                    is ChatListTarget.Main, is ChatListTarget.Archive ->
                        applyMainOrArchivePin(chatId, !pin)
                }
            }
            onOneFinished()
        }
    }

    private fun applyMainOrArchivePinnedOrder(orderedIds: List<Long>) {
        if (orderedIds.isEmpty()) return
        val maxExistingOrder =
            synchronized(chatMap) {
                orderedIds.mapNotNull { chatMap[it]?.order }.maxOrNull() ?: 0L
            }
        val topOrder = maxOf(maxExistingOrder, orderedIds.size.toLong())
        orderedIds.forEachIndexed { index, chatId ->
            val targetOrder = topOrder - index
            mutateChat(chatId, true) { it.copy(isPinned = true, order = targetOrder) }
        }
    }

    private fun rollbackMainOrArchivePinnedOrder(previousState: Map<Long, Pair<Boolean, Long>>) {
        previousState.forEach { (chatId, state) ->
            mutateChat(chatId, true) { it.copy(isPinned = state.first, order = state.second) }
        }
    }

    private fun applyFolderPinnedOrder(
        folderId: Int,
        orderedIds: List<Long>,
    ) {
        if (orderedIds.isNotEmpty()) {
            val maxExistingOrder =
                synchronized(chatMap) {
                    orderedIds.mapNotNull { chatMap[it]?.folderPositions?.get(folderId)?.order }.maxOrNull() ?: 0L
                }
            val topOrder = maxOf(maxExistingOrder, orderedIds.size.toLong())
            orderedIds.forEachIndexed { index, chatId ->
                val targetOrder = topOrder - index
                mutateChat(chatId, false) { existing ->
                    val updatedPositions =
                        existing.folderPositions.toMutableMap().apply {
                            put(folderId, ChatFolderPosition(order = targetOrder, isPinned = true))
                        }
                    existing.copy(folderPositions = updatedPositions)
                }
            }
        }
        chatFolders.update { folders ->
            folders.map { folder ->
                if (folder.id == folderId) folder.copy(pinnedChatIds = orderedIds) else folder
            }
        }
    }

    private fun rollbackFolderPinnedOrder(
        folderId: Int,
        previousPositions: Map<Long, ChatFolderPosition?>,
        previousPinnedChatIds: List<Long>?,
    ) {
        previousPositions.forEach { (chatId, previousPosition) ->
            mutateChat(chatId, false) { existing ->
                val updatedPositions =
                    existing.folderPositions.toMutableMap().apply {
                        if (previousPosition != null) {
                            put(folderId, previousPosition)
                        } else {
                            remove(folderId)
                        }
                    }
                existing.copy(folderPositions = updatedPositions)
            }
        }
        if (previousPinnedChatIds != null) {
            chatFolders.update { folders ->
                folders.map { folder ->
                    if (folder.id == folderId) folder.copy(pinnedChatIds = previousPinnedChatIds) else folder
                }
            }
        }
    }

    private fun dispatchSetPinnedResult(
        onResult: ((Boolean, String?) -> Unit)?,
        success: Boolean,
        errorMessage: String?,
    ) {
        if (onResult == null) return
        try {
            scope.launch(Dispatchers.Main) { onResult.invoke(success, errorMessage) }
        } catch (e: Throwable) {
            onResult.invoke(success, errorMessage)
        }
    }

    fun setPinnedChats(
        chatList: ChatListTarget,
        chatIds: List<Long>,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val orderedIds = chatIds.distinct()
        val previousMainOrArchiveState: Map<Long, Pair<Boolean, Long>> =
            if (chatList is ChatListTarget.Main || chatList is ChatListTarget.Archive) {
                synchronized(chatMap) {
                    orderedIds.mapNotNull { id ->
                        chatMap[id]?.let { chat -> id to (chat.isPinned to chat.order) }
                    }.toMap()
                }
            } else {
                emptyMap()
            }
        val previousFolderPositions: Map<Long, ChatFolderPosition?> =
            if (chatList is ChatListTarget.Folder) {
                synchronized(chatMap) {
                    orderedIds.associateWith { id -> chatMap[id]?.folderPositions?.get(chatList.folderId) }
                }
            } else {
                emptyMap()
            }
        val previousFolderPinnedIds =
            if (chatList is ChatListTarget.Folder) {
                chatFolders.value.find { it.id == chatList.folderId }?.pinnedChatIds
            } else {
                null
            }

        when (chatList) {
            is ChatListTarget.Folder -> applyFolderPinnedOrder(chatList.folderId, orderedIds)
            is ChatListTarget.Main, is ChatListTarget.Archive -> applyMainOrArchivePinnedOrder(orderedIds)
        }

        val client = tdClient()
        if (client == null) {
            onResult?.invoke(true, null)
            return
        }

        val request = TdApi.SetPinnedChats(chatList.toTdApiChatList(), orderedIds.toLongArray())
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                when (chatList) {
                    is ChatListTarget.Folder ->
                        rollbackFolderPinnedOrder(chatList.folderId, previousFolderPositions, previousFolderPinnedIds)
                    is ChatListTarget.Main, is ChatListTarget.Archive ->
                        rollbackMainOrArchivePinnedOrder(previousMainOrArchiveState)
                }
                dispatchSetPinnedResult(onResult, success = false, errorMessage = result.message)
            } else {
                dispatchSetPinnedResult(onResult, success = true, errorMessage = null)
            }
        }
    }

    private fun updateLocalPinnedState(
        chatId: Long,
        messageId: Long,
        newPinned: Boolean,
    ) {
        messages.update { current ->
            val chatMsgs =
                (current[chatId] ?: emptyList()).map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(isPinned = newPinned)
                    } else {
                        msg
                    }
                }
            current + (chatId to chatMsgs)
        }

        mutateChat(chatId, false) { existing ->
            val currentPinnedIds = existing.getEffectivePinnedMessageIds()
            val newPinnedIds =
                if (newPinned) {
                    if (currentPinnedIds.contains(messageId)) currentPinnedIds else currentPinnedIds + messageId
                } else {
                    currentPinnedIds.filter { it != messageId }
                }
            val newPinnedSingleId = newPinnedIds.lastOrNull() ?: 0L
            existing.copy(
                pinnedMessageId = newPinnedSingleId,
                pinnedMessageIds = newPinnedIds,
            )
        }
    }

    fun togglePinMessage(
        chatId: Long,
        messageId: Long,
        currentPinned: Boolean,
        disableNotification: Boolean = false,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newPinned = !currentPinned
        val previousPreview = pinnedPreviewCache?.get(chatId, messageId)
        updateLocalPinnedState(chatId, messageId, newPinned)
        syncSinglePinnedPreview(chatId, messageId, newPinned, previousPreview = null)

        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            onResult?.invoke(newPinned)
            return
        }
        val request =
            if (newPinned) {
                TdApi.PinChatMessage().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.disableNotification = disableNotification
                }
            } else {
                TdApi.UnpinChatMessage(chatId, messageId)
            }
        client.send(request) { result ->
            if (result is TdApi.Ok) {
                updateLocalPinnedState(chatId, messageId, newPinned)
                syncSinglePinnedPreview(chatId, messageId, newPinned, previousPreview = null)
            } else if (result is TdApi.Error) {
                reportOperationError(result.message)
                // The server refused the pin change: roll the optimistic
                // local state back, so the UI never shows a pin the
                // server does not have (same rule toggleChatPin
                // already applies to chat pins).
                updateLocalPinnedState(chatId, messageId, currentPinned)
                syncSinglePinnedPreview(chatId, messageId, currentPinned, previousPreview = previousPreview)
            }
            if (onResult != null) {
                try {
                    scope.launch(Dispatchers.Main) { onResult.invoke(if (result is TdApi.Ok) newPinned else currentPinned) }
                } catch (e: Throwable) {
                    onResult.invoke(if (result is TdApi.Ok) newPinned else currentPinned)
                }
            }
        }
    }

    fun unpinAllMessages(
        chatId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val previousChatPinnedIds = synchronized(chatMap) { chatMap[chatId]?.getEffectivePinnedMessageIds().orEmpty() }
        val previousChatPinnedSingleId = synchronized(chatMap) { chatMap[chatId]?.pinnedMessageId ?: 0L }
        val previousLoadedPinnedIds =
            messages.value[chatId]
                .orEmpty()
                .filter { it.isPinned }
                .map { it.id }
                .toSet()
        val previousPreviews = pinnedPreviewCache?.getAllForChat(chatId).orEmpty()

        clearLocalPinnedMessages(chatId)
        pinnedPreviewCache?.clearChat(chatId)

        val client = tdClient()
        if (client == null) {
            dispatchSetPinnedResult(onResult, success = true, errorMessage = null)
            return
        }

        val request = TdApi.UnpinAllChatMessages(chatId)
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                restoreLocalPinnedMessages(
                    chatId = chatId,
                    previousPinnedIds = previousChatPinnedIds,
                    previousPinnedSingleId = previousChatPinnedSingleId,
                    previousLoadedPinnedIds = previousLoadedPinnedIds,
                )
                pinnedPreviewCache?.restoreChat(chatId, previousPreviews)
                dispatchSetPinnedResult(onResult, success = false, errorMessage = result.message)
            } else {
                dispatchSetPinnedResult(onResult, success = true, errorMessage = null)
            }
        }
    }

    private fun syncSinglePinnedPreview(
        chatId: Long,
        messageId: Long,
        isPinned: Boolean,
        previousPreview: PinnedMessagePreview?,
    ) {
        val cache = pinnedPreviewCache ?: return
        if (isPinned) {
            val loaded = messages.value[chatId]?.find { it.id == messageId }
            val preview = loaded?.let { PinnedBannerPolicy.previewFromMessage(it) } ?: previousPreview
            if (preview != null) {
                cache.put(chatId, preview)
            }
        } else {
            cache.remove(chatId, messageId)
        }
    }

    private fun clearLocalPinnedMessages(chatId: Long) {
        messages.update { current ->
            val chatMsgs = current[chatId] ?: return@update current
            if (chatMsgs.none { it.isPinned }) {
                current
            } else {
                current + (chatId to chatMsgs.map { if (it.isPinned) it.copy(isPinned = false) else it })
            }
        }
        mutateChat(chatId, false) { existing ->
            existing.copy(
                pinnedMessageId = 0L,
                pinnedMessageIds = emptyList(),
            )
        }
    }

    private fun restoreLocalPinnedMessages(
        chatId: Long,
        previousPinnedIds: List<Long>,
        previousPinnedSingleId: Long,
        previousLoadedPinnedIds: Set<Long>,
    ) {
        if (previousLoadedPinnedIds.isNotEmpty()) {
            messages.update { current ->
                val chatMsgs = current[chatId] ?: return@update current
                current + (
                    chatId to
                        chatMsgs.map { msg ->
                            if (msg.id in previousLoadedPinnedIds) msg.copy(isPinned = true) else msg
                        }
                )
            }
        }
        mutateChat(chatId, false) { existing ->
            existing.copy(
                pinnedMessageId = previousPinnedSingleId,
                pinnedMessageIds = previousPinnedIds,
            )
        }
    }
}
