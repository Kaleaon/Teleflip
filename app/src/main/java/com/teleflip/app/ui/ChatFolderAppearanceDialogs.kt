package com.teleflip.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatWallpaperPolicy
import com.teleflip.app.telegram.TelegramManager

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
            MenuOption(1, "📁 All Folder Chats") {
                host.selectAllFolderChats()
            },
        )
        syncedFolders.forEach { folder ->
            val selectedPrefix = if (host.isFolderSelected(folder.id)) "✓ " else ""
            options.add(
                MenuOption(options.size + 1, "$selectedPrefix📁 ${folder.title}") {
                    host.selectFolder(folder.id, folder.title)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "➕ Create New Folder...") {
                host.showChatFoldersManager(startInCreateMode = true, openerView = openerView)
            },
        )
        options.add(
            MenuOption(options.size + 1, "⚙️ Manage Folders...") {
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
                MenuOption(options.size + 1, "$prefix📁 ${folder.title}") {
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
            MenuOption(options.size + 1, "➕ Create New Folder...") {
                host.showChatFoldersManager(
                    startInCreateMode = true,
                    initialIncludedChatId = chat.id,
                    openerView = openerView,
                )
            },
        )
        options.add(
            MenuOption(options.size + 1, "⚙️ Manage Folders...") {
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
        val forDark = ThemePalettes.byId(ThemeApplier.currentPaletteId(activity)).isDark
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
                    MenuOption(options.size + 1, "🚫 No wallpaper (palette colour)") {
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
                MenuOption(options.size + 1, "🚫 No theme (${ChatThemePolicy.currentLabel(current)})") {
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
    // theme collectors fire on ANY chat's change, and repainting
    // meant a full-size BitmapFactory.decodeFile on the main
    // thread per emission (render audit Dec 12 2026).
    private var lastPaintedList: RecyclerView? = null
    private var lastPaintedKey: String? = null

    /**
     * Paint the open conversation's message list with the chat's
     * wallpaper: the downloaded image when there is one, else the
     * fill/gradient colours, else nothing (the palette background
     * of the layout shows through).
     */
    fun applyChatWallpaper(chatId: Long) {
        val rv = host.messagesList() ?: return
        val option = telegramManager.chatWallpapers.value[chatId]
        val themeName = telegramManager.chatThemes.value[chatId]
        val paintKey = "$chatId|${option?.id}|${option?.documentPath}|$themeName"
        if (rv === lastPaintedList && paintKey == lastPaintedKey) return
        lastPaintedList = rv
        lastPaintedKey = paintKey
        if (option == null) {
            // D2: no explicit wallpaper, but an emoji theme still
            // tints the conversation with its washed accent.
            val theme = telegramManager.emojiChatThemes.value.firstOrNull { it.name == themeName }
            val forDarkTheme = ThemePalettes.byId(ThemeApplier.currentPaletteId(activity)).isDark
            val themeColors = theme?.let { ChatThemePolicy.paintFallbackColors(it, forDarkTheme) }.orEmpty()
            rv.background =
                if (themeColors.isEmpty()) {
                    null
                } else {
                    android.graphics.drawable.ColorDrawable(themeColors[0])
                }
            return
        }
        val path = option.documentPath
        val bitmap =
            if (!path.isNullOrBlank()) {
                runCatching {
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    android.graphics.BitmapFactory.decodeFile(path, bounds)
                    val options = android.graphics.BitmapFactory.Options()
                    options.inSampleSize = calculateInSampleSize(bounds, 480, 800)
                    android.graphics.BitmapFactory.decodeFile(path, options)
                }.getOrNull()
            } else {
                null
            }
        if (bitmap != null) {
            rv.background = android.graphics.drawable.BitmapDrawable(activity.resources, bitmap)
            return
        }
        val forDark = ThemePalettes.byId(ThemeApplier.currentPaletteId(activity)).isDark
        val colors = ChatWallpaperPolicy.paintColors(option, forDark)
        rv.background =
            when {
                colors.isEmpty() -> null
                colors.size == 1 -> android.graphics.drawable.ColorDrawable(colors[0])
                else ->
                    android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        colors.toIntArray(),
                    )
            }
    }
}
