package com.teleflip.app.ui

import android.graphics.Bitmap
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import coil.request.Disposable
import coil.request.ImageRequest
import coil.size.Scale
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatWallpaperPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.WallpaperOption
import com.teleflip.app.telegram.TelegramManager
import java.io.File
import java.lang.ref.WeakReference

/** Host seams for [ChatFolderAppearanceDialogs] in MainActivity. */
interface ChatFolderAppearanceHost {
    fun folderOpenerView(): View?

    fun selectAllFolderChats()

    fun selectFolder(
        folderId: Int,
        folderTitle: String,
    )

    fun isFolderSelected(folderId: Int): Boolean

    fun showChatFoldersManager(
        startInCreateMode: Boolean = false,
        initialIncludedChatId: Long? = null,
        openerView: View? = null,
    )

    fun messagesList(): RecyclerView?
}

/**
 * Chat folder filter/assign menus and the per-chat wallpaper +
 * emoji-theme pickers, plus painting the open conversation with
 * the chat's wallpaper or theme tint.
 *
 * CODE-01 slice 14 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], the folder
 * filter state, folders manager and message list through
 * [host]. Behaviour unchanged: the same menus and
 * `TelegramManager` calls.
 */
class ChatFolderAppearanceDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: ChatFolderAppearanceHost,
) {
    fun showFolderFilterMenu() {
        val openerView = host.folderOpenerView()
        val syncedFolders = telegramManager.chatFolders.value
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_all_folder_chats)) {
                host.selectAllFolderChats()
            },
        )
        syncedFolders.forEach { folder ->
            val selectedPrefix = if (host.isFolderSelected(folder.id)) "✓ " else ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_option, selectedPrefix, folder.title)) {
                    host.selectFolder(folder.id, folder.title)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_create_new_folder)) {
                host.showChatFoldersManager(startInCreateMode = true, openerView = openerView)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_manage_folders)) {
                host.showChatFoldersManager(openerView = openerView)
            },
        )
        OptionsMenuDialog(activity, "Chat Folders", options).show()
    }

    fun showAssignChatFolderMenu(chat: ChatModel) {
        val openerView = host.folderOpenerView()
        val syncedFolders = telegramManager.chatFolders.value
        val folderChatIdsMap = telegramManager.folderChatIds.value
        val options = mutableListOf<MenuOption>()
        syncedFolders.forEach { folder ->
            val isMember =
                com.teleflip.app.model.ChatFolderPolicy.isChatInFolder(
                    chat = chat,
                    folder = folder,
                    serverFolderChatIds = folderChatIdsMap[folder.id].orEmpty(),
                )
            val prefix = if (isMember) "✓ " else ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_option, prefix, folder.title)) {
                    val include = !isMember
                    telegramManager.toggleChatInFolder(chat.id, folder.id, include = include) { ok, err ->
                        if (ok) {
                            val verb = if (include) "Added to" else "Removed from"
                            notify("$verb '${folder.title}'", false)
                        } else {
                            notify(err ?: "Could not update folder", true)
                        }
                    }
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_create_new_folder)) {
                host.showChatFoldersManager(
                    startInCreateMode = true,
                    initialIncludedChatId = chat.id,
                    openerView = openerView,
                )
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_manage_folders)) {
                host.showChatFoldersManager(openerView = openerView)
            },
        )
        OptionsMenuDialog(activity, "Folders for ${chat.title}", options).show()
    }

    /**
     * B5 wallpaper picker: installed backgrounds as a D-pad menu,
     * current pick checked, plus clearing back to the palette.
     * Setting applies to Joe only (onlyForSelf in the manager), so
     * picking one never changes the other person's chat.
     */
    fun showWallpaperPicker(chat: ChatModel) {
        commitInputEngines()
        val forDark = ThemePalettes.byId(ThemeApplier.effectivePaletteId(activity)).isDark
        notify("Loading wallpapers...", false)
        telegramManager.loadInstalledWallpapers(forDark) { installed ->
            if (installed.isEmpty()) {
                notify("No wallpapers available", true)
                return@loadInstalledWallpapers
            }
            val currentId = telegramManager.chatWallpapers.value[chat.id]?.id ?: 0L
            val options = mutableListOf<MenuOption>()
            for (option in installed) {
                options.add(
                    MenuOption(options.size + 1, ChatWallpaperPolicy.menuLabel(option, currentId)) {
                        telegramManager.setChatWallpaper(chat.id, option) { ok ->
                            notify(
                                if (ok) "Wallpaper set for ${chat.title}" else "Could not set wallpaper",
                                !ok,
                            )
                        }
                    },
                )
            }
            if (currentId != 0L) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_no_wallpaper_palette_colour)) {
                        telegramManager.clearChatWallpaper(chat.id) { ok ->
                            notify(
                                if (ok) "Wallpaper removed" else "Could not remove wallpaper",
                                !ok,
                            )
                        }
                    },
                )
            }
            OptionsMenuDialog(activity, "🖼 Wallpaper — ${chat.title}", options).show()
        }
    }

    /**
     * D2 emoji-theme picker: the themes TDLib offered, current pick
     * checked, plus clearing back to no theme. A gift theme set on
     * another client shows as current and can be cleared, but is
     * not itself a choice here.
     */
    fun showChatThemePicker(chat: ChatModel) {
        commitInputEngines()
        val themes = telegramManager.emojiChatThemes.value
        val current = telegramManager.chatThemes.value[chat.id]
        if (themes.isEmpty() && current == null) {
            notify("No chat themes loaded yet — try again in a moment", true)
            return
        }
        val options = mutableListOf<MenuOption>()
        for (theme in themes) {
            options.add(
                MenuOption(options.size + 1, ChatThemePolicy.menuLabel(theme, current)) {
                    telegramManager.setChatTheme(chat.id, theme.name) { ok ->
                        notify(
                            if (ok) {
                                "${ChatThemePolicy.currentLabel(theme.name)} set for ${chat.title}"
                            } else {
                                "Could not set chat theme"
                            },
                            !ok,
                        )
                    }
                },
            )
        }
        if (current != null) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_folder_appearance_dialogs_no_theme, ChatThemePolicy.currentLabel(current))) {
                    telegramManager.setChatTheme(chat.id, null) { ok ->
                        notify(
                            if (ok) "Chat theme removed" else "Could not remove chat theme",
                            !ok,
                        )
                    }
                },
            )
        }
        OptionsMenuDialog(activity, "💬 Theme — ${chat.title}", options).show()
    }

    // Last painted (list, chat, option, theme): the wallpaper and
    // theme collectors fire on ANY chat's change; keep a weak ref
    // so detached RecyclerViews can be collected and cancel any
    // in-flight Coil decode on chat switch or screen exit.
    private var lastPaintedList: WeakReference<RecyclerView>? = null
    private var lastPaintedKey: String? = null
    private var activeWallpaperRequest: Disposable? = null

    /**
     * Cancel any in-flight wallpaper decode, drop the weak list
     * reference, and release any background drawable held on the
     * retained list.
     */
    fun clearWallpaperState() {
        activeWallpaperRequest?.dispose()
        activeWallpaperRequest = null
        lastPaintedList?.get()?.background = null
        lastPaintedList?.clear()
        lastPaintedList = null
        lastPaintedKey = null
    }

    /**
     * Paint the open conversation's message list with the chat's
     * wallpaper: fallback fill/gradient colours paint immediately,
     * and any downloaded image decodes asynchronously through Coil
     * at display bounds (capped at 480x800, RGB_565).
     */
    fun applyChatWallpaper(chatId: Long) {
        val rv = host.messagesList() ?: return
        val option = telegramManager.chatWallpapers.value[chatId]
        val themeName = telegramManager.chatThemes.value[chatId]
        val paintKey = "$chatId|${option?.id}|${option?.documentPath}|$themeName"
        if (rv === lastPaintedList?.get() && paintKey == lastPaintedKey) return
        activeWallpaperRequest?.dispose()
        activeWallpaperRequest = null
        lastPaintedList = WeakReference(rv)
        lastPaintedKey = paintKey
        if (option == null) {
            applyEmojiThemeFallback(rv, themeName)
            return
        }
        applyWallpaperFallbackColors(rv, option)
        val path = option.documentPath
        if (path.isNullOrBlank()) return
        val (targetWidth, targetHeight) = resolveWallpaperTargetSize(rv)
        val request =
            ImageRequest
                .Builder(activity)
                .data(File(path))
                .size(targetWidth, targetHeight)
                .scale(Scale.FIT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .allowHardware(false)
                .listener(
                    onError = { _, _ ->
                        com.teleflip.app.storage.FallbackMediaResolver.invalidatePath(path)
                    },
                ).target(
                    onSuccess = { drawable ->
                        if (rv === host.messagesList() && paintKey == lastPaintedKey) {
                            rv.background = drawable
                        }
                    },
                ).build()
        activeWallpaperRequest = Coil.imageLoader(activity).enqueue(request)
    }

    private fun applyEmojiThemeFallback(
        rv: RecyclerView,
        themeName: String?,
    ) {
        // D2: no explicit wallpaper, but an emoji theme still
        // tints the conversation with its washed accent.
        val theme = telegramManager.emojiChatThemes.value.firstOrNull { it.name == themeName }
        val forDarkTheme = ThemePalettes.byId(ThemeApplier.effectivePaletteId(activity)).isDark
        val themeColors = theme?.let { ChatThemePolicy.paintFallbackColors(it, forDarkTheme) }.orEmpty()
        rv.background =
            if (themeColors.isEmpty()) {
                null
            } else {
                ColorDrawable(themeColors[0])
            }
    }

    private fun applyWallpaperFallbackColors(
        rv: RecyclerView,
        option: WallpaperOption,
    ) {
        val forDark = ThemePalettes.byId(ThemeApplier.effectivePaletteId(activity)).isDark
        val colors = ChatWallpaperPolicy.paintColors(option, forDark)
        rv.background =
            when {
                colors.isEmpty() -> null
                colors.size == 1 -> ColorDrawable(colors[0])
                else ->
                    GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        colors.toIntArray(),
                    )
            }
    }

    private fun resolveWallpaperTargetSize(rv: RecyclerView): Pair<Int, Int> {
        val metrics = activity.resources.displayMetrics
        val rawWidth = if (rv.width > 0) rv.width else metrics.widthPixels
        val rawHeight = if (rv.height > 0) rv.height else metrics.heightPixels
        val targetWidth = if (rawWidth > 0) rawWidth.coerceAtMost(MAX_WALLPAPER_WIDTH_PX) else MAX_WALLPAPER_WIDTH_PX
        val targetHeight = if (rawHeight > 0) rawHeight.coerceAtMost(MAX_WALLPAPER_HEIGHT_PX) else MAX_WALLPAPER_HEIGHT_PX
        return targetWidth to targetHeight
    }

    companion object {
        private const val MAX_WALLPAPER_WIDTH_PX = 480
        private const val MAX_WALLPAPER_HEIGHT_PX = 800
    }
}
