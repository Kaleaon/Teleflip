// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/**
 * Pure notification gate (Joe-reported 1.0.7 bug (e): tapping a
 * notification doesn't clear it — Joe has to go back and manually
 * clear notifications after opening the chat).
 *
 * The defect was in TelegramManager.handleIncomingMessage: it posted
 * a notification for every new inbound message while
 * `backgroundPushEnabled`, with no check whether the chat was
 * currently open on screen. Two paths produced Joe's symptom:
 *
 * 1. TDLib replays a missed `UpdateNewMessage` when the app
 *    (re)connects — on 1.0.8 a cold start from the notification tap
 *    has no persistent message cache, so the replay re-posted the
 *    notification for the chat Joe had just opened, right after the
 *    tap's own auto-cancel had removed it.
 * 2. Any message arriving while Joe was already reading the chat
 *    posted a notification that sat in the shade until he cleared it
 *    by hand — nothing ever dismissed it, because MainActivity never
 *    cancelled a chat's notification on open; the only dismissal was
 *    the notification's own `setAutoCancel(true)`.
 *
 * The rule this pins: post a message notification only for a chat
 * Joe is NOT currently looking at. Kept dependency-free so it is
 * covered by plain JUnit. TelegramManager enforces it in
 * handleIncomingMessage (re-checked at post time inside the async
 * GetChat callback, where the chat may have opened mid-round-trip),
 * and MainActivity cancels the chat's notification outright in
 * openConversation, so a tap — or any other way of opening the chat
 * — clears the shade entry even if a replay raced ahead of it.
 */
object ChatNotificationGate {
    fun shouldPostMessageNotification(
        chatId: Long,
        openChatId: Long,
        alreadyPresent: Boolean,
        isOutgoing: Boolean,
        backgroundPushEnabled: Boolean,
        isMuted: Boolean,
    ): Boolean =
        backgroundPushEnabled &&
            !alreadyPresent &&
            !isOutgoing &&
            !isMuted &&
            chatId != openChatId
}
