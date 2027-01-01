package com.teleflip.app.browser

import android.content.Context
import com.teleflip.app.R
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

/**
 * Accessible semantics extracted for a focused browser DOM element.
 */
data class BrowserFocusMetadata(
    val index: Int = -1,
    val name: String = "",
    val role: String = "",
    val states: List<String> = emptyList(),
) {
    fun hasSemantics(): Boolean = name.isNotBlank() || role.isNotBlank() || states.isNotEmpty()
}

/**
 * Formats and emits TalkBack announcements for browser link-jump navigation.
 *
 * Lives outside [BrowserActivity] and [BrowserModeControllers] to keep both
 * classes within Detekt's LargeClass and TooManyFunctions thresholds.
 */
class BrowserLinkAnnouncer(
    private val context: Context,
    private val announce: (String) -> Unit,
) {
    /** Most recently announced control metadata, used to detect post-click state changes. */
    var lastMetadata: BrowserFocusMetadata? = null
        private set

    /**
     * Announces entering link-jump mode together with the initial control in a
     * single uninterrupted live-region announcement.
     */
    fun announceModeEntry(
        index: Int,
        total: Int,
        metadata: BrowserFocusMetadata?,
    ) {
        lastMetadata = metadata
        announce(formatModeEntry(index, total, metadata))
    }

    /** Announces a focused control's name, role, state, and position. */
    fun announceFocus(
        index: Int,
        total: Int,
        metadata: BrowserFocusMetadata?,
    ) {
        lastMetadata = metadata
        announce(formatControl(index, total, metadata))
    }

    /**
     * Compares [previous] and [current] control metadata after activation and
     * announces any updated toggle, selection, or disclosure state.
     */
    fun announceStateChange(
        previous: BrowserFocusMetadata?,
        current: BrowserFocusMetadata?,
    ) {
        if (current != null) {
            lastMetadata = current
        }
        val message = formatStateChange(previous, current) ?: return
        announce(message)
    }

    /** Formats `"Link mode, <control>"` for uninterrupted mode-entry speech. */
    fun formatModeEntry(
        index: Int,
        total: Int,
        metadata: BrowserFocusMetadata?,
    ): String {
        val mode = context.getString(R.string.browser_link_mode)
        val control = formatControl(index, total, metadata)
        return context.getString(R.string.browser_link_mode_entry, mode, control)
    }

    /**
     * Formats `<name>, <role>, <states>, <N> of <M>`, falling back to
     * `Link <N> of <M>` when no semantic metadata is available.
     */
    fun formatControl(
        index: Int,
        total: Int,
        metadata: BrowserFocusMetadata?,
    ): String {
        if (metadata == null || !metadata.hasSemantics()) {
            return context.getString(R.string.browser_link_position, index + 1, total)
        }
        val parts = mutableListOf<String>()
        if (metadata.name.isNotBlank()) {
            parts.add(metadata.name)
        }
        val roleLabel = localizeRole(metadata.role)
        if (roleLabel.isNotBlank()) {
            parts.add(roleLabel)
        }
        for (state in metadata.states) {
            val stateLabel = localizeState(state, metadata.role)
            if (stateLabel.isNotBlank()) {
                parts.add(stateLabel)
            }
        }
        if (total > 0 && index >= 0) {
            parts.add(context.getString(R.string.browser_item_position, index + 1, total))
        }
        return parts.joinToString(", ")
    }

    /**
     * Formats a post-click state-change announcement when a control's state
     * changed (or when [previous] is unknown and [current] carries state).
     */
    fun formatStateChange(
        previous: BrowserFocusMetadata?,
        current: BrowserFocusMetadata?,
    ): String? {
        if (current == null || current.states.isEmpty()) return null
        if (previous != null && previous.states == current.states) return null
        val changedStates =
            if (previous != null) {
                current.states.filterNot { it in previous.states }.ifEmpty { current.states }
            } else {
                current.states
            }
        val localizedStates = changedStates.map { localizeState(it, current.role) }.filter { it.isNotBlank() }
        if (localizedStates.isEmpty()) return null
        val parts = mutableListOf<String>()
        if (current.name.isNotBlank()) {
            parts.add(current.name)
        }
        parts.addAll(localizedStates)
        return parts.joinToString(", ")
    }

    private fun localizeRole(role: String): String {
        val normalized = role.trim().lowercase()
        if (normalized.isEmpty()) return ""
        val resId = ROLE_STRING_IDS[normalized] ?: return normalized
        return context.getString(resId)
    }

    private fun localizeState(
        state: String,
        role: String,
    ): String {
        val normalized = state.trim().lowercase()
        if (normalized.isEmpty()) return ""
        val normalizedRole = role.trim().lowercase()
        val resId =
            if (normalizedRole == "switch" && normalized == "checked") {
                R.string.browser_state_on
            } else if (normalizedRole == "switch" && normalized == "unchecked") {
                R.string.browser_state_off
            } else {
                STATE_STRING_IDS[normalized]
            }
        return if (resId != null) context.getString(resId) else normalized
    }

    companion object {
        private val ROLE_STRING_IDS =
            mapOf(
                "link" to R.string.browser_role_link,
                "button" to R.string.browser_role_button,
                "checkbox" to R.string.browser_role_checkbox,
                "radio" to R.string.browser_role_radio,
                "switch" to R.string.browser_role_switch,
                "tab" to R.string.browser_role_tab,
                "menuitem" to R.string.browser_role_menuitem,
                "option" to R.string.browser_role_option,
                "combobox" to R.string.browser_role_combobox,
                "slider" to R.string.browser_role_slider,
                "textbox" to R.string.browser_role_textbox,
                "searchbox" to R.string.browser_role_searchbox,
                "listbox" to R.string.browser_role_listbox,
            )

        private val STATE_STRING_IDS =
            mapOf(
                "checked" to R.string.browser_state_checked,
                "unchecked" to R.string.browser_state_unchecked,
                "mixed" to R.string.browser_state_mixed,
                "on" to R.string.browser_state_on,
                "off" to R.string.browser_state_off,
                "expanded" to R.string.browser_state_expanded,
                "collapsed" to R.string.browser_state_collapsed,
                "selected" to R.string.browser_state_selected,
                "not_selected" to R.string.browser_state_not_selected,
                "pressed" to R.string.browser_state_pressed,
                "not_pressed" to R.string.browser_state_not_pressed,
                "current" to R.string.browser_state_current,
            )

        /** Maximum accepted character length for raw `describe(i)` metadata payloads. */
        internal const val MAX_METADATA_LENGTH = 2_048

        /**
         * Parses JSON (or a JSON-quoted string from `evaluateJavascript`)
         * into [BrowserFocusMetadata], returning `null` for null/blank/oversized/invalid input.
         */
        fun parseMetadata(
            raw: String?,
            fallbackIndex: Int = -1,
        ): BrowserFocusMetadata? {
            if (raw.isNullOrBlank() || raw.length > MAX_METADATA_LENGTH) return null
            val trimmed = raw.trim()
            if (trimmed == "null") return null
            return try {
                val obj = parseMetadataObject(trimmed) ?: return null
                val states = mutableListOf<String>()
                val statesArray = obj.optJSONArray("states")
                if (statesArray != null) {
                    for (i in 0 until statesArray.length()) {
                        val s = statesArray.optString(i, "").trim()
                        if (s.isNotEmpty()) states.add(s)
                    }
                } else {
                    val single = obj.optString("state", "").trim()
                    if (single.isNotEmpty()) states.add(single)
                }
                BrowserFocusMetadata(
                    index = obj.optInt("index", fallbackIndex),
                    name = obj.optString("name", "").trim(),
                    role = obj.optString("role", "").trim().lowercase(),
                    states = states,
                )
            } catch (ignored: JSONException) {
                null
            }
        }

        private fun parseMetadataObject(trimmed: String): JSONObject? =
            if (trimmed.startsWith('{')) {
                JSONObject(trimmed)
            } else {
                when (val value = JSONTokener(trimmed).nextValue()) {
                    is String -> {
                        val inner = value.trim()
                        if (inner.isEmpty() || inner == "null") null else JSONObject(inner)
                    }
                    is JSONObject -> value
                    else -> null
                }
            }

        /**
         * Parses the result of `stepSpatialWithMetadata`: either a plain integer
         * string (e.g. `"3"`, `"-1"`) or JSON focus metadata with an `"index"` field.
         */
        fun parseStepSpatialResult(raw: String?): Pair<Int, BrowserFocusMetadata?> {
            if (raw.isNullOrBlank()) return -1 to null
            val trimmed = raw.trim()
            if (trimmed == "null") return -1 to null
            trimmed.toIntOrNull()?.let { return it to null }
            val metadata = parseMetadata(trimmed) ?: return -1 to null
            return metadata.index to metadata
        }
    }
}
