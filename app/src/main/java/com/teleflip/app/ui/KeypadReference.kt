// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/*
 * In-app keypad reference (standards gap list A11Y-02, Dec 4 2026):
 * the keypad map exists only as a table in README.md, and Joe has
 * no PC to look it up on — so the map must be reachable from the
 * phone. This file is the pure core: the map itself, transcribed
 * verbatim from the README table (7 contexts: chat list,
 * conversation, media viewer, text field, browser, pictures, calls), plus the
 * plain text rendering the Settings dialog shows. Nothing here touches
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

    /** The thirteen keys the README table lists, in table order. */
    val KEYS: List<String> =
        listOf(
            "D-Pad Up / Down",
            "D-Pad Left / Right",
            "D-Pad Center (OK)",
            "Left Softkey (LSK)",
            "Right Softkey (RSK)",
            "Keys 1 – 9",
            "Key 0",
            "Key *",
            "Key #",
            "Call / Green Button",
            "End Call",
            "Headset Hook",
            "Back Button",
        )

    /** The seven contexts, in README table order. */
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
                        Row("Key 0", "Open Settings"),
                        Row("Key *", "Preview focused chat"),
                        Row("Key #", "Jump to next unread chat"),
                        Row("Call / Green Button", "Open Calls"),
                        Row("End Call", null),
                        Row("Headset Hook", null),
                        Row("Back Button", "Exit app"),
                    ),
            ),
            Section(
                context = "In Conversation",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Scroll message history"),
                        Row(
                            "D-Pad Left / Right",
                            "Navigate elements (Right from message focuses Jump to Bottom when visible)",
                        ),
                        Row("D-Pad Center (OK)", "Send / Quick Replies (empty compose) / Open Media / Vote Poll"),
                        Row("Left Softkey (LSK)", "Attach / Message Options"),
                        Row("Right Softkey (RSK)", "Back to Chat List (or Close / Cancel / Return)"),
                        Row(
                            "Keys 1 – 9",
                            "Type into compose (T9); 4/6 seek focused playing or paused voice note ±5s; " +
                                "4/6/9 in-chat search prev/next/clear",
                        ),
                        Row(
                            "Key 0",
                            "Jump to Bottom (when scrolled up and not typing) or insert space in compose",
                        ),
                        Row("Key *", "Symbols & Emoji picker in compose, or quick reaction on focused message"),
                        Row("Key #", "Toggle Case Mode (Abc/abc/ABC/123) in compose"),
                        Row("Call / Green Button", "Start Call / Voice Recording"),
                        Row("End Call", null),
                        Row("Headset Hook", null),
                        Row("Back Button", "Cancel Reply/Edit, Return, or Back to Chat List"),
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
                        Row("Key 0", "Restart video"),
                        Row("Key *", "Switch D-pad between buttons and photo/video controls"),
                        Row("Key #", null),
                        Row("Call / Green Button", null),
                        Row("End Call", null),
                        Row("Headset Hook", null),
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
                        Row("Key 0", "Space / 0"),
                        Row("Key *", "Symbols & Emoji picker"),
                        Row("Key #", "Toggle Case Mode (Abc/abc/ABC/123)"),
                        Row("Call / Green Button", null),
                        Row("End Call", null),
                        Row("Headset Hook", null),
                        Row("Back Button", "Close dialog / Back"),
                    ),
            ),
            Section(
                context = "In Browser",
                rows =
                    listOf(
                        Row(
                            "D-Pad Up / Down",
                            "Scroll mode: scroll viewport (Up at top → address bar). " +
                                "Link-jump mode: step to previous / next link. Fullscreen video: volume up / down",
                        ),
                        Row(
                            "D-Pad Left / Right",
                            "Scroll mode: scroll horizontally. Link-jump mode: step links. Fullscreen video: seek ±5s",
                        ),
                        Row(
                            "D-Pad Center (OK)",
                            "Link-jump mode: open focused link. Address bar focused: Go. Fullscreen video: play / pause",
                        ),
                        Row(
                            "Left Softkey (LSK)",
                            "Browser menu (Back, Forward, Reload, Reader mode, Toggle link mode, Light mode, " +
                                "Zoom in/out/reset, Edit address, Add/Remove bookmark, Bookmarks, History, Close); " +
                                "fullscreen video: Restart",
                        ),
                        Row("Right Softkey (RSK)", "Back (exit fullscreen video, then page history, then close)"),
                        Row(
                            "Keys 1 – 9",
                            "Link-jump mode: jump to link 1–9. Scroll mode: 1 zoom out, 3 zoom in, 5 Reader mode, " +
                                "7 light mode, 2 page up, 8 page down, 4/6/9 Find in page prev/next/clear. " +
                                "Fullscreen video: 4/6 seek ±5s, 5 mute, 3 speed",
                        ),
                        Row("Key 0", "Jump to top of page; fullscreen video: restart"),
                        Row(
                            "Key *",
                            "Toggle link-jump mode (When browsing a page; in the address bar * is symbols, as everywhere)",
                        ),
                        Row("Key #", "Jump to bottom of page"),
                        Row("Call / Green Button", null),
                        Row("End Call", null),
                        Row("Headset Hook", null),
                        Row("Back Button", "Back (exit fullscreen video, then page history, then close)"),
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
                        Row("Key 0", null),
                        Row("Key *", null),
                        Row("Key #", null),
                        Row("Call / Green Button", null),
                        Row("End Call", null),
                        Row("Headset Hook", null),
                        Row("Back Button", "Back to Chat List"),
                    ),
            ),
            Section(
                context = "In Calls",
                rows =
                    listOf(
                        Row("D-Pad Up / Down", "Move between calls or in-call buttons"),
                        Row("D-Pad Left / Right", "Switch All / Missed tabs"),
                        Row("D-Pad Center (OK)", "Redial selected call / Press focused in-call button"),
                        Row("Left Softkey (LSK)", "Call Options; in call: Accept (incoming) / Minimize"),
                        Row("Right Softkey (RSK)", "Back to Chat List; in call: Decline / End Call"),
                        Row("Keys 1 – 9", null),
                        Row("Key 0", null),
                        Row("Key *", "Switch All / Missed tabs"),
                        Row("Key #", "Switch All / Missed tabs"),
                        Row("Call / Green Button", "Redial selected call; answer incoming or return to ongoing call"),
                        Row("End Call", "End ongoing call"),
                        Row("Headset Hook", "Answer incoming call / End ongoing call"),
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
