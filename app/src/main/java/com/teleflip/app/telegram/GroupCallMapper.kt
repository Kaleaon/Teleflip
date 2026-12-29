package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupCallParticipantModel
import com.teleflip.app.model.GroupCallPolicy
import com.teleflip.app.model.GroupCallSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.TdApi

/**
 * Pure TDLib-to-model mapping helpers for Group Voice Chat metadata and participants.
 */
internal object GroupCallMapper {
    private const val MAX_CACHED_SUMMARIES = 50

    fun applyMetadata(
        groupCall: TdApi.GroupCall,
        summaries: MutableStateFlow<Map<Int, GroupCallSummary>>,
    ): GroupCallSummary {
        val summary =
            GroupCallSummary(
                groupCallId = groupCall.id,
                title = groupCall.title.orEmpty(),
                participantCount = groupCall.participantCount,
                isActive = groupCall.isActive,
                scheduledStartDate = groupCall.scheduledStartDate,
                canBeManaged = groupCall.canBeManaged,
                isRtmpStream = groupCall.isRtmpStream,
            )
        summaries.update { existing ->
            val next = LinkedHashMap<Int, GroupCallSummary>(existing.size + 1)
            next.putAll(existing)
            if (!groupCall.isActive && groupCall.scheduledStartDate == 0) {
                next.remove(groupCall.id)
            } else {
                next[groupCall.id] = summary
                while (next.size > MAX_CACHED_SUMMARIES) {
                    val firstKey = next.keys.firstOrNull() ?: break
                    next.remove(firstKey)
                }
            }
            next
        }
        return summary
    }

    fun mapParticipant(
        participant: TdApi.GroupCallParticipant,
        userCache: BoundedCache<Long, TdApi.User>,
        chatMap: Map<Long, ChatModel>,
    ): GroupCallParticipantModel {
        val sender = participant.participantId
        val userId = (sender as? TdApi.MessageSenderUser)?.userId ?: 0L
        val chatId = (sender as? TdApi.MessageSenderChat)?.chatId ?: 0L
        val displayName = resolveParticipantName(sender, participant.isCurrentUser, userCache, chatMap)
        return GroupCallParticipantModel(
            key = GroupCallPolicy.senderKey(sender),
            senderUserId = userId,
            senderChatId = chatId,
            displayName = displayName,
            avatarLetters = GroupCallPolicy.avatarLettersOf(displayName),
            isCurrentUser = participant.isCurrentUser,
            isSpeaking = participant.isSpeaking,
            isHandRaised = participant.isHandRaised,
            isMutedForAllUsers = participant.isMutedForAllUsers,
            isMutedForCurrentUser = participant.isMutedForCurrentUser,
            canUnmuteSelf = participant.canUnmuteSelf,
            canBeMutedForAllUsers = participant.canBeMutedForAllUsers,
            canBeUnmutedForAllUsers = participant.canBeUnmutedForAllUsers,
            order = participant.order.orEmpty(),
        )
    }

    private fun resolveParticipantName(
        sender: TdApi.MessageSender?,
        isCurrentUser: Boolean,
        userCache: BoundedCache<Long, TdApi.User>,
        chatMap: Map<Long, ChatModel>,
    ): String {
        if (isCurrentUser) return "You"
        return when (sender) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                val fullName =
                    if (user != null) {
                        listOfNotNull(user.firstName, user.lastName).filter { it.isNotBlank() }.joinToString(" ")
                    } else {
                        ""
                    }
                fullName.ifBlank { chatMap[sender.userId]?.title ?: "Member ${sender.userId}" }
            }
            is TdApi.MessageSenderChat -> chatMap[sender.chatId]?.title ?: "Group"
            else -> "Participant"
        }
    }
}
