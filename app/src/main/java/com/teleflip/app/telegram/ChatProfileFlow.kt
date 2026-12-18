package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.SlowModeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

/**
 * Chat-profile loading (private / basic-group / supergroup
 * detail assembly), extracted verbatim from TelegramManager
 * (CODE-01 slice 84). TelegramManager keeps a delegating stub;
 * the coroutine scope, query sender, shared chat map,
 * supergroup-to-chat map, slow-mode StateFlow, mute lookups,
 * clock-format lookup, slow-mode updater, group-member lookup,
 * and log tag arrive as seams so behaviour is unchanged.
 */
@Suppress("LongParameterList")
class ChatProfileFlow(
    private val scope: CoroutineScope,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val supergroupToChatIdMap: BoundedCache<Long, Long>,
    private val slowModeStates: MutableStateFlow<Map<Long, SlowModeState>>,
    private val isNotificationSettingsMuted: (TdApi.ChatNotificationSettings?, ChatType) -> Boolean,
    private val isChatMuted: (Long) -> Boolean,
    private val is24HourClock: () -> Boolean,
    private val updateSlowModeStateFromSupergroupInfo: (Long, Int, Double) -> Unit,
    private val getGroupMembers: (Long) -> List<GroupMember>,
    private val tag: String,
    private val updateOutgoingPaidMessageStarCount: (Long, Long) -> Unit = { _, _ -> },
) {
    fun loadChatProfile(
        chatId: Long,
        onResult: (ChatProfile) -> Unit,
    ) {
        val chatModel = chatMap[chatId]

        scope.launch {
            try {
                val chatObj =
                    withTimeoutOrNull(4000L) {
                        sendQuery(TdApi.GetChat(chatId))
                    } as? TdApi.Chat

                val title = chatObj?.title ?: chatModel?.title ?: "Chat"
                val chatType = chatModel?.chatType ?: ChatType.DIRECT
                val avatarPath = chatModel?.avatarPath
                val avatarLetters = chatModel?.avatarLetters ?: "TG"
                val isPremium = chatModel?.isPremium ?: false
                val isMuted =
                    chatObj?.notificationSettings?.let {
                        isNotificationSettingsMuted(it, chatType)
                    } ?: isChatMuted(chatId)

                var username = ""
                var phone = ""
                var bio = ""
                var memberCount = 0
                var statusText = ""
                var profileUserId = 0L
                var firstName = ""
                var lastName = ""
                var isContact = false

                val directUserId =
                    when (val type = chatObj?.type) {
                        is TdApi.ChatTypePrivate -> type.userId
                        is TdApi.ChatTypeSecret -> type.userId
                        else -> 0L
                    }

                if (directUserId != 0L) {
                    val userObj =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetUser(directUserId))
                        } as? TdApi.User
                    val fullInfo =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetUserFullInfo(directUserId))
                        } as? TdApi.UserFullInfo

                    if (userObj != null) {
                        profileUserId = userObj.id
                        firstName = userObj.firstName ?: ""
                        lastName = userObj.lastName ?: ""
                        isContact = userObj.isContact
                        username = userObj.usernames?.activeUsernames?.firstOrNull()?.let { "@$it" } ?: ""
                        phone = userObj.phoneNumber ?: ""
                        statusText = userStatusText(userObj.status, is24Hour = is24HourClock())
                    }
                    bio = fullInfo?.bio?.text ?: ""
                    if (fullInfo != null) {
                        updateOutgoingPaidMessageStarCount(chatId, fullInfo.outgoingPaidMessageStarCount)
                    }
                } else if (chatObj?.type is TdApi.ChatTypeBasicGroup) {
                    val basicGroupId = (chatObj.type as TdApi.ChatTypeBasicGroup).basicGroupId
                    val groupFull =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetBasicGroupFullInfo(basicGroupId))
                        } as? TdApi.BasicGroupFullInfo
                    bio = groupFull?.description ?: ""
                    memberCount = groupFull?.members?.size ?: 0
                    statusText = "$memberCount members"
                } else if (chatObj?.type is TdApi.ChatTypeSupergroup) {
                    val supergroupId = (chatObj.type as TdApi.ChatTypeSupergroup).supergroupId
                    supergroupToChatIdMap[supergroupId] = chatId
                    val supergroupFull =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetSupergroupFullInfo(supergroupId))
                        } as? TdApi.SupergroupFullInfo
                    bio = supergroupFull?.description ?: ""
                    memberCount = supergroupFull?.memberCount ?: 0
                    statusText = if (chatType == ChatType.CHANNEL) "$memberCount subscribers" else "$memberCount members"
                    if (!supergroupFull?.inviteLink?.inviteLink.isNullOrBlank()) {
                        username = supergroupFull?.inviteLink?.inviteLink ?: ""
                    }
                    if (supergroupFull != null) {
                        updateSlowModeStateFromSupergroupInfo(
                            chatId,
                            supergroupFull.slowModeDelay,
                            supergroupFull.slowModeDelayExpiresIn,
                        )
                        updateOutgoingPaidMessageStarCount(
                            chatId,
                            supergroupFull.outgoingPaidMessageStarCount,
                        )
                    }
                }

                val membersList =
                    if (chatType == ChatType.GROUP || chatType == ChatType.CHANNEL) {
                        getGroupMembers(chatId)
                    } else {
                        emptyList()
                    }
                val profile =
                    ChatProfile(
                        chatId = chatId,
                        title = title,
                        chatType = chatType,
                        avatarPath = avatarPath,
                        avatarLetters = avatarLetters,
                        statusText = statusText,
                        username = username,
                        phoneNumber = phone,
                        bio = bio,
                        memberCount = if (memberCount > 0) memberCount else membersList.size,
                        isMuted = isMuted,
                        isPremium = isPremium,
                        isForum = chatModel?.isForum ?: false,
                        isSecretChat = chatModel?.isSecretChat ?: false,
                        selfDestructTimerSec = chatModel?.selfDestructTimerSec ?: 0,
                        members = membersList,
                        slowModeDelay =
                            (chatObj?.type as? TdApi.ChatTypeSupergroup)?.let {
                                slowModeStates.value[chatId]?.delaySeconds ?: 0
                            } ?: 0,
                        slowModeDelayExpiresIn =
                            (chatObj?.type as? TdApi.ChatTypeSupergroup)?.let {
                                slowModeStates.value[chatId]?.remainingSeconds()?.toDouble() ?: 0.0
                            } ?: 0.0,
                        userId = profileUserId,
                        firstName = firstName,
                        lastName = lastName,
                        isContact = isContact,
                    )

                try {
                    withContext(Dispatchers.Main) {
                        onResult(profile)
                    }
                } catch (e: Throwable) {
                    onResult(profile)
                }
            } catch (e: Exception) {
                Log.e(tag, "Failed to load chat profile: ${e.message}")
                val fallbackType = chatModel?.chatType ?: ChatType.DIRECT
                val fallbackMembers =
                    if (fallbackType == ChatType.GROUP || fallbackType == ChatType.CHANNEL) {
                        getGroupMembers(chatId)
                    } else {
                        emptyList()
                    }
                val fallback =
                    ChatProfile(
                        chatId = chatId,
                        title = chatModel?.title ?: "Chat",
                        chatType = fallbackType,
                        avatarPath = chatModel?.avatarPath,
                        avatarLetters = chatModel?.avatarLetters ?: "TG",
                        statusText = "Details unavailable",
                        isPremium = chatModel?.isPremium ?: false,
                        isForum = chatModel?.isForum ?: false,
                        isSecretChat = chatModel?.isSecretChat ?: false,
                        selfDestructTimerSec = chatModel?.selfDestructTimerSec ?: 0,
                        members = fallbackMembers,
                    )
                try {
                    withContext(Dispatchers.Main) {
                        onResult(fallback)
                    }
                } catch (e: Throwable) {
                    onResult(fallback)
                }
            }
        }
    }
}
