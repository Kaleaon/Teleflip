package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

enum class GroupCallConnectionState {
    IDLE,
    JOINING,
    CONNECTED,
    RECONNECTING,
    LEAVING,
    ENDED,
    ERROR,
}

data class GroupCallSummary(
    val groupCallId: Int,
    val title: String = "",
    val participantCount: Int = 0,
    val isActive: Boolean = false,
    val scheduledStartDate: Int = 0,
    val canBeManaged: Boolean = false,
    val isRtmpStream: Boolean = false,
)

data class GroupCallParticipantModel(
    val key: String,
    val senderUserId: Long = 0L,
    val senderChatId: Long = 0L,
    val displayName: String,
    val avatarLetters: String,
    val isCurrentUser: Boolean = false,
    val isSpeaking: Boolean = false,
    val isHandRaised: Boolean = false,
    val isMutedForAllUsers: Boolean = false,
    val isMutedForCurrentUser: Boolean = false,
    val canUnmuteSelf: Boolean = true,
    val canBeMutedForAllUsers: Boolean = false,
    val canBeUnmutedForAllUsers: Boolean = false,
    val order: String = "",
) {
    val isEffectivelyMuted: Boolean
        get() = isMutedForAllUsers || isMutedForCurrentUser

    fun toTdSender(): TdApi.MessageSender? =
        when {
            senderUserId != 0L -> TdApi.MessageSenderUser(senderUserId)
            senderChatId != 0L -> TdApi.MessageSenderChat(senderChatId)
            else -> null
        }
}

data class ActiveGroupCall(
    val groupCallId: Int,
    val chatId: Long,
    val chatTitle: String,
    val callTitle: String = "",
    val state: GroupCallConnectionState = GroupCallConnectionState.JOINING,
    val participantCount: Int = 0,
    val durationSec: Int = 0,
    val isMuted: Boolean = true,
    val canUnmuteSelf: Boolean = true,
    val isHandRaised: Boolean = false,
    val isListenOnly: Boolean = false,
    val canBeManaged: Boolean = false,
    val muteNewParticipants: Boolean = false,
    val scheduledStartDate: Int = 0,
    val isSpeakerOn: Boolean = false,
    val audioRoute: CallAudioRoute = CallAudioRoute.EARPIECE,
    val availableAudioRoutes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
    val participants: List<GroupCallParticipantModel> = emptyList(),
) {
    val isOngoing: Boolean
        get() =
            state != GroupCallConnectionState.ENDED &&
                state != GroupCallConnectionState.ERROR &&
                state != GroupCallConnectionState.IDLE
}

object GroupCallPolicy {
    const val MAX_PARTICIPANTS = 100

    fun senderKey(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> "u:${sender.userId}"
            is TdApi.MessageSenderChat -> "c:${sender.chatId}"
            else -> ""
        }

    fun avatarLettersOf(name: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "?"
        val parts = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return if (parts.size >= 2) {
            "${parts[0].first()}${parts[1].first()}".uppercase()
        } else {
            trimmed.take(1).uppercase()
        }
    }

    fun upsertParticipant(
        current: List<GroupCallParticipantModel>,
        incoming: GroupCallParticipantModel,
        removed: Boolean,
        maxSize: Int = MAX_PARTICIPANTS,
    ): List<GroupCallParticipantModel> {
        val byKey = LinkedHashMap<String, GroupCallParticipantModel>(current.size + 1)
        for (item in current) {
            byKey[item.key] = item
        }
        if (removed) {
            byKey.remove(incoming.key)
        } else {
            byKey[incoming.key] = incoming
        }
        return byKey.values
            .sortedWith(PARTICIPANT_COMPARATOR)
            .take(maxSize)
    }

    private val PARTICIPANT_COMPARATOR =
        compareByDescending<GroupCallParticipantModel> { it.isSpeaking }
            .thenByDescending { it.isHandRaised }
            .thenByDescending { it.order }
            .thenBy { it.displayName.lowercase() }
}
