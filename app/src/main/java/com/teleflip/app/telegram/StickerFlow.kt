package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.MediaSearchPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.itemsOrEmpty
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Stickers and saved GIFs (send by emoji/file/local image,
 * installed sets, custom-emoji fetch, local saved sticker/GIF
 * records, favorites, keyword search), extracted verbatim from
 * TelegramManager (CODE-01 slice 90). TelegramManager keeps
 * delegating stubs (the custom-emoji Companion delegates stay
 * there); context, prefs, scope, the TDLib client lookup, log
 * tag, message dispatch, send-options factory, file-download
 * request, file resolver, custom-emoji registration, and
 * operation-error reporting arrive as seams so behaviour is
 * unchanged. The saved-sticker/GIF prefs keys and in-memory
 * lists moved here with the cluster.
 */
@Suppress("LongParameterList")
class StickerFlow(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val tag: String,
    private val dispatchMessage: (TdApi.SendMessage) -> Unit,
    private val createSendOptions: (Boolean, TdApi.MessageSchedulingState?, Long) -> TdApi.MessageSendOptions,
    private val requestFileDownload: (Int, Int) -> Unit,
    private val resolveFile: (TdApi.File?, AutoDownloadMediaType) -> Pair<Int, String?>,
    private val registerCustomEmojiSticker: (String, StickerItem) -> Unit,
    private val reportOperationError: (String) -> Unit,
) {
    private val prefSavedStickersKey = "teleflip_saved_stickers"
    private val prefSavedGifsKey = "teleflip_saved_gifs"
    private val localSavedStickers = CopyOnWriteArrayList<StickerItem>()
    private val localSavedGifs = CopyOnWriteArrayList<SavedGifItem>()

    fun sendStickerEmoji(
        chatId: Long,
        stickerEmoji: String,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) {
        if (stickerEmoji.isBlank()) return
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        client.send(TdApi.GetStickers(TdApi.StickerTypeRegular(), stickerEmoji, 1, chatId)) { result ->
            val sticker = (result as? TdApi.Stickers)?.stickers?.firstOrNull()
            if (sticker != null) {
                sendSticker(
                    chatId,
                    sticker.sticker.id,
                    stickerEmoji,
                    disableNotification,
                    schedulingState,
                    replyToMessageId,
                    paidMessageStarCount,
                )
            } else {
                reportOperationError((result as? TdApi.Error)?.message ?: "No Telegram sticker found for $stickerEmoji")
            }
        }
    }

    fun sendLocalSticker(
        chatId: Long,
        filePath: String,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) {
        scope.launch {
            try {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(filePath, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Cannot read sticker image" }
                val options =
                    android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = com.teleflip.app.ui.calculateInSampleSize(bounds, 512, 512)
                    }
                val bitmap = android.graphics.BitmapFactory.decodeFile(filePath, options) ?: error("Cannot read sticker image")
                val scale = 512f / maxOf(bitmap.width, bitmap.height)
                val resized = android.graphics.Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
                val file = File.createTempFile("sticker_", ".webp", StorageManager.getCacheDirectory(context))
                try {
                    file.outputStream().use {
                        @Suppress("DEPRECATION")
                        check(resized.compress(android.graphics.Bitmap.CompressFormat.WEBP, 90, it)) { "Could not encode sticker" }
                    }
                } finally {
                    if (resized !== bitmap) resized.recycle()
                    bitmap.recycle()
                }
                dispatchMessage(
                    TdApi.SendMessage().apply {
                        this.chatId = chatId
                        this.options = createSendOptions(false, null, paidMessageStarCount)
                        if (replyToMessageId != 0L) {
                            replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
                        }
                        inputMessageContent =
                            TdApi.InputMessageSticker().apply {
                                sticker =
                                    TdApi.InputSticker().apply {
                                        this.sticker = TdApi.InputFileLocal(file.absolutePath)
                                        width = (bounds.outWidth * (512f / maxOf(bounds.outWidth, bounds.outHeight))).toInt().coerceAtLeast(1)
                                        height = (bounds.outHeight * (512f / maxOf(bounds.outWidth, bounds.outHeight))).toInt().coerceAtLeast(1)
                                    }
                                emoji = ""
                            }
                    },
                )
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not send sticker")
            }
        }
    }

    fun sendSticker(
        chatId: Long,
        stickerFileId: Int,
        emoji: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) {
        try {
            val inputSticker =
                TdApi.InputSticker().apply {
                    this.sticker = TdApi.InputFileId(stickerFileId)
                }
            val content =
                TdApi.InputMessageSticker().apply {
                    this.sticker = inputSticker
                    this.emoji = emoji
                }
            val req =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = content
                    this.options = createSendOptions(disableNotification, schedulingState, paidMessageStarCount)
                }
            dispatchMessage(req.withReplyTo(replyToMessageId))
        } catch (e: Exception) {
            Log.e(tag, "Failed to send sticker via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun loadInstalledStickers(onResult: (List<StickerSetModel>) -> Unit) {
        loadInstalledStickersOutcome { outcome -> onResult(outcome.itemsOrEmpty()) }
    }

    fun loadInstalledStickersOutcome(onResult: (ListLoadOutcome<List<StickerSetModel>>) -> Unit) {
        loadInstalledStickerSetsByTypeOutcome(TdApi.StickerTypeRegular(), onResult)
    }

    fun loadInstalledCustomEmojiSets(onResult: (List<StickerSetModel>) -> Unit) {
        loadInstalledStickerSetsByTypeOutcome(TdApi.StickerTypeCustomEmoji()) { outcome ->
            onResult(outcome.itemsOrEmpty())
        }
    }

    private fun loadInstalledStickerSetsByTypeOutcome(
        stickerType: TdApi.StickerType,
        onResult: (ListLoadOutcome<List<StickerSetModel>>) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED))
            return
        }
        try {
            client.send(TdApi.GetInstalledStickerSets(stickerType)) { obj ->
                when (obj) {
                    is TdApi.StickerSets -> {
                        val setIds = obj.sets.map { it.id }.toLongArray()
                        if (setIds.isEmpty()) {
                            scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Success(emptyList())) }
                        } else {
                            val resultSets = mutableListOf<StickerSetModel>()
                            fetchStickerSetsBounded(
                                client = client,
                                setIds = setIds,
                                onSet = { setObj ->
                                    synchronized(resultSets) {
                                        resultSets.add(mapStickerSet(setObj))
                                    }
                                },
                                onComplete = {
                                    val orderById = setIds.withIndex().associate { (index, id) -> id to index }
                                    val snapshot =
                                        synchronized(resultSets) {
                                            resultSets.sortedBy { orderById[it.id] ?: Int.MAX_VALUE }
                                        }
                                    scope.launch(Dispatchers.Main) {
                                        onResult(ListLoadOutcome.Success(snapshot))
                                    }
                                },
                            )
                        }
                    }
                    is TdApi.Error -> {
                        val reason = ListLoadErrorReason.fromTdError(obj.code, obj.message)
                        scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(reason)) }
                    }
                    else -> {
                        scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(ListLoadErrorReason.SERVER_ERROR)) }
                    }
                }
            }
        } catch (e: Exception) {
            val reason = ListLoadErrorReason.fromException(e)
            scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(reason)) }
        }
    }

    fun fetchCustomEmojiStickers(onResult: (List<StickerItem>) -> Unit) {
        val client = tdClient()
        val resultList = mutableListOf<StickerItem>()

        if (client == null) {
            onResult(emptyList())
            return
        }

        try {
            client.send(TdApi.GetRecentStickers(false)) { obj ->
                if (obj is TdApi.Stickers) {
                    var registeredRecent = 0
                    obj.stickers.filter { it.fullType is TdApi.StickerFullTypeCustomEmoji }.forEach { st ->
                        val customEmojiId = customEmojiIdOf(st)
                        val item = mapCustomEmojiSticker(st, "Custom Emoji $customEmojiId")
                        if (registeredRecent < MAX_RECENT_CUSTOM_EMOJI_REGISTRATIONS) {
                            registerCustomEmojiSticker("${ReactionMapper.CUSTOM_EMOJI_PREFIX}$customEmojiId", item)
                            registeredRecent++
                        }
                        synchronized(resultList) {
                            resultList.add(item)
                        }
                    }
                }
                client.send(TdApi.GetInstalledStickerSets(TdApi.StickerTypeCustomEmoji())) { setObj ->
                    val deliverResult = {
                        val finalItems = synchronized(resultList) { resultList.distinctBy { it.fileId } }
                        scope.launch(Dispatchers.Main) { onResult(finalItems) }
                    }
                    if (setObj is TdApi.StickerSets) {
                        val setIds = setObj.sets.map { it.id }.toLongArray()
                        fetchStickerSetsBounded(
                            client = client,
                            setIds = setIds,
                            onSet = { set ->
                                set.stickers.filter { it.fullType is TdApi.StickerFullTypeCustomEmoji }.forEach { st ->
                                    val item = mapCustomEmojiSticker(st, set.title)
                                    synchronized(resultList) {
                                        resultList.add(item)
                                    }
                                }
                            },
                            onComplete = { deliverResult() },
                        )
                    } else {
                        deliverResult()
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to fetch custom emoji stickers: ${e.message}")
            onResult(emptyList())
        }
    }

    fun getLocalSavedStickers(): List<StickerItem> {
        val set = prefs.getStringSet(prefSavedStickersKey, emptySet()) ?: emptySet()
        val list =
            set.mapNotNull { entry ->
                val parts = entry.split("::")
                if (parts.size < 4) return@mapNotNull null
                val it = parts.iterator()
                val id = it.next().toIntOrNull() ?: return@mapNotNull null
                val emoji = it.next()
                val path = it.next().ifBlank { null }
                val setName = it.next()
                StickerItem(id, emoji, path, setName)
            }
        return (localSavedStickers + list).distinctBy { it.fileId }
    }

    fun addLocalSavedSticker(item: StickerItem) {
        localSavedStickers.add(item)
        val currentSet = prefs.getStringSet(prefSavedStickersKey, emptySet())?.toMutableSet() ?: mutableSetOf()
        currentSet.add("${item.fileId}::${item.emoji}::${item.filePath.orEmpty()}::${item.setName}")
        prefs.edit().putStringSet(prefSavedStickersKey, currentSet).apply()
    }

    fun removeLocalSavedSticker(fileId: Int) {
        localSavedStickers.removeAll { it.fileId == fileId }
        val updatedSet =
            prefs
                .getStringSet(prefSavedStickersKey, emptySet())
                ?.filterTo(mutableSetOf()) { it.substringBefore("::").toIntOrNull() != fileId }
                ?: mutableSetOf()
        prefs.edit().putStringSet(prefSavedStickersKey, updatedSet).apply()
    }

    fun getLocalSavedGifs(): List<SavedGifItem> {
        val set = prefs.getStringSet(prefSavedGifsKey, emptySet()) ?: emptySet()
        val list =
            set.mapNotNull { entry ->
                val parts = entry.split("::")
                if (parts.size < 4) return@mapNotNull null
                val it = parts.iterator()
                val id = it.next().toIntOrNull() ?: return@mapNotNull null
                val path = it.next().ifBlank { null }
                val dur = it.next().toIntOrNull() ?: 0
                val caption = it.next()
                SavedGifItem(id, path, dur, caption)
            }
        return (localSavedGifs + list).distinctBy { it.fileId }
    }

    fun addLocalSavedGif(item: SavedGifItem) {
        localSavedGifs.add(item)
        val currentSet = prefs.getStringSet(prefSavedGifsKey, emptySet())?.toMutableSet() ?: mutableSetOf()
        currentSet.add("${item.fileId}::${item.filePath.orEmpty()}::${item.durationSeconds}::${item.caption}")
        prefs.edit().putStringSet(prefSavedGifsKey, currentSet).apply()
    }

    fun removeLocalSavedGif(fileId: Int) {
        localSavedGifs.removeAll { it.fileId == fileId }
        val updatedSet =
            prefs
                .getStringSet(prefSavedGifsKey, emptySet())
                ?.filterTo(mutableSetOf()) { it.substringBefore("::").toIntOrNull() != fileId }
                ?: mutableSetOf()
        prefs.edit().putStringSet(prefSavedGifsKey, updatedSet).apply()
    }

    fun saveSticker(
        fileId: Int,
        emoji: String = "",
        setName: String = "",
        filePath: String? = null,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val item = StickerItem(fileId, emoji, filePath, setName)
        addLocalSavedSticker(item)
        val client = tdClient()
        if (client != null && fileId > 0) {
            client.send(TdApi.AddFavoriteSticker(TdApi.InputFileId(fileId))) { result ->
                val success = result is TdApi.Ok
                scope.launch(Dispatchers.Main) { onResult?.invoke(success) }
            }
        } else {
            onResult?.invoke(true)
        }
    }

    fun saveGif(
        fileId: Int,
        duration: Int = 0,
        caption: String = "",
        filePath: String? = null,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val item = SavedGifItem(fileId, filePath, duration, caption)
        addLocalSavedGif(item)
        val client = tdClient()
        if (client != null && fileId > 0) {
            client.send(TdApi.AddSavedAnimation(TdApi.InputFileId(fileId))) { result ->
                val success = result is TdApi.Ok
                scope.launch(Dispatchers.Main) { onResult?.invoke(success) }
            }
        } else {
            onResult?.invoke(true)
        }
    }

    fun loadSavedStickers(onResult: (List<StickerItem>) -> Unit) {
        val client = tdClient()
        val localList = getLocalSavedStickers()
        if (client == null) {
            onResult(localList)
            return
        }
        client.send(TdApi.GetFavoriteStickers()) { obj ->
            val remoteList = mutableListOf<StickerItem>()
            if (obj is TdApi.Stickers) {
                for (st in obj.stickers) {
                    val path =
                        if (st.sticker.local.isDownloadingCompleted && st.sticker.local.path.isNotBlank()) {
                            st.sticker.local.path
                        } else {
                            null
                        }
                    remoteList.add(
                        StickerItem(
                            fileId = st.sticker.id,
                            emoji = st.emoji,
                            filePath = path,
                            setName = "Favorites",
                        ),
                    )
                }
            }
            val merged = (remoteList + localList).distinctBy { it.fileId }
            scope.launch(Dispatchers.Main) {
                onResult(merged)
            }
        }
    }

    fun loadSavedGifs(onResult: (List<SavedGifItem>) -> Unit) {
        val client = tdClient()
        val localList = getLocalSavedGifs()
        if (client == null) {
            onResult(localList)
            return
        }
        client.send(TdApi.GetSavedAnimations()) { obj ->
            val list = mutableListOf<SavedGifItem>()
            if (obj is TdApi.Animations) {
                for (anim in obj.animations) {
                    val file = anim.animation
                    val path =
                        if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) {
                            file.local.path
                        } else {
                            null
                        }
                    list.add(
                        SavedGifItem(
                            fileId = file.id,
                            filePath = path,
                            durationSeconds = anim.duration,
                            caption = anim.fileName.ifBlank { "GIF" },
                        ),
                    )
                }
            }
            val merged = (list + localList).distinctBy { it.fileId }
            scope.launch(Dispatchers.Main) {
                onResult(merged)
            }
        }
    }

    fun removeFavoriteSticker(
        fileId: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        removeLocalSavedSticker(fileId)
        val client = tdClient()
        if (client != null && fileId > 0) {
            client.send(TdApi.RemoveFavoriteSticker(TdApi.InputFileId(fileId))) { result ->
                val success = result is TdApi.Ok
                scope.launch(Dispatchers.Main) { onResult?.invoke(success) }
            }
        } else {
            onResult?.invoke(true)
        }
    }

    fun removeSavedGif(
        fileId: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        removeLocalSavedGif(fileId)
        val client = tdClient()
        if (client != null && fileId > 0) {
            client.send(TdApi.RemoveSavedAnimation(TdApi.InputFileId(fileId))) { result ->
                val success = result is TdApi.Ok
                scope.launch(Dispatchers.Main) { onResult?.invoke(success) }
            }
        } else {
            onResult?.invoke(true)
        }
    }

    fun getStickerSet(
        setId: Long,
        onResult: (Result<StickerSetModel>) -> Unit,
    ) {
        val client = tdClient()
        if (client == null || setId == 0L) {
            val message = if (client == null) TelegramCallbackErrors.notInitialized("StickerFlow") else "Invalid sticker pack"
            onResult(Result.failure(IllegalStateException(message)))
            return
        }
        client.send(TdApi.GetStickerSet(setId)) { obj ->
            val outcome =
                if (obj is TdApi.StickerSet) {
                    Result.success(mapStickerSet(obj))
                } else {
                    Result.failure(IllegalStateException((obj as? TdApi.Error)?.message ?: "Could not load sticker pack"))
                }
            scope.launch(Dispatchers.Main) { onResult(outcome) }
        }
    }

    fun searchStickerSet(
        name: String,
        onResult: (Result<StickerSetModel>) -> Unit,
    ) {
        val client = tdClient()
        val slug = name.trim()
        if (client == null || slug.isEmpty()) {
            val message = if (client == null) TelegramCallbackErrors.notInitialized("StickerFlow") else "Invalid sticker pack"
            onResult(Result.failure(IllegalStateException(message)))
            return
        }
        client.send(TdApi.SearchStickerSet(slug, false)) { obj ->
            val outcome =
                if (obj is TdApi.StickerSet) {
                    Result.success(mapStickerSet(obj))
                } else {
                    Result.failure(IllegalStateException((obj as? TdApi.Error)?.message ?: "Sticker pack not found"))
                }
            scope.launch(Dispatchers.Main) { onResult(outcome) }
        }
    }

    fun installStickerSet(
        setId: Long,
        onResult: (Result<Unit>) -> Unit,
    ) = changeStickerSet(setId, isInstalled = true, onResult = onResult)

    fun uninstallStickerSet(
        setId: Long,
        onResult: (Result<Unit>) -> Unit,
    ) = changeStickerSet(setId, isInstalled = false, onResult = onResult)

    private fun changeStickerSet(
        setId: Long,
        isInstalled: Boolean,
        onResult: (Result<Unit>) -> Unit,
    ) {
        val client = tdClient()
        if (client == null || setId == 0L) {
            val message = if (client == null) TelegramCallbackErrors.notInitialized("StickerFlow") else "Invalid sticker pack"
            onResult(Result.failure(IllegalStateException(message)))
            return
        }
        client.send(TdApi.ChangeStickerSet(setId, isInstalled, false)) { obj ->
            val outcome =
                if (obj is TdApi.Ok) {
                    Result.success(Unit)
                } else {
                    val fallback = if (isInstalled) "Could not install sticker pack" else "Could not uninstall sticker pack"
                    Result.failure(IllegalStateException((obj as? TdApi.Error)?.message ?: fallback))
                }
            scope.launch(Dispatchers.Main) { onResult(outcome) }
        }
    }

    /**
     * Keyword sticker search over public sticker sets (parity B4).
     * Results are plain stickers: sending one by file id works whether
     * or not its set is installed.
     */
    fun searchStickers(
        query: String,
        onResult: (List<StickerItem>) -> Unit,
    ) {
        searchStickersOutcome(query) { outcome -> onResult(outcome.itemsOrEmpty()) }
    }

    fun searchStickersOutcome(
        query: String,
        onResult: (ListLoadOutcome<List<StickerItem>>) -> Unit,
    ) {
        val normalized = MediaSearchPolicy.normalizeQuery(query)
        if (normalized.isEmpty()) {
            onResult(ListLoadOutcome.Success(emptyList()))
            return
        }
        val client = tdClient()
        if (client == null) {
            onResult(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED))
            return
        }
        val request =
            TdApi.SearchStickers(
                TdApi.StickerTypeRegular(),
                "",
                normalized,
                arrayOf("en"),
                0,
                MediaSearchPolicy.MAX_RESULTS,
            )
        try {
            client.send(request) { obj ->
                val outcome = mapSearchedStickersOutcome(obj)
                scope.launch(Dispatchers.Main) { onResult(outcome) }
            }
        } catch (e: Exception) {
            val reason = ListLoadErrorReason.fromException(e)
            scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(reason)) }
        }
    }

    /**
     * Keyword Unicode emoji search via TDLib's `searchEmojis`.
     */
    fun searchEmojis(
        query: String,
        onResult: (List<String>) -> Unit,
    ) {
        val client = tdClient()
        val normalized = MediaSearchPolicy.normalizeQuery(query)
        if (client == null || normalized.isEmpty()) {
            onResult(emptyList())
            return
        }
        val request = TdApi.SearchEmojis(normalized, arrayOf("en"))
        client.send(request) { obj ->
            val emojis = extractSearchEmojis(obj)
            scope.launch(Dispatchers.Main) { onResult(emojis) }
        }
    }
}

private const val MAX_CONCURRENT_STICKER_SET_FETCHES = 4
private const val MAX_RECENT_CUSTOM_EMOJI_REGISTRATIONS = 64

private fun TdApi.SendMessage.withReplyTo(replyToMessageId: Long): TdApi.SendMessage {
    if (replyToMessageId != 0L) {
        replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
    }
    return this
}

private fun mapStickerSet(setObj: TdApi.StickerSet): StickerSetModel {
    val title = setObj.title.orEmpty()
    val items =
        setObj.stickers.orEmpty().map { st ->
            val localPath = st.sticker?.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path
            StickerItem(
                fileId = st.sticker?.id ?: 0,
                emoji = st.emoji.orEmpty(),
                filePath = localPath,
                setName = title,
                customEmojiId = (st.fullType as? TdApi.StickerFullTypeCustomEmoji)?.customEmojiId ?: 0L,
            )
        }
    return StickerSetModel(
        id = setObj.id,
        title = title,
        stickers = items,
        name = setObj.name.orEmpty(),
        isInstalled = setObj.isInstalled,
        isCustomEmoji = setObj.stickerType is TdApi.StickerTypeCustomEmoji,
        isMask = setObj.stickerType is TdApi.StickerTypeMask,
    )
}

private fun mapSearchedStickersOutcome(obj: TdApi.Object): ListLoadOutcome<List<StickerItem>> =
    when (obj) {
        is TdApi.Stickers -> {
            val items =
                obj.stickers.map { st ->
                    val localPath =
                        if (st.sticker.local.isDownloadingCompleted && st.sticker.local.path.isNotBlank()) {
                            st.sticker.local.path
                        } else {
                            null
                        }
                    StickerItem(
                        fileId = st.sticker.id,
                        emoji = st.emoji,
                        filePath = localPath,
                        setName = "Search",
                    )
                }
            ListLoadOutcome.Success(items)
        }
        is TdApi.Error -> ListLoadOutcome.Failure(ListLoadErrorReason.fromTdError(obj.code, obj.message))
        else -> ListLoadOutcome.Failure(ListLoadErrorReason.SERVER_ERROR)
    }

private fun extractSearchEmojis(obj: TdApi.Object): List<String> =
    when (obj) {
        is TdApi.EmojiKeywords ->
            obj.emojiKeywords
                .orEmpty()
                .mapNotNull { it.emoji?.takeIf { glyph -> glyph.isNotBlank() } }
                .distinct()
        is TdApi.Emojis ->
            obj.emojis
                .orEmpty()
                .filter { it.isNotBlank() }
                .distinct()
        else -> emptyList()
    }

private fun customEmojiIdOf(st: TdApi.Sticker): Long = (st.fullType as? TdApi.StickerFullTypeCustomEmoji)?.customEmojiId ?: st.id

private fun mapCustomEmojiSticker(
    st: TdApi.Sticker,
    setName: String,
): StickerItem {
    val localPath = st.sticker?.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path
    return StickerItem(
        fileId = st.sticker.id,
        emoji = if (st.emoji.isNotBlank()) st.emoji else "✨",
        filePath = localPath,
        setName = setName,
        customEmojiId = customEmojiIdOf(st),
    )
}

private fun fetchStickerSetsBounded(
    client: Client,
    setIds: LongArray,
    onSet: (TdApi.StickerSet) -> Unit,
    onComplete: () -> Unit,
) {
    if (setIds.isEmpty()) {
        onComplete()
        return
    }
    val nextIndex = AtomicInteger(0)
    val remaining = AtomicInteger(setIds.size)
    val inFlight = AtomicInteger(0)

    fun pump() {
        while (inFlight.get() < MAX_CONCURRENT_STICKER_SET_FETCHES) {
            val current = inFlight.get()
            if (current >= MAX_CONCURRENT_STICKER_SET_FETCHES) break
            if (!inFlight.compareAndSet(current, current + 1)) continue
            val idx = nextIndex.getAndIncrement()
            if (idx >= setIds.size) {
                inFlight.decrementAndGet()
                break
            }
            sendBoundedStickerSetRequest(client, setIds[idx], inFlight, remaining, onSet, onComplete, ::pump)
        }
    }
    pump()
}

private fun sendBoundedStickerSetRequest(
    client: Client,
    setId: Long,
    inFlight: AtomicInteger,
    remaining: AtomicInteger,
    onSet: (TdApi.StickerSet) -> Unit,
    onComplete: () -> Unit,
    pump: () -> Unit,
) {
    val state = AtomicInteger(0)
    try {
        client.send(TdApi.GetStickerSet(setId)) { obj ->
            try {
                if (obj is TdApi.StickerSet) {
                    onSet(obj)
                }
            } finally {
                inFlight.decrementAndGet()
                if (remaining.decrementAndGet() == 0) {
                    onComplete()
                } else if (!state.compareAndSet(0, 2)) {
                    pump()
                }
            }
        }
        state.compareAndSet(0, 1)
    } catch (_: Exception) {
        inFlight.decrementAndGet()
        if (remaining.decrementAndGet() == 0) {
            onComplete()
        }
    }
}
