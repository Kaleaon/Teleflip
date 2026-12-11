// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/**
 * Categorized in-app FAQ reference covering official Telegram FAQ topics
 * (https://telegram.org/faq) and TeleFlip flip-phone troubleshooting.
 * Pure Kotlin with no Android dependencies so it stays plain-JUnit testable.
 */
object TelegramFaqContent {
    const val OFFICIAL_FAQ_URL = "https://telegram.org/faq"

    data class FaqEntry(
        val question: String,
        val answer: String,
    )

    data class Category(
        val title: String,
        val entries: List<FaqEntry>,
    )

    val CATEGORIES: List<Category> =
        listOf(
            Category(
                title = "General & Support",
                entries =
                    listOf(
                        FaqEntry(
                            question = "How does Telegram Support work?",
                            answer =
                                "Telegram Support is staffed by volunteers. Use Settings > Ask a Question " +
                                    "to start a direct chat with official Telegram Support inside TeleFlip.",
                        ),
                        FaqEntry(
                            question = "Why can I not receive my login code?",
                            answer =
                                "If you are already signed in on another device, Telegram sends the login code " +
                                    "inside Telegram first rather than by SMS. Check your other Telegram app or " +
                                    "wait for the SMS fallback option.",
                        ),
                        FaqEntry(
                            question = "Can I use Telegram on multiple devices?",
                            answer =
                                "Yes. Your cloud chats sync automatically across phones, tablets, and desktops. " +
                                    "Secret Chats stay on the specific device where they were created.",
                        ),
                    ),
            ),
            Category(
                title = "Sync & Connection",
                entries =
                    listOf(
                        FaqEntry(
                            question = "Messages are not syncing or loading.",
                            answer =
                                "Check your cellular or Wi-Fi connection, then open Settings and select " +
                                    "Save & Reconnect. If Telegram is restricted on your network, configure " +
                                    "a proxy under Settings > Proxy Settings.",
                        ),
                        FaqEntry(
                            question = "How do closed-flip notifications work?",
                            answer =
                                "Enable Closed-Flip Background Push in Settings so TeleFlip stays connected " +
                                    "and notifies you of new messages while the flip phone is closed.",
                        ),
                        FaqEntry(
                            question = "How do I back up or restore my login session?",
                            answer =
                                "Use Settings > Back Up Session to copy your signed-in session to storage, " +
                                    "and Restore Session after a reinstall. Keep backups private.",
                        ),
                    ),
            ),
            Category(
                title = "Storage & Cache",
                entries =
                    listOf(
                        FaqEntry(
                            question = "How do I free up phone storage?",
                            answer =
                                "Open Settings > Clear Local Media Cache to remove cached photos and videos. " +
                                    "Your cloud messages and media remain safely stored on Telegram servers " +
                                    "and can be re-downloaded anytime.",
                        ),
                        FaqEntry(
                            question = "Can I store Telegram media on a MicroSD card?",
                            answer =
                                "Yes. Open Settings > Storage Location to switch between Internal Storage " +
                                    "and MicroSD Card, and adjust Chat Cache Size and Keep Media limits.",
                        ),
                        FaqEntry(
                            question = "How do I stop large files from downloading automatically?",
                            answer =
                                "Open Settings > Auto-Download to choose Wi-Fi Only or Never so mobile " +
                                    "data and storage are conserved.",
                        ),
                    ),
            ),
            Category(
                title = "Keypad & Navigation",
                entries =
                    listOf(
                        FaqEntry(
                            question = "How do I navigate TeleFlip without a touchscreen?",
                            answer =
                                "Use D-Pad Up/Down to scroll lists and messages, D-Pad Left/Right to switch " +
                                    "tabs or pages, D-Pad Center (OK) to select, Left Softkey (LSK) for options, " +
                                    "and Right Softkey (RSK) or Back to return.",
                        ),
                        FaqEntry(
                            question = "How do I type letters, capitals, numbers, and symbols?",
                            answer =
                                "Press keys 1–9 for multi-tap T9 entry. Press # to cycle input modes " +
                                    "(Abc / abc / ABC / 123). Press * to open the Symbols & Emoji picker. " +
                                    "Adjust typing speed under Settings > Multi-tap Timeout.",
                        ),
                        FaqEntry(
                            question = "Are there quick shortcuts in the chat list?",
                            answer =
                                "Press keys 1–9 in the chat list to jump directly to chats 1 through 9, " +
                                    "or press 0 to open Settings. Open Settings > Keypad Reference for the full map.",
                        ),
                    ),
            ),
            Category(
                title = "Privacy & Security",
                entries =
                    listOf(
                        FaqEntry(
                            question = "How do I enable Two-Step Verification?",
                            answer =
                                "Open Settings > Two-step verification to add a cloud password required " +
                                    "whenever you log in on a new device.",
                        ),
                        FaqEntry(
                            question = "How do I check or log out other devices?",
                            answer =
                                "Open Settings > Active Sessions & Devices to review every device signed " +
                                    "into your account and terminate sessions you do not recognize.",
                        ),
                        FaqEntry(
                            question = "How do I lock TeleFlip on my phone?",
                            answer =
                                "Open Settings > App Passcode Lock to set a keypad PIN and auto-lock " +
                                    "timeout. You can also manage blocked accounts under Settings > Blocked Users.",
                        ),
                    ),
            ),
        )

    fun formatCategoryText(category: Category): String {
        val body =
            category.entries.joinToString("\n\n") { entry ->
                "Q: ${entry.question}\nA: ${entry.answer}"
            }
        return "$body\n\nFull documentation: $OFFICIAL_FAQ_URL"
    }
}
