package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BlockedChatLabel
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.ProfilePhotoItem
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
    private val localFilePath: (TdApi.File) -> String? = ::defaultLocalFilePath,
) {
    companion object {
        private const val PROFILE_PHOTOS_LIMIT = 100
        private const val GROUPS_IN_COMMON_LIMIT = 100
        private const val GROUPS_IN_COMMON_TIMEOUT_MS = 4000L
        private const val CHAT_FALLBACK_TIMEOUT_MS = 3000L
        private const val BIG_AVATAR_DIMENSION_PX = 640

        private fun defaultLocalFilePath(file: TdApi.File): String? {
            val local = file.local ?: return null
            return local.path?.takeIf { local.isDownloadingCompleted && it.isNotBlank() }
        }
    }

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
                val blockListState =
                    if (chatObj != null) {
                        blockListStateOf(chatObj.blockList)
                    } else {
                        chatModel?.blockListState ?: BlockedChatLabel.NONE
                    }

                var username = ""
                var phone = ""
                var bio = ""
                var memberCount = 0
                var statusText = ""
                var profileUserId = 0L
                var firstName = ""
                var lastName = ""
                var isContact = false
                var profilePhotos: List<ProfilePhotoItem> = emptyList()
                var groupInCommonCount = 0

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
                    groupInCommonCount = fullInfo?.groupInCommonCount ?: 0
                    if (fullInfo != null) {
                        updateOutgoingPaidMessageStarCount(chatId, fullInfo.outgoingPaidMessageStarCount)
                    }
                    val userPhotos =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetUserProfilePhotos(directUserId, 0, PROFILE_PHOTOS_LIMIT))
                        } as? TdApi.ChatPhotos
                    profilePhotos = extractUserProfilePhotos(userPhotos)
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

                if (profilePhotos.isEmpty()) {
                    profilePhotos = extractBigChatPhoto(chatObj?.photo?.big)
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
                        profilePhotos = profilePhotos,
                        groupInCommonCount = groupInCommonCount,
                        blockListState = blockListState,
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
                        blockListState = chatModel?.blockListState ?: BlockedChatLabel.NONE,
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

    fun loadGroupsInCommon(
        userId: Long,
        offsetChatId: Long = 0L,
        limit: Int = GROUPS_IN_COMMON_LIMIT,
        onResult: (List<ChatModel>, String?) -> Unit,
    ) {
        if (userId <= 0L) {
            scope.launch {
                deliverGroupsInCommon(emptyList(), "Unable to load groups in common", onResult)
            }
            return
        }

        scope.launch {
            try {
                val response =
                    withTimeoutOrNull(GROUPS_IN_COMMON_TIMEOUT_MS) {
                        sendQuery(TdApi.GetGroupsInCommon(userId, offsetChatId, limit))
                    }
                when (response) {
                    is TdApi.Chats -> {
                        val groups = resolveCommonGroupChats(response.chatIds)
                        deliverGroupsInCommon(groups, null, onResult)
                    }
                    is TdApi.Error -> {
                        deliverGroupsInCommon(emptyList(), response.message.ifBlank { "Unable to load groups in common" }, onResult)
                    }
                    else -> {
                        deliverGroupsInCommon(emptyList(), "Unable to load groups in common", onResult)
                    }
                }
            } catch (e: Exception) {
                Log.e(tag, "Failed to load groups in common: ${e.message}")
                deliverGroupsInCommon(emptyList(), e.message ?: "Unable to load groups in common", onResult)
            }
        }
    }

    private suspend fun resolveCommonGroupChats(chatIds: LongArray?): List<ChatModel> {
        if (chatIds == null || chatIds.isEmpty()) return emptyList()
        val resolved = ArrayList<ChatModel>(chatIds.size)
        for (chatId in chatIds) {
            val cached = chatMap[chatId]
            if (cached != null) {
                resolved.add(cached)
                continue
            }
            val chatObj =
                withTimeoutOrNull(CHAT_FALLBACK_TIMEOUT_MS) {
                    sendQuery(TdApi.GetChat(chatId))
                } as? TdApi.Chat
            if (chatObj != null) {
                resolved.add(buildFallbackGroupChatModel(chatObj))
            }
        }
        return resolved
    }

    private fun buildFallbackGroupChatModel(chatObj: TdApi.Chat): ChatModel {
        val title = chatObj.title?.takeIf { it.isNotBlank() } ?: "Group #${chatObj.id}"
        val chatType =
            if ((chatObj.type as? TdApi.ChatTypeSupergroup)?.isChannel == true) {
                ChatType.CHANNEL
            } else {
                ChatType.GROUP
            }
        val avatarLetters =
            title
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.first().uppercaseChar() }
                .joinToString("")
                .ifEmpty { "GR" }
        val smallPhoto = chatObj.photo?.small
        val isMuted =
            chatObj.notificationSettings?.let {
                isNotificationSettingsMuted(it, chatType)
            } ?: isChatMuted(chatObj.id)
        return ChatModel(
            id = chatObj.id,
            title = title,
            lastMessage = "",
            time = "",
            unreadCount = chatObj.unreadCount,
            chatType = chatType,
            avatarLetters = avatarLetters,
            avatarPath = smallPhoto?.let { localFilePath(it) },
            avatarFileId = smallPhoto?.id ?: 0,
            isMuted = isMuted,
        )
    }

    private suspend fun deliverGroupsInCommon(
        groups: List<ChatModel>,
        error: String?,
        onResult: (List<ChatModel>, String?) -> Unit,
    ) {
        try {
            withContext(Dispatchers.Main) {
                onResult(groups, error)
            }
        } catch (_: Throwable) {
            onResult(groups, error)
        }
    }

    private fun extractUserProfilePhotos(chatPhotos: TdApi.ChatPhotos?): List<ProfilePhotoItem> {
        val photos = chatPhotos?.photos ?: return emptyList()
        return photos.mapNotNull { chatPhoto ->
            val largest =
                chatPhoto.sizes
                    ?.filter { it.photo != null && it.photo.id != 0 }
                    ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                    ?: return@mapNotNull null
            ProfilePhotoItem(
                photoId = chatPhoto.id,
                fileId = largest.photo.id,
                localPath = localFilePath(largest.photo),
                width = largest.width,
                height = largest.height,
                addedDate = chatPhoto.addedDate,
            )
        }
    }

    private fun extractBigChatPhoto(bigFile: TdApi.File?): List<ProfilePhotoItem> {
        if (bigFile == null || bigFile.id == 0) return emptyList()
        return listOf(
            ProfilePhotoItem(
                photoId = 0L,
                fileId = bigFile.id,
                localPath = localFilePath(bigFile),
                width = BIG_AVATAR_DIMENSION_PX,
                height = BIG_AVATAR_DIMENSION_PX,
            ),
        )
    }
}
