package com.teleflip.app.telegram

import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.FolderUnreadCount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicLong

/**
 * Chat-folder assign/toggle/create/edit/delete/reorder and
 * folder chat-list loading, extracted verbatim from
 * TelegramManager (CODE-01 slice 83). TelegramManager keeps
 * delegating stubs; the coroutine scope, TDLib client lookup,
 * query sender, operation-error reporter, the shared folder /
 * chat StateFlows, chat map, in-flight set, main-list position
 * lookup/setter and chat-batch dispatcher arrive as seams so
 * behaviour is unchanged. Slice 104 moved the folder-update
 * cluster (loadChatFolders, handleUpdateChatFolders,
 * handleChatFolderReceived, handleUpdateUnreadChatCount) here
 * too; the folder-received seam became an internal call.
 */
@Suppress("LongParameterList")
class ChatFoldersFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val reportOperationError: (String) -> Unit,
    private val chatFolders: MutableStateFlow<List<ChatFolderModel>>,
    private val folderChatIds: MutableStateFlow<Map<Int, List<Long>>>,
    private val folderUnreadCounts: MutableStateFlow<Map<Int, FolderUnreadCount>>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val mutateAllChats: ((ChatModel) -> ChatModel) -> Boolean,
    private val folderLoadsInFlight: MutableSet<Int>,
    private val mainChatListPosition: () -> Int,
    private val setMainChatListPosition: (Int) -> Unit,
    private val dispatchChatBatches: (LongArray, Boolean) -> Unit,
    private val activeFolderId: () -> Int? = { null },
    private val maxConcurrentMetadataFetches: Int = DEFAULT_METADATA_FETCH_CONCURRENCY,
) {
    private val metadataFetchSemaphore = Semaphore(maxConcurrentMetadataFetches.coerceAtLeast(1))
    private val metadataSyncGeneration = AtomicLong(0L)
    private val metadataSyncLock = Any()
    private var metadataSyncJob: Job? = null

    fun assignChatToFolder(
        chatId: Long,
        folderName: String,
    ) {
        scope.launch {
            try {
                val cleanName = folderName.trim()
                val folders = chatFolders.value
                if (cleanName.isEmpty()) {
                    for (model in folders.filter { chatId in it.includedChatIds }) {
                        toggleChatInFolderInternal(chatId, model.id, include = false)
                    }
                    mutateChat(chatId) { it.copy(folderName = "") }
                    return@launch
                }
                val target = folders.find { it.title.equals(cleanName, ignoreCase = true) }
                if (target != null) {
                    toggleChatInFolderInternal(chatId, target.id, include = true)
                } else {
                    val newModel = ChatFolderModel(id = 0, title = cleanName, includedChatIds = setOf(chatId))
                    createChatFolderInternal(newModel)
                }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not update chat folder")
            }
        }
    }

    /**
     * Toggles [chatId] membership in the single folder [folderId] without
     * modifying membership in any other custom folder.
     */
    fun toggleChatInFolder(
        chatId: Long,
        folderId: Int,
        include: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                toggleChatInFolderInternal(chatId, folderId, include)
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not update chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    fun setChatsInFolder(
        chatIds: Collection<Long>,
        folderId: Int,
        include: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val uniqueIds = chatIds.distinct()
        if (uniqueIds.isEmpty()) {
            onResult?.invoke(true, null)
            return
        }
        scope.launch {
            try {
                setChatsInFolderInternal(uniqueIds, folderId, include)
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not update chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    private suspend fun setChatsInFolderInternal(
        chatIds: List<Long>,
        folderId: Int,
        include: Boolean,
    ) {
        val idSet = chatIds.toSet()
        val currentFolder =
            runCatching { sendQuery(TdApi.GetChatFolder(folderId)) as TdApi.ChatFolder }
                .getOrElse {
                    val cached =
                        chatFolders.value.find { it.id == folderId }
                            ?: throw it
                    ChatFolderPolicy.toTdApi(cached)
                }
        if (include) {
            currentFolder.includedChatIds = (currentFolder.includedChatIds.toList() + chatIds).distinct().toLongArray()
            currentFolder.excludedChatIds = currentFolder.excludedChatIds.filter { it !in idSet }.toLongArray()
        } else {
            currentFolder.includedChatIds = currentFolder.includedChatIds.filter { it !in idSet }.toLongArray()
            currentFolder.pinnedChatIds = currentFolder.pinnedChatIds.filter { it !in idSet }.toLongArray()
            val rules = ChatFolderPolicy.fromTdApi(folderId, currentFolder).rules
            if (rules.hasAnyCategoryInclusion()) {
                currentFolder.excludedChatIds = (currentFolder.excludedChatIds.toList() + chatIds).distinct().toLongArray()
            }
        }
        sendQuery(TdApi.EditChatFolder(folderId, currentFolder))
        handleChatFolderReceived(currentFolder, folderId)
        loadFolderChats(folderId)
    }

    private suspend fun toggleChatInFolderInternal(
        chatId: Long,
        folderId: Int,
        include: Boolean,
    ) {
        val currentFolder =
            runCatching { sendQuery(TdApi.GetChatFolder(folderId)) as TdApi.ChatFolder }
                .getOrElse {
                    val cached =
                        chatFolders.value.find { it.id == folderId }
                            ?: throw it
                    ChatFolderPolicy.toTdApi(cached)
                }
        if (include) {
            currentFolder.includedChatIds = (currentFolder.includedChatIds.toList() + chatId).distinct().toLongArray()
            currentFolder.excludedChatIds = currentFolder.excludedChatIds.filter { it != chatId }.toLongArray()
        } else {
            currentFolder.includedChatIds = currentFolder.includedChatIds.filter { it != chatId }.toLongArray()
            currentFolder.pinnedChatIds = currentFolder.pinnedChatIds.filter { it != chatId }.toLongArray()
            val rules = ChatFolderPolicy.fromTdApi(folderId, currentFolder).rules
            if (rules.hasAnyCategoryInclusion()) {
                currentFolder.excludedChatIds = (currentFolder.excludedChatIds.toList() + chatId).distinct().toLongArray()
            }
        }
        sendQuery(TdApi.EditChatFolder(folderId, currentFolder))
        handleChatFolderReceived(currentFolder, folderId)
        loadFolderChats(folderId)
    }

    fun createChatFolder(
        model: ChatFolderModel,
        onResult: ((ChatFolderModel?, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val created = createChatFolderInternal(model)
                scope.launch(Dispatchers.Main) { onResult?.invoke(created, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not create chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(null, msg) }
            }
        }
    }

    private suspend fun createChatFolderInternal(model: ChatFolderModel): ChatFolderModel {
        val tdFolder = ChatFolderPolicy.toTdApi(model)
        val info = sendQuery(TdApi.CreateChatFolder(tdFolder)) as TdApi.ChatFolderInfo
        val created = model.copy(id = info.id, title = info.name?.text?.text?.trim().orEmpty().ifBlank { model.title.trim() })
        chatFolders.update { current ->
            if (current.any { it.id == info.id }) {
                current.map { if (it.id == info.id) created else it }
            } else {
                current + created
            }
        }
        runCatching { sendQuery(TdApi.GetChatFolder(info.id)) as? TdApi.ChatFolder }
            .getOrNull()
            ?.let { handleChatFolderReceived(it, info.id) }
        loadFolderChats(info.id)
        return chatFolders.value.find { it.id == info.id } ?: created
    }

    fun editChatFolder(
        model: ChatFolderModel,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val tdFolder = ChatFolderPolicy.toTdApi(model)
                val info = sendQuery(TdApi.EditChatFolder(model.id, tdFolder)) as? TdApi.ChatFolderInfo
                val updatedTitle = info?.name?.text?.text?.trim().orEmpty().ifBlank { model.title.trim() }
                val updated = model.copy(title = updatedTitle)
                chatFolders.update { current ->
                    current.map { if (it.id == model.id) updated else it }
                }
                runCatching { sendQuery(TdApi.GetChatFolder(model.id)) as? TdApi.ChatFolder }
                    .getOrNull()
                    ?.let { handleChatFolderReceived(it, model.id) }
                loadFolderChats(model.id)
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not update chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    /**
     * Deletes only the folder configuration; passes an empty `leaveChatIds`
     * array so member chats are never left or deleted.
     */
    fun deleteChatFolder(
        folderId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.DeleteChatFolder(folderId, longArrayOf()))
                chatFolders.update { current -> current.filterNot { it.id == folderId } }
                folderChatIds.update { current -> current - folderId }
                folderUnreadCounts.update { current -> current - folderId }
                mutateAllChats { chat ->
                    if (chat.folderPositions.containsKey(folderId)) {
                        chat.copy(folderPositions = chat.folderPositions - folderId)
                    } else {
                        chat
                    }
                }
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not delete chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    fun reorderChatFolders(
        folderIds: List<Int>,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.ReorderChatFolders(folderIds.toIntArray(), mainChatListPosition()))
                chatFolders.update { current ->
                    val byId = current.associateBy { it.id }
                    val reordered = folderIds.mapNotNull { byId[it] }
                    val remaining = current.filter { it.id !in folderIds }
                    reordered + remaining
                }
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not reorder chat folders"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    /**
     * Loads and syncs TDLib's authoritative [TdApi.ChatListFolder] for [folderId],
     * including chats beyond the initial main-list batch.
     */
    fun loadFolderChats(
        folderId: Int,
        limit: Int = 100,
        onComplete: (() -> Unit)? = null,
    ) {
        if (folderId <= 0 || tdClient() == null) {
            onComplete?.invoke()
            return
        }
        if (!folderLoadsInFlight.add(folderId)) {
            return
        }
        scope.launch {
            try {
                val chatList = TdApi.ChatListFolder(folderId)
                // LoadChats populates TDLib's folder chat list from DB/server;
                // a 404 error simply indicates all chats in this list are loaded.
                runCatching { sendQuery(TdApi.LoadChats(chatList, limit)) }
                val chatsObj = runCatching { sendQuery(TdApi.GetChats(chatList, limit)) }.getOrNull() as? TdApi.Chats
                if (chatsObj != null) {
                    val ids = chatsObj.chatIds.toList()
                    folderChatIds.update { current -> current + (folderId to ids) }
                    if (chatsObj.chatIds.isNotEmpty()) {
                        dispatchChatBatches(chatsObj.chatIds, true)
                    }
                }
            } finally {
                folderLoadsInFlight.remove(folderId)
                if (onComplete != null) {
                    scope.launch(Dispatchers.Main) { onComplete() }
                }
            }
        }
    }

    fun loadChatFolders() {
        if (tdClient() == null) return
        val folderIds = chatFolders.value.map { it.id }.filter { it > 0 }
        syncFolderMetadataBatch(folderIds)
        val selectedFolderId = activeFolderId()
        if (selectedFolderId != null && selectedFolderId in folderIds) {
            loadFolderChats(selectedFolderId)
        }
    }

    fun handleUpdateChatFolders(
        chatFolderInfos: Array<TdApi.ChatFolderInfo>?,
        mainChatListPos: Int = mainChatListPosition(),
    ) {
        if (chatFolderInfos == null) return
        setMainChatListPosition(mainChatListPos)
        val updatedFolders =
            chatFolders.updateAndGet { current ->
                val existingById = current.associateBy { it.id }
                buildList {
                    chatFolderInfos.forEach { info ->
                        val folderName = info.name?.text?.text?.trim().orEmpty()
                        if (folderName.isNotBlank()) {
                            val existing = existingById[info.id]
                            val merged =
                                existing?.copy(
                                    title = folderName,
                                    colorId = info.colorId,
                                    iconName = info.icon?.name.orEmpty().ifBlank { existing.iconName },
                                    isShareable = info.isShareable,
                                    hasMyInviteLinks = info.hasMyInviteLinks,
                                ) ?: ChatFolderModel(
                                    id = info.id,
                                    title = folderName,
                                    colorId = info.colorId,
                                    iconName = info.icon?.name.orEmpty(),
                                    isShareable = info.isShareable,
                                    hasMyInviteLinks = info.hasMyInviteLinks,
                                )
                            add(merged)
                        }
                    }
                }
            }
        val activeIds = updatedFolders.map { it.id }.toSet()
        folderChatIds.update { current -> current.filterKeys { it in activeIds } }
        folderUnreadCounts.update { current -> current.filterKeys { it in activeIds } }
        syncFolderMetadataBatch(updatedFolders.map { it.id })
        val selectedFolderId = activeFolderId()
        if (selectedFolderId != null && selectedFolderId > 0 && selectedFolderId in activeIds) {
            loadFolderChats(selectedFolderId)
        }
    }

    private fun syncFolderMetadataBatch(folderIds: List<Int>) {
        val validIds = folderIds.filter { it > 0 }.distinct()
        val generation = metadataSyncGeneration.incrementAndGet()
        synchronized(metadataSyncLock) {
            metadataSyncJob?.cancel()
            metadataSyncJob = null
            if (validIds.isEmpty() || tdClient() == null) return
            metadataSyncJob =
                scope.launch {
                    val fetched =
                        coroutineScope {
                            validIds
                                .map { folderId ->
                                    async {
                                        metadataFetchSemaphore.withPermit {
                                            runCatching {
                                                sendQuery(TdApi.GetChatFolder(folderId)) as? TdApi.ChatFolder
                                            }.getOrNull()?.let { folder -> folderId to folder }
                                        }
                                    }
                                }.awaitAll()
                                .filterNotNull()
                                .toMap()
                        }
                    if (fetched.isEmpty() || metadataSyncGeneration.get() != generation) return@launch
                    applyFetchedFoldersAtomically(fetched)
                }
        }
    }

    private fun applyFetchedFoldersAtomically(fetched: Map<Int, TdApi.ChatFolder>) {
        if (fetched.isEmpty()) return
        chatFolders.update { current ->
            var changed = false
            val updated =
                current.map { existing ->
                    val tdFolder = fetched[existing.id]
                    if (tdFolder != null) {
                        val parsed =
                            ChatFolderPolicy
                                .fromTdApi(existing.id, tdFolder, fallbackTitle = existing.title)
                                .copy(hasMyInviteLinks = existing.hasMyInviteLinks)
                        if (parsed != existing) changed = true
                        parsed
                    } else {
                        existing
                    }
                }
            if (changed) updated else current
        }
    }

    fun handleChatFolderReceived(
        folder: TdApi.ChatFolder,
        folderId: Int? = null,
    ) {
        val title = folder.name?.text?.text?.trim().orEmpty()
        chatFolders.update { current ->
            val idx =
                when {
                    folderId != null -> current.indexOfFirst { it.id == folderId }
                    title.isNotBlank() -> current.indexOfFirst { it.title.equals(title, ignoreCase = true) }
                    else -> -1
                }
            if (idx < 0) return@update current
            val existing = current[idx]
            val parsed =
                ChatFolderPolicy
                    .fromTdApi(existing.id, folder, fallbackTitle = existing.title)
                    // TdApi.ChatFolder has no hasMyInviteLinks
                    // (it lives on ChatFolderInfo), so carry
                    // the known value over instead of
                    // resetting it on every folder reload.
                    .copy(hasMyInviteLinks = existing.hasMyInviteLinks)
            if (parsed == existing) return@update current
            current.toMutableList().apply { this[idx] = parsed }
        }
    }

    /** Account switch: cancel any in-flight folder metadata hydration batch. */
    fun resetForAccountSwitch() {
        metadataSyncGeneration.incrementAndGet()
        synchronized(metadataSyncLock) {
            metadataSyncJob?.cancel()
            metadataSyncJob = null
        }
    }

    fun handleUpdateUnreadChatCount(update: TdApi.UpdateUnreadChatCount) {
        val folderList = update.chatList as? TdApi.ChatListFolder ?: return
        val folderId = folderList.chatFolderId
        if (folderId <= 0) return
        val count =
            FolderUnreadCount(
                totalCount = update.totalCount.coerceAtLeast(0),
                unreadCount = update.unreadCount.coerceAtLeast(0),
                unreadUnmutedCount = update.unreadUnmutedCount.coerceAtLeast(0),
                markedAsUnreadCount = update.markedAsUnreadCount.coerceAtLeast(0),
                markedAsUnreadUnmutedCount = update.markedAsUnreadUnmutedCount.coerceAtLeast(0),
            )
        folderUnreadCounts.update { current -> current + (folderId to count) }
    }

    fun checkChatFolderInviteLink(
        inviteLink: String,
        onResult: (Result<TdApi.ChatFolderInviteLinkInfo>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    sendQuery(TdApi.CheckChatFolderInviteLink(inviteLink)) as TdApi.ChatFolderInviteLinkInfo
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun addChatFolderByInviteLink(
        inviteLink: String,
        chatIds: LongArray,
        onResult: (Result<Unit>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    sendQuery(TdApi.AddChatFolderByInviteLink(inviteLink, chatIds))
                    if (chatIds.isNotEmpty()) {
                        dispatchChatBatches(chatIds, true)
                    }
                    loadChatFolders()
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun getChatFolderNewChats(
        folderId: Int,
        onResult: (Result<List<Long>>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    val chats = sendQuery(TdApi.GetChatFolderNewChats(folderId)) as TdApi.Chats
                    chats.chatIds?.toList().orEmpty()
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun getChatsForChatFolderInviteLink(
        folderId: Int,
        onResult: (Result<List<Long>>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    val chats = sendQuery(TdApi.GetChatsForChatFolderInviteLink(folderId)) as TdApi.Chats
                    chats.chatIds?.toList().orEmpty()
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun createChatFolderInviteLink(
        folderId: Int,
        name: String,
        chatIds: LongArray,
        onResult: (Result<TdApi.ChatFolderInviteLink>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    val link = sendQuery(TdApi.CreateChatFolderInviteLink(folderId, name, chatIds)) as TdApi.ChatFolderInviteLink
                    chatFolders.update { current ->
                        current.map {
                            if (it.id == folderId) it.copy(isShareable = true, hasMyInviteLinks = true) else it
                        }
                    }
                    link
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun getChatFolderInviteLinks(
        folderId: Int,
        onResult: (Result<List<TdApi.ChatFolderInviteLink>>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    val links = sendQuery(TdApi.GetChatFolderInviteLinks(folderId)) as TdApi.ChatFolderInviteLinks
                    links.inviteLinks.orEmpty().filterNotNull()
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun editChatFolderInviteLink(
        folderId: Int,
        inviteLink: String,
        name: String,
        chatIds: LongArray,
        onResult: (Result<TdApi.ChatFolderInviteLink>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    sendQuery(TdApi.EditChatFolderInviteLink(folderId, inviteLink, name, chatIds)) as TdApi.ChatFolderInviteLink
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    fun deleteChatFolderInviteLink(
        folderId: Int,
        inviteLink: String,
        onResult: (Result<Unit>) -> Unit,
    ) {
        scope.launch {
            val result =
                runCatching {
                    sendQuery(TdApi.DeleteChatFolderInviteLink(folderId, inviteLink))
                    Unit
                }
            scope.launch(Dispatchers.Main) { onResult(result) }
        }
    }

    companion object {
        const val DEFAULT_METADATA_FETCH_CONCURRENCY = 4
    }
}
