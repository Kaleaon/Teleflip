package com.teleflip.app.ui

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.StickerItem
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists up to [MAX_RECENT_EMOJIS] recent Unicode and custom emojis in [SharedPreferences].
 */
class RecentEmojiStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    fun loadRecent(): List<EmojiPickerEntry> {
        val raw = prefs.getString(KEY_RECENT_EMOJIS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val entry = parseEntry(obj) ?: continue
                    add(entry)
                }
            }.take(MAX_RECENT_EMOJIS)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordUnicode(emoji: String) {
        if (emoji.isBlank()) return
        val current = loadRecent().filterNot { it is EmojiPickerEntry.Unicode && it.emoji == emoji }
        save((listOf(EmojiPickerEntry.Unicode(emoji)) + current).take(MAX_RECENT_EMOJIS))
    }

    fun recordCustomEmoji(sticker: StickerItem) {
        if (sticker.customEmojiId == 0L && sticker.fileId <= 0) return
        val current =
            loadRecent().filterNot { existing ->
                existing is EmojiPickerEntry.Custom &&
                    (
                        (sticker.customEmojiId != 0L && existing.sticker.customEmojiId == sticker.customEmojiId) ||
                            (sticker.customEmojiId == 0L && existing.sticker.fileId == sticker.fileId)
                    )
            }
        save((listOf(EmojiPickerEntry.Custom(sticker)) + current).take(MAX_RECENT_EMOJIS))
    }

    fun clear() {
        prefs.edit().remove(KEY_RECENT_EMOJIS).apply()
    }

    private fun save(entries: List<EmojiPickerEntry>) {
        val arr = JSONArray()
        entries.take(MAX_RECENT_EMOJIS).forEach { entry ->
            arr.put(serializeEntry(entry))
        }
        prefs.edit().putString(KEY_RECENT_EMOJIS, arr.toString()).apply()
    }

    private fun serializeEntry(entry: EmojiPickerEntry): JSONObject =
        when (entry) {
            is EmojiPickerEntry.Unicode ->
                JSONObject().apply {
                    put(FIELD_TYPE, TYPE_UNICODE)
                    put(FIELD_EMOJI, entry.emoji)
                }
            is EmojiPickerEntry.Custom ->
                JSONObject().apply {
                    put(FIELD_TYPE, TYPE_CUSTOM)
                    put(FIELD_EMOJI, entry.sticker.emoji)
                    put(FIELD_CUSTOM_EMOJI_ID, entry.sticker.customEmojiId)
                    put(FIELD_FILE_ID, entry.sticker.fileId)
                    put(FIELD_FILE_PATH, entry.sticker.filePath.orEmpty())
                    put(FIELD_SET_NAME, entry.sticker.setName)
                }
        }

    private fun parseEntry(obj: JSONObject): EmojiPickerEntry? =
        when (obj.optString(FIELD_TYPE)) {
            TYPE_UNICODE -> {
                val emoji = obj.optString(FIELD_EMOJI)
                if (emoji.isNotBlank()) EmojiPickerEntry.Unicode(emoji) else null
            }
            TYPE_CUSTOM -> {
                val customEmojiId = obj.optLong(FIELD_CUSTOM_EMOJI_ID, 0L)
                val fileId = obj.optInt(FIELD_FILE_ID, 0)
                if (customEmojiId == 0L && fileId <= 0) {
                    null
                } else {
                    val emoji = obj.optString(FIELD_EMOJI).ifBlank { CustomEmojiDraftTracker.DEFAULT_CUSTOM_EMOJI_GLYPH }
                    val filePath = obj.optString(FIELD_FILE_PATH).ifBlank { null }
                    val setName = obj.optString(FIELD_SET_NAME)
                    EmojiPickerEntry.Custom(
                        StickerItem(
                            fileId = fileId,
                            emoji = emoji,
                            filePath = filePath,
                            setName = setName,
                            customEmojiId = customEmojiId,
                        ),
                    )
                }
            }
            else -> null
        }

    companion object {
        const val MAX_RECENT_EMOJIS = 32
        private const val PREFS_NAME = "teleflip_emoji_prefs"
        private const val KEY_RECENT_EMOJIS = "teleflip_recent_emojis"
        private const val FIELD_TYPE = "type"
        private const val FIELD_EMOJI = "emoji"
        private const val FIELD_CUSTOM_EMOJI_ID = "customEmojiId"
        private const val FIELD_FILE_ID = "fileId"
        private const val FIELD_FILE_PATH = "filePath"
        private const val FIELD_SET_NAME = "setName"
        private const val TYPE_UNICODE = "u"
        private const val TYPE_CUSTOM = "c"
    }
}
