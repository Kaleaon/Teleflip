// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel

/*
 * Pin-state rules: decide what a chat's pinned flag, list order and
 * pinned-message ids should be when TDLib hands us a snapshot, a
 * last-message update, or a pin/unpin event.
 *
 * Why this file exists (Joe-reported 1.0.7 bug, Dec 3 2026: "1.0.7
 * unpins chats and unpins messages; pinned state does not survive"):
 * pin changes are ALWAYS delivered by TDLib as `UpdateChatPosition`,
 * so a `TdApi.Chat` snapshot (`UpdateNewChat` / `GetChat` result) can
 * be stale relative to a pin toggle that already landed — a `GetChat`
 * response sent before the toggle can arrive after the position
 * update that confirmed it. The snapshot must therefore only
 * INITIALIZE a chat that has no live model yet, never overwrite the
 * live model's pin or order. The same staleness applied to
 * `UpdateChatLastMessage` positions, which defaulted a missing main
 * position to "not pinned" instead of keeping the live value.
 * Pinned-message ids are in-memory only (`TdApi.Chat` carries no
 * pinned-message field), so they also need a server-truth seed
 * (`SearchChatMessages` with the pinned filter) and a mirror of
 * `UpdateMessageIsPinned` into the chat model, or the banner loses
 * them on every restart and never learns about pins from another
 * device.
 *
 * Kept free of Android and manager state so it compiles and
 * unit-tests without the app: [TelegramManager] applies these rules
 * in `addOrUpdateChat`, `updateChatLastMessage`, the
 * `UpdateMessageIsPinned` branch, and the pinned-message seed.
 */

/**
 * Pin flag from a `TdApi.Chat` snapshot: a live model wins over a
 * possibly-stale snapshot; a chat with no live model yet takes the
 * snapshot's main-position flag (false when the snapshot has none).
 */
fun resolveSnapshotPinned(
    existingIsPinned: Boolean?,
    snapshotIsPinned: Boolean?,
): Boolean = existingIsPinned ?: snapshotIsPinned ?: false

/** List order from a `TdApi.Chat` snapshot: same rule as [resolveSnapshotPinned]. */
fun resolveSnapshotOrder(
    existingOrder: Long?,
    snapshotOrder: Long?,
): Long = existingOrder ?: snapshotOrder ?: 0L

/**
 * Pin flag from an `UpdateChatLastMessage`: the update stream is
 * ordered, so a main position carried by the update is fresh and
 * wins; when the update carries no main position (chat not in the
 * main list) the live value is kept instead of defaulting to false.
 */
fun resolveLastMessagePinned(
    oldIsPinned: Boolean,
    mainPositionIsPinned: Boolean?,
): Boolean = mainPositionIsPinned ?: oldIsPinned

/** List order from an `UpdateChatLastMessage`: same rule as [resolveLastMessagePinned]. */
fun resolveLastMessageOrder(
    oldOrder: Long,
    mainPositionOrder: Long?,
): Long = mainPositionOrder ?: oldOrder

/**
 * Mirror one `UpdateMessageIsPinned` into the chat's pinned-message
 * id list (the list the pinned banner reads): add the id on pin,
 * drop it on unpin, keep the existing order otherwise.
 */
fun applyMessagePin(
    currentIds: List<Long>,
    messageId: Long,
    isPinned: Boolean,
): List<Long> =
    if (isPinned) {
        if (currentIds.contains(messageId)) currentIds else currentIds + messageId
    } else {
        currentIds.filter { it != messageId }
    }

/**
 * Chat-list order, official-client style: pinned chats first, then
 * by TDLib list order, then newest last message, with chat id as
 * the final tie-break (TDLib sorts a list by (order, chat.id)
 * descending). The id tie-break matters for stability: chats whose
 * order has not synced yet all sit at order 0, and without a total
 * order their relative places depended on map insertion order, so
 * the list reshuffled under the D-pad cursor on every flush
 * (Joe-reported Dec 19 2026: pinned groups not at the top, list
 * jumping around). One pure function so the live flush and the
 * cache restore emit the exact same order.
 */
fun sortChatsPinnedFirst(chats: List<ChatModel>): List<ChatModel> =
    chats.sortedWith(
        compareByDescending<ChatModel> { it.isPinned }
            .thenByDescending { it.order }
            .thenByDescending { it.lastMessageDate }
            .thenByDescending { it.lastMessageId }
            .thenByDescending { it.id },
    )

/**
 * Seed pinned-message ids from a server-truth search (pinned filter):
 * union with what the model already knows, de-duplicated and sorted
 * oldest-first (so the newest pinned id is last, matching the
 * model's `pinnedMessageId` convention). The union never drops a
 * locally-known pin; a live unpin is removed by [applyMessagePin]
 * when its `UpdateMessageIsPinned` arrives.
 */
fun mergePinnedSeed(
    currentIds: List<Long>,
    seedIds: List<Long>,
): List<Long> = (currentIds + seedIds).distinct().sorted()
