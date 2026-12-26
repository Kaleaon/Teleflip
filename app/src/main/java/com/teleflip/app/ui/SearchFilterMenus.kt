// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.widget.Toast
import com.teleflip.app.R
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.JumpToDatePolicy
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager
import java.util.TimeZone

/**
 * D-pad menu pickers for [SearchDialog]'s attachment, date, and group-sender
 * filters. Extracted so [SearchDialog] stays within complexity limits.
 */
internal object SearchFilterMenus {
    fun showAttachmentFilterMenu(
        context: Context,
        current: SearchFilterPolicy.AttachmentFilter,
        onSelected: (SearchFilterPolicy.AttachmentFilter) -> Unit,
    ) {
        val options =
            SearchFilterPolicy.AttachmentFilter.values().mapIndexed { idx, filter ->
                val prefix = if (filter == current) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_search_filter_menus_option, prefix, filter.menuLabel)) {
                    onSelected(filter)
                }
            }
        OptionsMenuDialog(context, "Filter by Type", options).show()
    }

    fun showDateFilterMenu(
        context: Context,
        current: SearchFilterPolicy.DateBounds,
        onDateFilterSelected: (SearchFilterPolicy.DateBounds) -> Unit,
        onJumpToDate: ((epochSec: Int) -> Unit)? = null,
    ) {
        val options = mutableListOf<MenuOption>()
        for (preset in SearchFilterPolicy.DatePreset.values()) {
            val isCurrent = !current.isActive && preset == SearchFilterPolicy.DatePreset.ANY
            val prefix = if (isCurrent) "✓ " else ""
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_search_filter_menus_option, prefix, preset.label)) {
                    val bounds =
                        SearchFilterPolicy.dateBoundsForPreset(
                            preset,
                            System.currentTimeMillis(),
                            TimeZone.getDefault(),
                        )
                    onDateFilterSelected(bounds)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_search_filter_menus_filter_by_date_yyyymmdd)) {
                KeypadTextDialog(context, "Filter date (YYYYMMDD)", numeric = true) { value ->
                    val bounds =
                        SearchFilterPolicy.singleDayBounds(
                            value,
                            System.currentTimeMillis(),
                            TimeZone.getDefault(),
                        )
                    if (bounds == null) {
                        Toast.makeText(
                            context,
                            "Enter a valid past date as YYYYMMDD, e.g. 20260115",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        onDateFilterSelected(bounds)
                    }
                }.show()
            },
        )
        if (onJumpToDate != null) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_search_filter_menus_jump_to_date_yyyymmdd)) {
                    KeypadTextDialog(context, "Jump to date (YYYYMMDD)", numeric = true) { value ->
                        val epochSec =
                            JumpToDatePolicy.parseDateInput(
                                value,
                                System.currentTimeMillis(),
                                TimeZone.getDefault(),
                            )
                        if (epochSec == null) {
                            Toast.makeText(
                                context,
                                "Enter a valid past date as YYYYMMDD, e.g. 20260115",
                                Toast.LENGTH_SHORT,
                            ).show()
                        } else {
                            onJumpToDate(epochSec)
                        }
                    }.show()
                },
            )
        }
        OptionsMenuDialog(context, "Filter by Date", options).show()
    }

    fun showSenderFilterMenu(
        context: Context,
        chatId: Long,
        telegramManager: TelegramManager,
        currentSenderId: Long?,
        onSelected: (userId: Long?, displayName: String?) -> Unit,
    ) {
        telegramManager.loadGroupMembers(chatId) { members, _ ->
            showSenderOptions(context, members, currentSenderId, onSelected)
        }
    }

    private fun showSenderOptions(
        context: Context,
        members: List<GroupMember>,
        currentSenderId: Long?,
        onSelected: (userId: Long?, displayName: String?) -> Unit,
    ) {
        val options = mutableListOf<MenuOption>()
        val anyPrefix = if (currentSenderId == null) "✓ " else ""
        options.add(
            MenuOption(1, UiText.resource(R.string.menu_search_filter_menus_any_sender, anyPrefix)) {
                onSelected(null, null)
            },
        )
        for (member in members) {
            val prefix = if (member.userId == currentSenderId) "✓ " else ""
            val label = "$prefix${member.name.ifBlank { "User #${member.userId}" }}"
            options.add(
                MenuOption(options.size + 1, label) {
                    onSelected(member.userId, member.name.ifBlank { "User #${member.userId}" })
                },
            )
        }
        OptionsMenuDialog(context, "Filter by Sender", options).show()
    }
}
