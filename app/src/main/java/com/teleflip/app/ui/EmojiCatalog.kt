package com.teleflip.app.ui

import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel

sealed class EmojiPickerEntry {
    data class Unicode(
        val emoji: String,
    ) : EmojiPickerEntry()

    data class Custom(
        val sticker: StickerItem,
    ) : EmojiPickerEntry()
}

sealed class EmojiPickerTab {
    abstract val title: String

    object Recent : EmojiPickerTab() {
        override val title: String = "Recent"
    }

    data class Category(
        override val title: String,
        val emojis: List<String>,
    ) : EmojiPickerTab()

    data class CustomPack(
        val set: StickerSetModel,
    ) : EmojiPickerTab() {
        override val title: String = set.title.ifBlank { "Custom Pack" }
    }
}

object EmojiCatalog {
    val unicodeCategories: List<EmojiPickerTab.Category> =
        listOf(
            EmojiPickerTab.Category(
                title = "Smileys",
                emojis =
                    listOf(
                        "😊", "😂", "🤣", "🥰", "😍", "🤩", "😘", "😁",
                        "😄", "😅", "😉", "😎", "🥳", "🤔", "😮", "😢",
                        "😭", "😤", "😡", "🤯", "😴", "🤒", "🤗", "🤭",
                        "😏", "😌", "😇", "🙃", "😬", "🫠", "🥹", "🤠",
                    ),
            ),
            EmojiPickerTab.Category(
                title = "Gestures",
                emojis =
                    listOf(
                        "👍", "👎", "👏", "🙌", "🙏", "🤝", "👋", "👌",
                        "✌️", "🤞", "🤟", "🤘", "🤙", "💪", "🫶", "🫡",
                        "☝️", "👆", "👇", "👈", "👉", "✊", "👊", "🫂",
                    ),
            ),
            EmojiPickerTab.Category(
                title = "Hearts",
                emojis =
                    listOf(
                        "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
                        "🩷", "🩵", "💖", "💗", "💓", "💞", "💕", "💘",
                        "💝", "❤️‍🔥", "💔", "💌", "💋", "🫶", "🌹", "💐",
                    ),
            ),
            EmojiPickerTab.Category(
                title = "Objects",
                emojis =
                    listOf(
                        "🎉", "🎊", "🎈", "🎂", "🎁", "🎆", "🎇", "🍾",
                        "🔥", "✨", "⭐", "🌟", "⚡", "🌈", "☀️", "🌙",
                        "📱", "💻", "📷", "🎵", "🎧", "☕", "🍕", "🏆",
                    ),
            ),
            EmojiPickerTab.Category(
                title = "Symbols",
                emojis =
                    listOf(
                        "💯", "✅", "❌", "⚠️", "❗", "❓", "💬", "💭",
                        "🔔", "🔕", "📌", "📍", "🔒", "🔓", "🔑", "♻️",
                        "➕", "➖", "✖️", "➗", "♾️", "🔝", "🆕", "🆓",
                    ),
            ),
        )

    fun buildTabs(customEmojiSets: List<StickerSetModel>): List<EmojiPickerTab> =
        buildList {
            add(EmojiPickerTab.Recent)
            addAll(unicodeCategories)
            customEmojiSets.forEach { set ->
                add(EmojiPickerTab.CustomPack(set))
            }
        }

    fun filterCustomEmojis(
        customEmojiSets: List<StickerSetModel>,
        query: String,
        matchedUnicodeEmojis: Set<String>,
    ): List<EmojiPickerEntry.Custom> {
        val normalized = query.trim().lowercase()
        if (normalized.isEmpty() && matchedUnicodeEmojis.isEmpty()) return emptyList()
        val seenIds = HashSet<Long>()
        val seenFiles = HashSet<Int>()
        val results = mutableListOf<EmojiPickerEntry.Custom>()
        for (set in customEmojiSets) {
            val packMatches = normalized.isNotEmpty() && set.title.lowercase().contains(normalized)
            for (item in set.stickers) {
                val emojiMatches =
                    item.emoji.isNotBlank() &&
                        (
                            item.emoji in matchedUnicodeEmojis ||
                                (normalized.isNotEmpty() && item.emoji.contains(normalized, ignoreCase = true))
                        )
                if (packMatches || emojiMatches) {
                    val isNew =
                        if (item.customEmojiId != 0L) {
                            seenIds.add(item.customEmojiId)
                        } else {
                            seenFiles.add(item.fileId)
                        }
                    if (isNew) {
                        results.add(EmojiPickerEntry.Custom(item))
                    }
                }
            }
        }
        return results
    }
}
