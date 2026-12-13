package com.teleflip.app.telegram

import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatWallpaperPolicy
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

/**
 * Per-chat wallpaper (parity B5) and emoji-theme (parity D2)
 * handling extracted verbatim from TelegramManager (CODE-01
 * slice 71): background mapping for the picker/renderer, recording
 * TdApi.Chat.background / UpdateChatBackground and TdApi.Chat.theme
 * / UpdateChatTheme, installed-background loading, and the set/clear
 * requests. TelegramManager keeps delegating stubs for every entry
 * point; the coroutine scope, TDLib client lookup, local-file-path
 * resolver, and file-download request arrive as seams so behaviour
 * is unchanged.
 */
class WallpaperThemeFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val localFilePath: (TdApi.File) -> String?,
    private val requestFileDownload: (Int, Int) -> Unit,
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

    internal fun clearChatWallpapers() {
        _chatWallpapers.value = emptyMap()
    }

    internal fun clearChatThemes() {
        _chatThemes.value = emptyMap()
    }

    /** Map one TDLib background onto the pure picker/renderer model. */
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
        if (documentFile != null && localPath == null && !documentFile.local.isDownloadingActive) {
            // Wallpaper art is small next to media; fetch it so the
            // conversation can paint it instead of the palette colour.
            requestFileDownload(documentFile.id, 1)
        }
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
            if (option == null) current - chatId else current + (chatId to option)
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
                _chatWallpapers.update { it + (chatId to option) }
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
                _chatWallpapers.update { it - chatId }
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
            if (name.isNullOrBlank()) current - chatId else current + (chatId to name)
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
                    if (themeName.isNullOrBlank()) current - chatId else current + (chatId to themeName)
                }
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }
}
