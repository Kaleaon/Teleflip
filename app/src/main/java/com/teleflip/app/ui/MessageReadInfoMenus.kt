// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.messageReadDate
import com.teleflip.app.telegram.messageViewers
import org.drinkless.tdlib.TdApi
import java.text.DateFormat
import java.util.Date

/**
 * On-demand "Seen by / Read Info" coordinator for outbound messages.
 * Kept in its own holder so TelegramFeatureMenus stays under detekt's
 * LargeClass / TooManyFunctions thresholds.
 */
class MessageReadInfoMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val notify: (String, Boolean) -> Unit,
) {
    fun show(message: MessageModel) {
        api().properties(message.chatId, message.id) { result ->
            display(result) { props ->
                when {
                    props.canGetViewers -> showViewers(message)
                    props.canGetReadDate -> showReadDate(message)
                    else -> notify("Read info is not available for this message", false)
                }
            }
        }
    }

    private fun showViewers(message: MessageModel) {
        api().messageViewers(message.chatId, message.id) { result ->
            display(result) { viewers ->
                if (viewers.isEmpty()) {
                    notify("Not seen by anyone yet", false)
                    return@display
                }
                val options =
                    viewers.mapIndexed { index, viewer ->
                        MenuOption(index + 1, formatViewerLabel(viewer)) {}
                    }
                menu("Seen by (${viewers.size})", options)
            }
        }
    }

    private fun showReadDate(message: MessageModel) {
        api().messageReadDate(message.chatId, message.id) { result ->
            display(result) { readDate ->
                menu(
                    "Read Info\n${formatReadDate(readDate)}",
                    listOf(MenuOption(1, UiText.resource(R.string.menu_message_read_info_menus_close)) {}),
                )
            }
        }
    }

    private fun <T> display(
        result: Result<T>,
        action: (T) -> Unit,
    ) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            result.fold(
                onSuccess = action,
                onFailure = { notify(it.message ?: "Telegram operation failed", true) },
            )
        }
    }

    private fun formatViewerLabel(viewer: TdApi.MessageViewer): String {
        val name = resolveViewerName(viewer.userId)
        return if (viewer.viewDate > 0) {
            "$name • ${formatTimestamp(viewer.viewDate)}"
        } else {
            name
        }
    }

    private fun resolveViewerName(userId: Long): String {
        val user = manager.userCache[userId]
        val fullName =
            user?.let { "${it.firstName.orEmpty()} ${it.lastName.orEmpty()}".trim() }
                .orEmpty()
        if (fullName.isNotEmpty()) return fullName
        val username =
            user?.usernames?.activeUsernames?.firstOrNull()
                ?.takeIf { it.isNotBlank() }
        if (username != null) return "@$username"
        return if (userId > 0L) "User $userId" else "Unknown user"
    }

    private fun formatReadDate(readDate: TdApi.MessageReadDate): String =
        when (readDate) {
            is TdApi.MessageReadDateRead ->
                if (readDate.readDate > 0) {
                    "Read at ${formatTimestamp(readDate.readDate)}"
                } else {
                    "Read"
                }
            is TdApi.MessageReadDateUnread -> "Not read yet"
            is TdApi.MessageReadDateTooOld -> "Read time unavailable (message is too old)"
            is TdApi.MessageReadDateUserPrivacyRestricted -> "Read time hidden by recipient's privacy settings"
            is TdApi.MessageReadDateMyPrivacyRestricted -> "Read time hidden by your privacy settings"
            else -> "Read info unavailable"
        }

    private fun formatTimestamp(epochSeconds: Int): String =
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            .format(Date(epochSeconds.toLong() * 1000L))
}
