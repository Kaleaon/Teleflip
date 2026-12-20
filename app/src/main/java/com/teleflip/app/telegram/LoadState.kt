package com.teleflip.app.telegram

/**
 * Explicit loading lifecycle state for TDLib-backed chat lists and
 * per-chat / per-topic message history requests.
 */
enum class LoadState {
    IDLE,
    LOADING,
    LOADED,
    ERROR,
}

/**
 * Key identifying a message history load scope: whole-chat history uses
 * [topicId] == 0L, while forum topic history uses the active topic's thread id.
 */
data class MessageLoadKey(
    val chatId: Long,
    val topicId: Long = 0L,
)
