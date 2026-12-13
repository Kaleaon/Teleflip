// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/*
 * In-app keypad reference (standards gap list A11Y-02, Dec 4 2026):
 * the keypad map exists only as a table in README.md, and Joe has
 * no PC to look it up on — so the map must be reachable from the
 * phone. This file is the pure core: the map itself, transcribed
 * verbatim from the README table (6 contexts: chat list,
 * conversation, media viewer, text field, browser, pictures), plus the plain
 * text rendering the Settings dialog shows. Nothing here touches
 * Android classes, so it stays plain-JUnit testable; the test pins
 * every row against the README table so the dialog can never drift
 * from the documented map.
 *
 * A null action means the key does nothing in that context (the
 * README table's "—" cell); the rendering omits those rows so the
 * dialog stays short on a 480×800 screen.
 */
object KeypadReference {
    /** One key in one context: null action = the key does nothing there. */
    data class Row(
        val key: String,
        val action: String?,
    )

    /** One screen context and everything the keypad does in it. */
    data class Section(
        val context: String,
        val rows: List<Row>,
    )

    /** The ten keys the README table lists, in table order. */
    val KEYS: List<String> =
        listOf(
            "D-Pad Up / Down",
            "D-Pad Left / Right",
            "D-Pad Center (OK)",
            "Left Softkey (LSK)",
            "Right Softkey (RSK)",
            "Keys 1 – 9",
            "Key *",
            "Key #",
            "Call / Green Button",
            "Back Button",
        )

    /** The five contexts, in README table order. */
    val SECTIONS: List<Section> =
        listOf(
            Section(
                context = "In Chat List",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Scroll chat list"),
                        Row("D-Pad Left / Right", "Cycle Tabs (All..Archive)"),
                        Row("D-Pad Center (OK)", "Open selected chat"),
                        Row("Left Softkey (LSK)", "Chat Options (New, Pin, Folder, Archive)"),
                        Row("Right Softkey (RSK)", "Exit app"),
                        Row("Keys 1 – 9", "Quick-open Chat 1–9"),
                        Row("Key *", null),
                        Row("Key #", null),
                        Row("Call / Green Button", null),
                        Row("Back Button", "Exit app"),
                    ),
            ),
            Section(
                context = "In Conversation",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Scroll message history"),
                        Row("D-Pad Left / Right", "Navigate elements"),
                        Row("D-Pad Center (OK)", "Send / Open Media / Vote Poll"),
                        Row("Left Softkey (LSK)", "Attach / Message Options"),
                        Row("Right Softkey (RSK)", "Back to Chat List"),
                        Row("Keys 1 – 9", "Quick menu / Reaction / Poll vote"),
                        Row("Key *", null),
                        Row("Key #", null),
                        Row("Call / Green Button", "Start Call / Voice Recording"),
                        Row("Back Button", "Cancel Reply/Edit or Return to List"),
                    ),
            ),
            Section(
                context = "In Media Viewer",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Move between viewer buttons; after * pan photo / volume in video"),
                        Row("D-Pad Left / Right", "Move between viewer buttons; after * pan photo / seek video ±5s"),
                        Row("D-Pad Center (OK)", "Press highlighted button; after * zoom photo / play-pause video"),
                        Row("Left Softkey (LSK)", "Cycle Zoom / Restart Video"),
                        Row("Right Softkey (RSK)", "Close Viewer"),
                        Row("Keys 1 – 9", "2 Zoom In, 8 Out, 5 Reset photo / Mute video, 1 Save, 7/9 Prev/Next picture (from Pictures)"),
                        Row("Key *", "Switch D-pad between buttons and photo/video controls"),
                        Row("Key #", null),
                        Row("Call / Green Button", null),
                        Row("Back Button", "Close Viewer"),
                    ),
            ),
            Section(
                context = "In Text Field",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Move cursor / Scroll"),
                        Row("D-Pad Left / Right", "Commit char / Move cursor"),
                        Row("D-Pad Center (OK)", "Submit"),
                        Row("Left Softkey (LSK)", "Clear / Action"),
                        Row("Right Softkey (RSK)", "Back"),
                        Row("Keys 1 – 9", "Multi-tap T9 entry"),
                        Row("Key *", "Symbols & Emoji picker"),
                        Row("Key #", "Toggle Case Mode (Abc/abc/ABC/123)"),
                        Row("Call / Green Button", null),
                        Row("Back Button", "Close dialog / Back"),
                    ),
            ),
            Section(
                context = "In Browser",
                rows =
                    listOf(
                        Row(
                            "D-Pad Up / Down",
                            "Scroll mode: scroll viewport (Up at top → address bar). Link-jump mode: step to previous / next link",
                        ),
                        Row(
                            "D-Pad Left / Right",
                            "Scroll mode: scroll horizontally. Link-jump mode: step links",
                        ),
                        Row("D-Pad Center (OK)", "Link-jump mode: open focused link. Address bar focused: Go"),
                        Row(
                            "Left Softkey (LSK)",
                            "Browser menu (Back, Forward, Reload, Reader mode, Toggle link mode, Light mode, " +
                                "Zoom in/out/reset, Edit address, Add/Remove bookmark, Bookmarks, History, Close)",
                        ),
                        Row("Right Softkey (RSK)", "Back (page history first, then close)"),
                        Row("Keys 1 – 9", "Link-jump mode: jump to link 1–9. Scroll mode: 1 zoom out, 3 zoom in, 7 light mode, 2 page up, 8 page down"),
                        Row(
                            "Key *",
                            "Toggle link-jump mode (WebView focused only; in the address bar * is symbols, as everywhere)",
                        ),
                        Row("Key #", null),
                        Row("Call / Green Button", null),
                        Row("Back Button", "Back (page history first, then close)"),
                    ),
            ),
            Section(
                context = "In Pictures",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Move between pictures"),
                        Row("D-Pad Left / Right", null),
                        Row("D-Pad Center (OK)", "Open picture in viewer"),
                        Row("Left Softkey (LSK)", "Menu (Source, Sort, Refresh)"),
                        Row("Right Softkey (RSK)", "Back to Chat List"),
                        Row("Keys 1 – 9", null),
                        Row("Key *", null),
                        Row("Key #", null),
                        Row("Call / Green Button", null),
                        Row("Back Button", "Back to Chat List"),
                    ),
            ),
        )

    /**
     * Plain-text rendering for the dialog: one upper-cased section
     * header per context, then "key — action" lines, blank line
     * between sections. Rows with no action in a context are omitted.
     */
    fun formatAsText(): String =
        SECTIONS.joinToString("\n\n") { section ->
            val lines =
                section.rows
                    .filter { it.action != null }
                    .joinToString("\n") { row -> "${row.key} — ${row.action}" }
            "${section.context.uppercase()}\n$lines"
        }
}
