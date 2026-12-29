// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Small text sizes (standards gap list A11Y-03, Dec 2 2026):
 * primary text must be >= 14sp, secondary metadata >= 12sp,
 * nothing below 12sp anywhere. The 480x800 flip-phone screen is
 * read at arm's length, so sub-12sp text is a legibility bug.
 *
 * The drift test pins what has been fixed so far: step 1 covers
 * the message + chat-list surfaces below, step 2 the media viewer
 * (its scroll-row buttons pinned at 14sp; the weighted control bar
 * is the recorded 13sp exception — see [primaryMinimums]), step 3
 * the dialogs batch 1 (notification settings, chat export,
 * export progress, create poll), step 4 the dialogs batch 2 and
 * remaining surfaces (proxy, MCP settings + test, diagnostics,
 * keypad reference, new chat, GIF pickers, call overlay, login,
 * passcode lock, profile, settings).
 * Step 5 (close-out) covers every layout file. A file not yet in
 * the set is not asserted — it is not silently passing, it is
 * simply not yet fixed. Plain JUnit — no Robolectric — so it runs
 * in the off-Gradle pure suite.
 *
 * Step 5 (landed): all 42 layout files are covered — the 14 files
 * added here hold no line below 13sp, and their only sub-14sp
 * lines are the eight 13sp lines of the spec's out-of-scope set
 * (browser progress, export status, translation source, the three
 * search tabs, the symbol shortcut digit, the update detail).
 * The 13sp lines stay per spec §1; a 13sp→14sp primary-text
 * polish (including the search tab labels, which are tappable
 * choices) is a later pass, not this gap. [allLayoutFilesAreCovered]
 * pins the coverage itself, so a future layout file cannot slip
 * in unasserted.
 */
class TextSizeDriftTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"
    private val minMetadataSp = 12
    private val minPrimarySp = 14

    /** Layouts whose sub-14sp lines steps 1-4 fixed (spec §2a–§2d). */
    private val coveredFiles =
        listOf(
            "app/src/main/res/layout/view_message_item.xml",
            "app/src/main/res/layout/view_chat_item.xml",
            "app/src/main/res/layout/view_chat_list.xml",
            "app/src/main/res/layout/view_chat_conversation.xml",
            "app/src/main/res/layout/view_search_message_item.xml",
            "app/src/main/res/layout/dialog_media_viewer.xml",
            "app/src/main/res/layout/dialog_chat_notification_settings.xml",
            "app/src/main/res/layout/dialog_chat_export.xml",
            "app/src/main/res/layout/dialog_chat_export_progress.xml",
            "app/src/main/res/layout/dialog_create_poll.xml",
            "app/src/main/res/layout/dialog_edit_profile.xml",
            "app/src/main/res/layout/dialog_proxy_settings.xml",
            "app/src/main/res/layout/dialog_mcp_settings.xml",
            "app/src/main/res/layout/dialog_mcp_control.xml",
            "app/src/main/res/layout/dialog_mcp_test.xml",
            "app/src/main/res/layout/dialog_diagnostics.xml",
            "app/src/main/res/layout/dialog_keypad_reference.xml",
            "app/src/main/res/layout/dialog_keypad_text.xml",
            "app/src/main/res/layout/dialog_gif_preview.xml",
            "app/src/main/res/layout/dialog_gif_sticker_picker.xml",
            "app/src/main/res/layout/dialog_group_members.xml",
            "app/src/main/res/layout/dialog_new_chat.xml",
            "app/src/main/res/layout/dialog_options_menu.xml",
            "app/src/main/res/layout/item_gif_grid.xml",
            "app/src/main/res/layout/item_gif_sticker_picker.xml",
            "app/src/main/res/layout/item_image_browser_row.xml",
            "app/src/main/res/layout/view_active_call_overlay.xml",
            "app/src/main/res/layout/view_group_voice_chat.xml",
            "app/src/main/res/layout/view_in_call.xml",
            "app/src/main/res/layout/item_group_call_participant.xml",
            "app/src/main/res/layout/view_labeled_input.xml",
            "app/src/main/res/layout/view_login.xml",
            "app/src/main/res/layout/view_passcode_lock.xml",
            "app/src/main/res/layout/view_profile.xml",
            "app/src/main/res/layout/view_settings.xml",
            "app/src/main/res/layout/view_settings_cat_account.xml",
            "app/src/main/res/layout/view_settings_cat_notifications.xml",
            "app/src/main/res/layout/view_settings_cat_privacy.xml",
            "app/src/main/res/layout/view_settings_cat_appearance.xml",
            "app/src/main/res/layout/view_settings_cat_storage.xml",
            "app/src/main/res/layout/view_settings_cat_backup.xml",
            "app/src/main/res/layout/view_settings_cat_developer.xml",
            // Step 5 adds the last 14 files: activity_browser,
            // activity_main (no textSize at all), dialog_export_progress,
            // dialog_mcp_image_description, dialog_mcp_summary,
            // dialog_mcp_translation, dialog_media_picker,
            // dialog_option_item, dialog_search, dialog_symbol_item,
            // dialog_symbols, dialog_update, item_sticker_grid,
            // layout_softkeys. No line below 13sp in any of them.
            "app/src/main/res/layout/activity_browser.xml",
            "app/src/main/res/layout/activity_main.xml",
            "app/src/main/res/layout/dialog_export_progress.xml",
            "app/src/main/res/layout/dialog_forward_compose.xml",
            "app/src/main/res/layout/dialog_mcp_image_description.xml",
            "app/src/main/res/layout/dialog_mcp_summary.xml",
            "app/src/main/res/layout/dialog_mcp_translation.xml",
            "app/src/main/res/layout/dialog_media_picker.xml",
            "app/src/main/res/layout/dialog_option_item.xml",
            "app/src/main/res/layout/dialog_country_select.xml",
            "app/src/main/res/layout/dialog_passcode.xml",
            "app/src/main/res/layout/dialog_qr_scanner.xml",
            "app/src/main/res/layout/dialog_search.xml",
            "app/src/main/res/layout/dialog_symbol_item.xml",
            "app/src/main/res/layout/dialog_symbols.xml",
            "app/src/main/res/layout/dialog_telegram_faq.xml",
            "app/src/main/res/layout/dialog_update.xml",
            "app/src/main/res/layout/item_country.xml",
            "app/src/main/res/layout/item_search_message_loading.xml",
            "app/src/main/res/layout/item_search_message_retry.xml",
            "app/src/main/res/layout/item_sticker_grid.xml",
            "app/src/main/res/layout/layout_softkeys.xml",
            "app/src/main/res/layout/dialog_add_contact.xml",
            "app/src/main/res/layout/dialog_chat_folders.xml",
            "app/src/main/res/layout/dialog_destructive_action.xml",
            "app/src/main/res/layout/dialog_mention_picker.xml",
            "app/src/main/res/layout/dialog_prompt.xml",
            "app/src/main/res/layout/view_undo_banner.xml",
            "app/src/main/res/layout/item_inline_bot_result.xml",
            "app/src/main/res/layout/view_calls.xml",
            "app/src/main/res/layout/view_call_log_item.xml",
            "app/src/main/res/layout/dialog_view_once_media.xml",
            "app/src/main/res/layout/dialog_video_note_record.xml",
            "app/src/main/res/layout/dialog_sticker_pack_preview.xml",
            "app/src/main/res/layout/dialog_encryption_key.xml",
            "app/src/main/res/layout/dialog_create_checklist.xml",
            "app/src/main/res/layout/dialog_pinned_chats_reorder.xml",
            "app/src/main/res/layout/dialog_saved_messages_hub.xml",
            "app/src/main/res/layout/item_saved_messages_hub.xml",
            "app/src/main/res/layout/dialog_pinned_chats_reorder.xml",
            // QR scanner dialog (CI #1746 drift): badge/hint raised
            // to the 12sp metadata floor, status to 14sp primary.
            "app/src/main/res/layout/dialog_qr_scanner.xml",
            "app/src/main/res/layout/dialog_chat_preview.xml",
            "app/src/main/res/layout/item_chat_preview_message.xml",
            "app/src/main/res/layout/dialog_chat_picker.xml",
            "app/src/main/res/layout/item_chat_picker_row.xml",
            "app/src/main/res/layout/dialog_chat_details.xml",
            "app/src/main/res/layout/dialog_notification_tone_picker.xml",
            "app/src/main/res/layout/item_notification_tone.xml",
            "app/src/main/res/layout/dialog_schedule_datetime.xml",
            "app/src/main/res/layout/dialog_contacts.xml",
            "app/src/main/res/layout/item_contact_row.xml",
            "app/src/main/res/layout/dialog_profile_qr.xml",
            "app/src/main/res/layout/dialog_group_members.xml",
            "app/src/main/res/layout/view_audio_mini_player.xml",
            "app/src/main/res/layout/item_emoji_grid.xml",
            "app/src/main/res/layout/dialog_group_members.xml",
        )

    /**
     * Primary-role ids pinned at >= 14sp. Step 1 fixed exactly one:
     * btn_send (the Send button label). tv_message_text was already
     * 14sp and is pinned so it cannot regress. Step 2 pins the six
     * viewer scroll-row buttons (HorizontalScrollView, no clip risk).
     *
     * Deliberately NOT pinned here: the eight weighted control-bar
     * buttons (btn_viewer_*) sit at the spec's recorded 13sp fallback
     * for that bar only — at the repo-modeled 320dp SC3218 width the
     * 8-way split gives 34dp cells and "ZOOM +" needs ~51dp at 13sp
     * (~55dp at 14sp, AppCompat all-caps), so 14sp would clip. The
     * below-12sp test still covers them; the 13sp exception stands
     * until the bar gets a layout change (two rows of four) or the
     * handset check proves the density is mdpi after all.
     *
     * Step 3 pins the dialog option rows: the six mute presets plus
     * the three custom-duration unit buttons plus the sound and
     * ringtone toggles (notification settings); the seven export
     * media/storage toggles (chat export); the six poll toggles and
     * Cancel/Back buttons (create poll). Export progress has no
     * 14sp pin — its only sub-14sp line is a 12sp status detail.
     * No 13sp exception was needed in step 3: the mute/unit buttons
     * sit three-to-a-row in ~84dp cells ("8 HOURS" needs ~63dp at
     * 14sp, AppCompat all-caps) and every other pinned button is
     * full-width, so 14sp fits without clipping.
     *
     * Step 4 pins the remaining dialog buttons and two screen
     * primaries: the proxy type/disable/failover/close buttons, the
     * MCP TTS-source/disable/close buttons, all seven MCP test
     * buttons, the diagnostics + keypad-reference Close buttons,
     * the new-chat Cancel button, the login credentials button, the
     * passcode Forgot button, and the active-call overlay contact
     * name (its row ellipsizes, so 14sp cannot clip). No 13sp
     * exception was needed in step 4 either: the proxy type buttons
     * sit two-to-a-row in ~150dp cells ("MTProto" needs ~54dp at
     * 14sp) and every other pinned button is full-width.
     *
     * Deliberately NOT pinned by id in step 4: the passcode
     * instruction ("Enter your 4-digit PIN on the keypad", 14sp —
     * the lock screen's operative instruction, wrap_content, no
     * clip risk) and the profile field labels + "Actions" header
     * (12sp metadata) carry no android:id, so the below-12sp test
     * is their only pin. The keypad-reference intro line went to
     * 12sp, not 14sp: it is a caption above reference content that
     * is itself 12sp, and raising the intro above its content would
     * invert the hierarchy — recorded here as the ambiguous call,
     * per the spec §3 step-5 rule.
     */
    private val primaryMinimums =
        mapOf(
            "app/src/main/res/layout/view_chat_conversation.xml" to
                listOf("@+id/btn_send" to minPrimarySp),
            "app/src/main/res/layout/view_message_item.xml" to
                listOf("@+id/tv_message_text" to minPrimarySp),
            "app/src/main/res/layout/dialog_media_viewer.xml" to
                listOf(
                    "@+id/btn_zoom_in" to minPrimarySp,
                    "@+id/btn_zoom_out" to minPrimarySp,
                    "@+id/btn_pan_left" to minPrimarySp,
                    "@+id/btn_pan_right" to minPrimarySp,
                    "@+id/btn_reset" to minPrimarySp,
                    "@+id/btn_save" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_chat_notification_settings.xml" to
                listOf(
                    "@+id/btn_mute_preset_unmute" to minPrimarySp,
                    "@+id/btn_mute_preset_1h" to minPrimarySp,
                    "@+id/btn_mute_preset_8h" to minPrimarySp,
                    "@+id/btn_mute_preset_2d" to minPrimarySp,
                    "@+id/btn_mute_preset_forever" to minPrimarySp,
                    "@+id/btn_mute_preset_custom" to minPrimarySp,
                    "@+id/btn_unit_minutes" to minPrimarySp,
                    "@+id/btn_unit_hours" to minPrimarySp,
                    "@+id/btn_unit_days" to minPrimarySp,
                    "@+id/btn_toggle_sound_mute" to minPrimarySp,
                    "@+id/btn_select_ringtone" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_chat_export.xml" to
                listOf(
                    "@+id/btn_toggle_text" to minPrimarySp,
                    "@+id/btn_toggle_photos" to minPrimarySp,
                    "@+id/btn_toggle_gifs" to minPrimarySp,
                    "@+id/btn_toggle_videos" to minPrimarySp,
                    "@+id/btn_toggle_voice" to minPrimarySp,
                    "@+id/btn_toggle_documents" to minPrimarySp,
                    "@+id/btn_toggle_storage" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_create_poll.xml" to
                listOf(
                    "@+id/btn_poll_cancel" to minPrimarySp,
                    "@+id/btn_poll_anonymous_toggle" to minPrimarySp,
                    "@+id/btn_poll_mode_toggle" to minPrimarySp,
                    "@+id/btn_poll_correct_choice" to minPrimarySp,
                    "@+id/btn_poll_multiple_answers_toggle" to minPrimarySp,
                    "@+id/btn_poll_back" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_edit_profile.xml" to
                listOf(
                    "@+id/btn_edit_profile_save" to minPrimarySp,
                    "@+id/btn_edit_profile_cancel" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_proxy_settings.xml" to
                listOf(
                    "@+id/btn_proxy_type_socks5" to minPrimarySp,
                    "@+id/btn_proxy_type_mtproto" to minPrimarySp,
                    "@+id/btn_proxy_disable" to minPrimarySp,
                    "@+id/btn_auto_failover_toggle" to minPrimarySp,
                    "@+id/btn_proxy_close" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_mcp_settings.xml" to
                listOf(
                    "@+id/btn_mcp_tts_source" to minPrimarySp,
                    "@+id/btn_mcp_disable" to minPrimarySp,
                    "@+id/btn_mcp_close" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_mcp_control.xml" to
                listOf(
                    "@+id/btn_mcp_control_toggle" to minPrimarySp,
                    "@+id/btn_mcp_control_copy" to minPrimarySp,
                    "@+id/btn_mcp_control_clear" to minPrimarySp,
                    "@+id/btn_mcp_control_close" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_mcp_test.xml" to
                listOf(
                    "@+id/btn_mcp_send_last" to minPrimarySp,
                    "@+id/btn_mcp_tts_test" to minPrimarySp,
                    "@+id/btn_mcp_tts_device_test" to minPrimarySp,
                    "@+id/btn_mcp_vision_test" to minPrimarySp,
                    "@+id/btn_mcp_translate_test" to minPrimarySp,
                    "@+id/btn_mcp_summarize_test" to minPrimarySp,
                    "@+id/btn_mcp_close" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_diagnostics.xml" to
                listOf("@+id/btn_close_diag" to minPrimarySp),
            "app/src/main/res/layout/dialog_keypad_reference.xml" to
                listOf("@+id/btn_close_keypad" to minPrimarySp),
            "app/src/main/res/layout/dialog_new_chat.xml" to
                listOf("@+id/btn_cancel_new_chat" to minPrimarySp),
            "app/src/main/res/layout/view_active_call_overlay.xml" to
                listOf("@+id/tv_overlay_name" to minPrimarySp),
            "app/src/main/res/layout/view_login.xml" to
                listOf("@+id/btn_login_submit" to minPrimarySp),
            "app/src/main/res/layout/view_passcode_lock.xml" to
                listOf("@+id/btn_passcode_forgot" to minPrimarySp),
            "app/src/main/res/layout/dialog_add_contact.xml" to
                listOf(
                    "@+id/btn_contact_save" to minPrimarySp,
                    "@+id/btn_contact_cancel" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_chat_folders.xml" to
                listOf(
                    "@+id/btn_folder_new" to minPrimarySp,
                    "@+id/btn_folders_close" to minPrimarySp,
                    "@+id/btn_rule_contacts" to minPrimarySp,
                    "@+id/btn_rule_non_contacts" to minPrimarySp,
                    "@+id/btn_rule_groups" to minPrimarySp,
                    "@+id/btn_rule_channels" to minPrimarySp,
                    "@+id/btn_rule_bots" to minPrimarySp,
                    "@+id/btn_rule_exclude_muted" to minPrimarySp,
                    "@+id/btn_rule_exclude_read" to minPrimarySp,
                    "@+id/btn_rule_exclude_archived" to minPrimarySp,
                    "@+id/btn_folder_included_chats" to minPrimarySp,
                    "@+id/btn_folder_excluded_chats" to minPrimarySp,
                    "@+id/btn_folder_save" to minPrimarySp,
                    "@+id/btn_folder_share_links" to minPrimarySp,
                    "@+id/btn_folder_delete" to minPrimarySp,
                    "@+id/btn_folder_cancel" to minPrimarySp,
                    "@+id/btn_chat_picker_done" to minPrimarySp,
                    "@+id/btn_share_link_create" to minPrimarySp,
                    "@+id/btn_share_links_back" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_destructive_action.xml" to
                listOf(
                    "@+id/tv_destructive_message" to minPrimarySp,
                    "@+id/btn_destructive_cancel" to minPrimarySp,
                    "@+id/btn_destructive_confirm" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_prompt.xml" to
                listOf(
                    "@+id/tv_prompt_message" to minPrimarySp,
                    "@+id/btn_prompt_positive" to minPrimarySp,
                    "@+id/btn_prompt_neutral" to minPrimarySp,
                    "@+id/btn_prompt_negative" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_gif_preview.xml" to
                listOf("@+id/tv_gif_preview_title" to minPrimarySp),
            "app/src/main/res/layout/view_undo_banner.xml" to
                listOf("@+id/tv_undo_banner_text" to minPrimarySp),
            "app/src/main/res/layout/view_calls.xml" to
                listOf(
                    "@+id/tab_calls_all" to minPrimarySp,
                    "@+id/tab_calls_missed" to minPrimarySp,
                ),
            "app/src/main/res/layout/view_call_log_item.xml" to
                listOf("@+id/tv_call_peer_name" to minPrimarySp),
            "app/src/main/res/layout/dialog_qr_scanner.xml" to
                listOf(
                    "@+id/tv_qr_scanner_title" to minPrimarySp,
                    "@+id/tv_qr_scanner_status" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_encryption_key.xml" to
                listOf("@+id/tv_encryption_key_fingerprint" to minPrimarySp),
            "app/src/main/res/layout/dialog_saved_messages_hub.xml" to
                listOf("@+id/tv_saved_hub_title" to minPrimarySp),
            "app/src/main/res/layout/item_saved_messages_hub.xml" to
                listOf("@+id/tv_saved_hub_row_title" to minPrimarySp),
            "app/src/main/res/layout/dialog_contacts.xml" to
                listOf(
                    "@+id/tv_contacts_title" to minPrimarySp,
                    "@+id/btn_contacts_add" to minPrimarySp,
                    "@+id/btn_contacts_my_qr" to minPrimarySp,
                ),
            "app/src/main/res/layout/item_contact_row.xml" to
                listOf("@+id/tv_contact_name" to minPrimarySp),
            "app/src/main/res/layout/dialog_profile_qr.xml" to
                listOf(
                    "@+id/tv_profile_qr_title" to minPrimarySp,
                    "@+id/btn_profile_qr_edit_profile" to minPrimarySp,
                ),
            "app/src/main/res/layout/dialog_chat_preview.xml" to
                listOf("@+id/tv_preview_title" to minPrimarySp),
            "app/src/main/res/layout/item_chat_preview_message.xml" to
                listOf("@+id/tv_preview_body" to minPrimarySp),
        )

    /** Resolve a repo-relative file from the usual runner directories. */
    private fun repoFile(relative: String): File {
        // Same candidates as KeypadReferenceTest: run from the repo
        // root (targeted run), from the Gradle module dir (CI), or
        // from the teleflip-webview-mcp root (pure suite, where the
        // robo4151 tree is the fresh main).
        val tried =
            listOf(
                File(relative),
                File("../$relative"),
                File("scratch/robo4151/$relative"),
                File("scratch/chatphoto/teleflip/$relative"),
                File("worktree/teleflip/$relative"),
            )
        for (file in tried) {
            if (file.exists()) return file
        }
        throw AssertionError(
            "Could not find $relative (tried ${tried.joinToString { it.path }})",
        )
    }

    private fun parseXml(file: File): Document =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)

    private fun parseXmlString(xml: String): Document =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(InputSource(StringReader(xml)))

    private fun findNodeById(
        node: org.w3c.dom.Node,
        targetId: String,
    ): org.w3c.dom.Node? {
        var result: org.w3c.dom.Node? = null
        if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
            val element = node as org.w3c.dom.Element
            val idAttr = element.getAttributeNS(androidNs, "id")
            if (idAttr == targetId || idAttr == targetId.replace("@+id/", "@id/")) {
                result = element
            }
        }
        if (result == null) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val found = findNodeById(children.item(i), targetId)
                if (found != null) {
                    result = found
                    break
                }
            }
        }
        return result
    }

    private fun textSizeSp(
        node: org.w3c.dom.Node,
        where: String,
    ): Int {
        val raw =
            node.attributes?.getNamedItemNS(androidNs, "textSize")?.nodeValue
                ?: throw AssertionError("$where must declare android:textSize")
        assertTrue("$where textSize must use sp (not dp): $raw", raw.endsWith("sp"))
        return raw.removeSuffix("sp").toInt()
    }

    @Test
    fun noTextSizeBelow12spInCoveredFiles() {
        for (relative in coveredFiles) {
            val file = repoFile(relative)
            val doc = parseXml(file)
            val all = doc.getElementsByTagName("*")
            for (i in 0 until all.length) {
                val element = all.item(i) as org.w3c.dom.Element
                val raw = element.getAttributeNS(androidNs, "textSize")
                if (raw.isEmpty()) continue
                val id = element.getAttributeNS(androidNs, "id").ifEmpty { element.nodeName }
                assertTrue(
                    "$relative $id textSize must use sp: $raw",
                    raw.endsWith("sp"),
                )
                val size = raw.removeSuffix("sp").toInt()
                assertTrue(
                    "$relative $id is ${size}sp, below the ${minMetadataSp}sp floor",
                    size >= minMetadataSp,
                )
            }
        }
    }

    @Test
    fun primaryTextAtLeast14sp() {
        for ((relative, ids) in primaryMinimums) {
            val file = repoFile(relative)
            val doc = parseXml(file)
            for ((id, minimum) in ids) {
                val node =
                    findNodeById(doc, id)
                        ?: throw AssertionError("$relative must contain $id")
                val size = textSizeSp(node, "$relative $id")
                assertTrue(
                    "$relative $id is ${size}sp, below the ${minimum}sp primary floor",
                    size >= minimum,
                )
            }
        }
    }

    @Test
    fun allLayoutFilesAreCovered() {
        val layoutDir = repoFile("app/src/main/res/layout")
        val onDisk =
            layoutDir.listFiles { file -> file.name.endsWith(".xml") }
                ?.map { "app/src/main/res/layout/${it.name}" }
                ?.sorted()
                ?: throw AssertionError("Could not list $layoutDir")
        assertTrue("No layout files found in $layoutDir", onDisk.isNotEmpty())
        for (relative in onDisk) {
            assertTrue(
                "$relative is not in coveredFiles — add it and fix its sub-14sp lines",
                relative in coveredFiles,
            )
        }
        for (relative in coveredFiles) {
            assertTrue(
                "$relative is in coveredFiles but no longer exists on disk",
                repoFile(relative).exists(),
            )
        }
    }

    @Test
    fun noFixedDpHeightOnTextControlsOrContainers() {
        val violations = mutableListOf<String>()
        val seenAllowlist = mutableSetOf<String>()
        for (relative in coveredFiles.distinct()) {
            val file = repoFile(relative)
            violations.addAll(collectFixedHeightViolations(parseXml(file), file.name, seenAllowlist))
        }
        assertTrue(
            "Fixed dp layout_height violations (use wrap_content + minHeight):\n${violations.joinToString("\n")}",
            violations.isEmpty(),
        )
        assertEquals(
            "fixedHeightContainerAllowlist contains stale entries no longer present in layouts",
            fixedHeightContainerAllowlist,
            seenAllowlist,
        )
    }

    @Test
    fun fixedHeightGuardCatchesFixedControlAndContainer() {
        val brokenLayout =
            """
            <?xml version="1.0" encoding="utf-8"?>
            <LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
                android:layout_width="match_parent"
                android:layout_height="36dp"
                android:orientation="horizontal">
                <Button
                    android:id="@+id/btn_fixed"
                    android:layout_width="match_parent"
                    android:layout_height="40dp"
                    android:text="Fixed"
                    android:textSize="14sp" />
            </LinearLayout>
            """.trimIndent()

        val violations = collectFixedHeightViolations(parseXmlString(brokenLayout), "broken.xml", mutableSetOf())
        assertEquals("Expected both fixed container and fixed button violations", 2, violations.size)
    }
}

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
private val fixedDpHeightRegex = Regex("^\\d+(?:\\.\\d+)?dp$")
private val textWidgetTags =
    setOf(
        "TextView",
        "Button",
        "EditText",
        "CheckBox",
        "RadioButton",
        "Switch",
        "ToggleButton",
        "AutoCompleteTextView",
        "AppCompatTextView",
        "AppCompatButton",
        "AppCompatEditText",
    )

/**
 * Non-row parent containers that intentionally declare a fixed dp height
 * (scrollable/grid viewports, fixed media/sticker tiles, and square avatar
 * frames). Every entry must stay present on disk; no new fixed-height
 * text-bearing container may be added without updating this list.
 */
private val fixedHeightContainerAllowlist =
    setOf(
        "dialog_media_picker.xml:FrameLayout:<no-id>:280dp",
        "item_gif_grid.xml:LinearLayout:<no-id>:100dp",
        "item_sticker_grid.xml:FrameLayout:<no-id>:72dp",
        "view_call_log_item.xml:FrameLayout:<no-id>:40dp",
        "view_chat_conversation.xml:FrameLayout:<no-id>:32dp",
        "view_chat_item.xml:FrameLayout:<no-id>:40dp",
        "view_in_call.xml:FrameLayout:<no-id>:96dp",
        "view_profile.xml:FrameLayout:@+id/layout_profile_avatar_container:88dp",
    )

private fun isTextBearingWidget(element: Element): Boolean {
    val simpleTag = element.tagName.substringAfterLast('.')
    return simpleTag in textWidgetTags ||
        element.getAttributeNS(ANDROID_NS, "textSize").isNotEmpty() ||
        element.getAttributeNS(ANDROID_NS, "text").isNotEmpty() ||
        element.getAttributeNS(ANDROID_NS, "hint").isNotEmpty()
}

private fun hasTextBearingDescendant(element: Element): Boolean {
    val children = element.childNodes
    for (i in 0 until children.length) {
        val child = children.item(i)
        if (child.nodeType == Node.ELEMENT_NODE) {
            val childEl = child as Element
            if (isTextBearingWidget(childEl) || hasTextBearingDescendant(childEl)) {
                return true
            }
        }
    }
    return false
}

private fun isDisallowedFixedHeight(element: Element): Boolean {
    val height = element.getAttributeNS(ANDROID_NS, "layout_height")
    val isFlexible =
        height.isEmpty() ||
            height == "wrap_content" ||
            height == "match_parent" ||
            (height == "0dp" && element.getAttributeNS(ANDROID_NS, "layout_weight").isNotEmpty())
    return !isFlexible && fixedDpHeightRegex.matches(height)
}

private fun collectFixedHeightViolations(
    doc: Document,
    fileName: String,
    seenAllowlist: MutableSet<String>,
): List<String> {
    val violations = mutableListOf<String>()
    val all = doc.getElementsByTagName("*")
    for (i in 0 until all.length) {
        val element = all.item(i) as Element
        if (!isDisallowedFixedHeight(element)) continue
        val height = element.getAttributeNS(ANDROID_NS, "layout_height")
        val id = element.getAttributeNS(ANDROID_NS, "id").ifEmpty { "<no-id>" }
        if (isTextBearingWidget(element)) {
            violations.add("$fileName <${element.tagName} $id> declares fixed layout_height=$height")
        } else if (hasTextBearingDescendant(element)) {
            val key = "$fileName:${element.tagName}:$id:$height"
            if (key in fixedHeightContainerAllowlist) {
                seenAllowlist.add(key)
            } else {
                violations.add(
                    "$fileName <${element.tagName} $id> holds text descendants with fixed layout_height=$height",
                )
            }
        }
    }
    return violations
}
