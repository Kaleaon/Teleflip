package com.teleflip.app.telegram

import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatWallpaperPolicy
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.model.WallpaperKind
import com.teleflip.app.model.WallpaperOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-chat wallpaper (parity B5) and emoji-theme (parity D2)
 * handling extracted from TelegramManager (CODE-01 slice 71):
 * background mapping for the picker/renderer, recording
 * TdApi.Chat.background / UpdateChatBackground and TdApi.Chat.theme
 * / UpdateChatTheme, installed-background loading, on-demand
 * ephemeral wallpaper downloads, and the set/clear requests.
 */
class WallpaperThemeFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val localFilePath: (TdApi.File) -> String?,
    private val requestFileDownload: (Int, Int, Boolean) -> Unit,
    private val openChatId: () -> Long = { 0L },
    private val maxWallpaperEntries: Int = TelegramManager.CHAT_WALLPAPER_CACHE_LIMIT,
    private val maxThemeEntries: Int = TelegramManager.CHAT_THEME_CACHE_LIMIT,
) {
    // B5 chat wallpaper: each chat's current background, from
    // TdApi.Chat.background and UpdateChatBackground. A chat with no
    // entry (or a null background) paints the palette colour.
    private val _chatWallpapers = MutableStateFlow<Map<Long, WallpaperOption>>(emptyMap())
    val chatWallpapers: StateFlow<Map<Long, WallpaperOption>> = _chatWallpapers.asStateFlow()

    // D2 per-chat emoji themes: each chat's current pick by emoji
    // name (TdApi.Chat.theme and UpdateChatTheme; a gift theme is
    // recorded as ChatThemePolicy.GIFT_THEME_MARKER).
    private val _chatThemes = MutableStateFlow<Map<Long, String>>(emptyMap())
    val chatThemes: StateFlow<Map<Long, String>> = _chatThemes.asStateFlow()

    // Ephemeral wallpaper downloads currently in flight, deduplicated
    // by file id (matching avatarDownloadsInFlight in ChatModelFlow).
    private val wallpaperDownloadsInFlight: MutableSet<Int> =
        Collections.newSetFromMap(ConcurrentHashMap<Int, Boolean>())

    internal fun clearChatWallpapers() {
        wallpaperDownloadsInFlight.clear()
        _chatWallpapers.value = emptyMap()
    }

    internal fun clearChatThemes() {
        _chatThemes.value = emptyMap()
    }

    internal fun clearDownloadInFlight(fileId: Int) {
        if (fileId > 0) {
            wallpaperDownloadsInFlight.remove(fileId)
        }
    }

    /**
     * Request an ephemeral download for [chatId]'s wallpaper document
     * if it is configured and not yet available locally.
     */
    internal fun ensureChatWallpaperDownloaded(chatId: Long) {
        val option = _chatWallpapers.value[chatId] ?: return
        requestWallpaperDownloadIfNeeded(option)
    }

    /**
     * Update cached [WallpaperOption.documentPath] entries when TDLib
     * reports a completed or cleared wallpaper file, and release the
     * in-flight deduplication entry.
     */
    internal fun onWallpaperFileUpdated(
        fileId: Int,
        path: String?,
    ) {
        if (fileId <= 0) return
        wallpaperDownloadsInFlight.remove(fileId)
        _chatWallpapers.update { current ->
            if (current.isEmpty()) return@update current
            var updated: LinkedHashMap<Long, WallpaperOption>? = null
            for ((chatId, option) in current) {
                if (option.documentFileId == fileId && option.documentPath != path) {
                    if (updated == null) {
                        updated = LinkedHashMap(current)
                    }
                    updated[chatId] = option.copy(documentPath = path)
                }
            }
            updated ?: current
        }
    }

    /**
     * Trim non-active wallpaper and theme entries under lookup-cache
     * memory pressure, retaining only the currently open chat.
     */
    fun onTrimMemory(level: Int) {
        if (!MemoryTrimPolicy.shouldClearLookupCaches(level)) return
        val activeChatId = openChatId()
        _chatWallpapers.update { current -> retainActiveChat(current, activeChatId) }
        _chatThemes.update { current -> retainActiveChat(current, activeChatId) }
        val activeFileId =
            if (activeChatId != 0L) {
                _chatWallpapers.value[activeChatId]?.documentFileId ?: 0
            } else {
                0
            }
        if (activeFileId > 0) {
            wallpaperDownloadsInFlight.retainAll(setOf(activeFileId))
        } else {
            wallpaperDownloadsInFlight.clear()
        }
    }

    private fun requestWallpaperDownloadIfNeeded(option: WallpaperOption) {
        val fileId = option.documentFileId
        if (fileId <= 0 || !option.documentPath.isNullOrBlank()) return
        if (wallpaperDownloadsInFlight.add(fileId)) {
            requestFileDownload(fileId, 1, false)
        }
    }

    /** Map one TDLib background onto the pure picker/renderer model without downloading. */
    private fun wallpaperOption(
        background: TdApi.Background,
        darkThemeDimming: Int = 0,
    ): WallpaperOption {
        val (kind, colors) =
            when (val type = background.type) {
                is TdApi.BackgroundTypeWallpaper -> WallpaperKind.WALLPAPER to emptyList()
                is TdApi.BackgroundTypeFill -> WallpaperKind.FILL to fillColors(type.fill)
                is TdApi.BackgroundTypePattern -> WallpaperKind.PATTERN to fillColors(type.fill)
                is TdApi.BackgroundTypeChatTheme -> WallpaperKind.CHAT_THEME to emptyList()
                else -> WallpaperKind.UNKNOWN to emptyList()
            }
        val documentFile = background.document?.document
        val localPath = documentFile?.let { localFilePath(it) }
        return WallpaperOption(
            id = background.id,
            name = background.name.orEmpty(),
            isDark = background.isDark,
            kind = kind,
            colors = colors,
            documentFileId = documentFile?.id ?: 0,
            documentPath = localPath,
            darkThemeDimming = ChatWallpaperPolicy.clampDimming(darkThemeDimming),
        )
    }

    private fun fillColors(fill: TdApi.BackgroundFill?): List<Int> =
        when (fill) {
            is TdApi.BackgroundFillSolid -> listOf(fill.color)
            is TdApi.BackgroundFillGradient -> listOf(fill.topColor, fill.bottomColor)
            is TdApi.BackgroundFillFreeformGradient -> fill.colors?.toList().orEmpty()
            else -> emptyList()
        }

    /** Record a chat's background (null clears back to the palette). */
    internal fun recordChatWallpaper(
        chatId: Long,
        background: TdApi.ChatBackground?,
    ) {
        val option = background?.background?.let { wallpaperOption(it, background.darkThemeDimming) }
        _chatWallpapers.update { current ->
            if (option == null) {
                removeIfPresent(current, chatId)
            } else {
                boundedPut(current, chatId, option, maxWallpaperEntries)
            }
        }
        if (option != null && chatId != 0L && chatId == openChatId()) {
            requestWallpaperDownloadIfNeeded(option)
        }
    }

    /** Installed backgrounds for the picker (parity B5). */
    fun loadInstalledWallpapers(
        forDarkTheme: Boolean,
        onResult: (List<WallpaperOption>) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(emptyList())
            return
        }
        client.send(TdApi.GetInstalledBackgrounds(forDarkTheme)) { obj ->
            val options =
                if (obj is TdApi.Backgrounds) {
                    ChatWallpaperPolicy.pickerOptions(obj.backgrounds.orEmpty().map { wallpaperOption(it) })
                } else {
                    emptyList()
                }
            scope.launch(Dispatchers.Main) { onResult(options) }
        }
    }

    /** Set [option] as the chat's wallpaper, for Joe only. */
    fun setChatWallpaper(
        chatId: Long,
        option: WallpaperOption,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false)
            return
        }
        val request =
            TdApi.SetChatBackground(
                chatId,
                TdApi.InputBackgroundRemote(option.id),
                null,
                option.darkThemeDimming,
                true,
            )
        client.send(request) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                _chatWallpapers.update { current ->
                    boundedPut(current, chatId, option, maxWallpaperEntries)
                }
                requestWallpaperDownloadIfNeeded(option)
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Remove the chat's wallpaper, back to the palette colour. */
    fun clearChatWallpaper(
        chatId: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false)
            return
        }
        client.send(TdApi.DeleteChatBackground(chatId, false)) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                _chatWallpapers.update { current -> removeIfPresent(current, chatId) }
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Record a chat's theme (null clears back to no theme). */
    internal fun recordChatTheme(
        chatId: Long,
        theme: TdApi.ChatTheme?,
    ) {
        val name =
            when (theme) {
                is TdApi.ChatThemeEmoji -> theme.name
                is TdApi.ChatThemeGift -> ChatThemePolicy.GIFT_THEME_MARKER
                else -> null
            }
        _chatThemes.update { current ->
            if (name.isNullOrBlank()) {
                removeIfPresent(current, chatId)
            } else {
                boundedPut(current, chatId, name, maxThemeEntries)
            }
        }
    }

    /**
     * Set the chat's emoji theme by name, or clear it with null
     * (parity D2). TDLib syncs the pick to Joe's other clients and
     * answers with UpdateChatTheme/UpdateChatBackground; the map is
     * also updated here so the picker check moves immediately.
     */
    fun setChatTheme(
        chatId: Long,
        themeName: String?,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false)
            return
        }
        val theme = themeName?.let { TdApi.InputChatThemeEmoji(it) }
        client.send(TdApi.SetChatTheme(chatId, theme)) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                _chatThemes.update { current ->
                    if (themeName.isNullOrBlank()) {
                        removeIfPresent(current, chatId)
                    } else {
                        boundedPut(current, chatId, themeName, maxThemeEntries)
                    }
                }
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }

    private fun <V> boundedPut(
        current: Map<Long, V>,
        chatId: Long,
        value: V,
        maxEntries: Int,
    ): Map<Long, V> {
        if (current.containsKey(chatId) && current[chatId] == value && current.size <= maxEntries) {
            return current
        }
        val next = LinkedHashMap(current)
        next.remove(chatId)
        next[chatId] = value
        while (next.size > maxEntries) {
            next.remove(next.keys.first())
        }
        return next
    }

    private fun <V> removeIfPresent(
        current: Map<Long, V>,
        chatId: Long,
    ): Map<Long, V> {
        if (!current.containsKey(chatId)) return current
        return current - chatId
    }

    private fun <V> retainActiveChat(
        current: Map<Long, V>,
        activeChatId: Long,
    ): Map<Long, V> {
        if (current.isEmpty()) return current
        val activeValue = if (activeChatId != 0L) current[activeChatId] else null
        return when {
            activeValue == null -> emptyMap()
            current.size == 1 && current.containsKey(activeChatId) -> current
            else -> mapOf(activeChatId to activeValue)
        }
    }
}
