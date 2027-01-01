package com.teleflip.app.telegram

import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.model.PaidMessageSettingsPolicy
import com.teleflip.app.model.SlowModePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Group/channel info editing (parity C1): load title/description
 * and rights, flip member permissions, and update title,
 * description, and photo, extracted verbatim from
 * TelegramManager (CODE-01 slice 74). TelegramManager keeps
 * delegating stubs for every entry point; the coroutine scope,
 * TDLib client lookup, query funnel, and chat-title applier
 * arrive as seams so behaviour is unchanged.
 */
class GroupInfoEditFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val applyChatTitle: (Long, String) -> Unit,
    private val onPaidMessageStarCountUpdated: (Long, Long) -> Unit = { _, _ -> },
    private val onAutomaticTranslationUpdated: (Long, Boolean) -> Unit = { _, _ -> },
) {
    /**
     * C1 slice 1: current title/description of a group or channel
     * plus whether Joe holds the change-info right, so the editor
     * is only offered when a save can actually land.
     */
    fun loadGroupInfo(
        chatId: Long,
        onResult: (GroupInfoEditPolicy.Info?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("GroupInfoEditFlow"))
            return
        }
        scope.launch {
            try {
                val info = groupInfoState(chatId)
                withContext(Dispatchers.Main) { onResult(info, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not load group info")
                }
            }
        }
    }

    private suspend fun groupInfoState(chatId: Long): GroupInfoEditPolicy.Info {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        var slowModeDelay: Int? = null
        var paidMessageStarCount: Long? = null
        var canEnablePaidMessages = false
        var canToggleAggressiveAntiSpam = false
        var canHideMembers = false
        var hasAutomaticTranslation: Boolean? = null
        val description =
            when (val type = chat.type) {
                is TdApi.ChatTypeBasicGroup -> {
                    val full =
                        sendQuery(TdApi.GetBasicGroupFullInfo(type.basicGroupId))
                            as? TdApi.BasicGroupFullInfo
                    full?.description.orEmpty()
                }
                is TdApi.ChatTypeSupergroup -> {
                    val full =
                        sendQuery(TdApi.GetSupergroupFullInfo(type.supergroupId))
                            as? TdApi.SupergroupFullInfo
                    val supergroup =
                        runCatching {
                            sendQuery(TdApi.GetSupergroup(type.supergroupId)) as? TdApi.Supergroup
                        }.getOrNull()
                    if (!type.isChannel) {
                        slowModeDelay = full?.slowModeDelay
                    } else {
                        hasAutomaticTranslation = supergroup?.hasAutomaticTranslation ?: false
                    }
                    canEnablePaidMessages = full?.canEnablePaidMessages == true
                    canToggleAggressiveAntiSpam = full?.canToggleAggressiveAntiSpam == true
                    canHideMembers = full?.canHideMembers == true
                    paidMessageStarCount =
                        (supergroup?.paidMessageStarCount ?: full?.outgoingPaidMessageStarCount ?: 0L)
                            .coerceAtLeast(0L)
                    full?.description.orEmpty()
                }
                else -> error("Only groups and channels have editable info")
            }
        val (status, adminRights) = loadSelfStatus(chatId)
        val isSupergroup = chat.type is TdApi.ChatTypeSupergroup
        val isChannel =
            (chat.type as? TdApi.ChatTypeSupergroup)?.isChannel == true
        return GroupInfoEditPolicy.Info(
            title = chat.title.orEmpty(),
            description = description,
            canEdit =
                GroupInfoEditPolicy.canEdit(
                    status = status,
                    adminCanChangeInfo = adminRights?.canChangeInfo == true,
                    memberCanChangeInfo = chat.permissions?.canChangeInfo == true,
                ),
            hasPhoto = chat.photo != null,
            canManagePermissions =
                GroupInfoEditPolicy.canManagePermissions(
                    status = status,
                    adminCanRestrictMembers = adminRights?.canRestrictMembers == true,
                    isChannel = isChannel,
                ),
            permissions = chat.permissions?.let { memberPermissionsOf(it) },
            canSetSlowMode =
                SlowModePolicy.canSet(
                    status = status,
                    adminCanRestrictMembers = adminRights?.canRestrictMembers == true,
                    isSupergroup = slowModeDelay != null,
                ),
            slowModeDelay = slowModeDelay,
            canSetPaidMessages =
                PaidMessageSettingsPolicy.canSet(
                    status = status,
                    adminCanChangeInfo = adminRights?.canChangeInfo == true,
                    isSupergroup = isSupergroup,
                    canEnablePaidMessages = canEnablePaidMessages,
                    currentStarCount = paidMessageStarCount ?: 0L,
                ),
            paidMessageStarCount = paidMessageStarCount,
            isChannel = isChannel,
            canManageGroupSettings =
                GroupSettingsPolicy.canOpenSettings(
                    status = status,
                    adminCanChangeInfo = adminRights?.canChangeInfo == true,
                    isSupergroup = isSupergroup,
                    isChannel = isChannel,
                    adminCanManageDirectMessages = adminRights?.canManageDirectMessages == true,
                    canToggleAggressiveAntiSpam = canToggleAggressiveAntiSpam,
                    canHideMembers = canHideMembers,
                ),
            canToggleAutomaticTranslation =
                GroupInfoEditPolicy.canToggleAutomaticTranslation(
                    status = status,
                    adminCanChangeInfo = adminRights?.canChangeInfo == true,
                    isChannel = isChannel,
                ),
            hasAutomaticTranslation = hasAutomaticTranslation,
        )
    }

    private suspend fun loadSelfStatus(chatId: Long): Pair<GroupInfoEditPolicy.SelfStatus, TdApi.ChatAdministratorRights?> {
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)))
                as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator -> GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember -> GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        val adminRights =
            (self.status as? TdApi.ChatMemberStatusAdministrator)?.rights
        return status to adminRights
    }

    // Flag order matches GroupInfoEditPolicy.PermissionKey order.
    private fun memberPermissionsOf(permissions: TdApi.ChatPermissions): GroupInfoEditPolicy.MemberPermissions =
        GroupInfoEditPolicy.MemberPermissions(
            listOf(
                permissions.canSendBasicMessages,
                permissions.canSendAudios,
                permissions.canSendDocuments,
                permissions.canSendPhotos,
                permissions.canSendVideos,
                permissions.canSendVideoNotes,
                permissions.canSendVoiceNotes,
                permissions.canSendPolls,
                permissions.canSendOtherMessages,
                permissions.canAddLinkPreviews,
                permissions.canReactToMessages,
                permissions.canEditTag,
                permissions.canChangeInfo,
                permissions.canInviteUsers,
                permissions.canPinMessages,
                permissions.canCreateTopics,
            ),
        )

    private fun tdPermissionsOf(permissions: GroupInfoEditPolicy.MemberPermissions): TdApi.ChatPermissions {
        fun allowed(key: GroupInfoEditPolicy.PermissionKey) = permissions.isAllowed(key)
        return TdApi.ChatPermissions().apply {
            canSendBasicMessages = allowed(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES)
            canSendAudios = allowed(GroupInfoEditPolicy.PermissionKey.SEND_AUDIOS)
            canSendDocuments = allowed(GroupInfoEditPolicy.PermissionKey.SEND_DOCUMENTS)
            canSendPhotos = allowed(GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS)
            canSendVideos = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VIDEOS)
            canSendVideoNotes = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VIDEO_NOTES)
            canSendVoiceNotes = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VOICE_NOTES)
            canSendPolls = allowed(GroupInfoEditPolicy.PermissionKey.SEND_POLLS)
            canSendOtherMessages = allowed(GroupInfoEditPolicy.PermissionKey.SEND_OTHER)
            canAddLinkPreviews = allowed(GroupInfoEditPolicy.PermissionKey.ADD_LINK_PREVIEWS)
            canReactToMessages = allowed(GroupInfoEditPolicy.PermissionKey.REACT)
            canEditTag = allowed(GroupInfoEditPolicy.PermissionKey.EDIT_TAG)
            canChangeInfo = allowed(GroupInfoEditPolicy.PermissionKey.CHANGE_INFO)
            canInviteUsers = allowed(GroupInfoEditPolicy.PermissionKey.INVITE_USERS)
            canPinMessages = allowed(GroupInfoEditPolicy.PermissionKey.PIN_MESSAGES)
            canCreateTopics = allowed(GroupInfoEditPolicy.PermissionKey.CREATE_TOPICS)
        }
    }

    /**
     * C1 slice 3: flip one member permission. The current set is
     * re-read and sent back whole with only [key] changed, so no
     * other permission is reset; the restrict-members right is
     * re-checked before sending. UpdateChatPermissions refreshes
     * the chat on every client.
     */
    fun updateGroupPermission(
        chatId: Long,
        key: GroupInfoEditPolicy.PermissionKey,
        allowed: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupInfoEditFlow"))
            return
        }
        scope.launch {
            try {
                val info = groupInfoState(chatId)
                if (!info.canManagePermissions) {
                    error("You need the Restrict members permission to change these")
                }
                val current = info.permissions ?: error("Member permissions are unavailable")
                sendQuery(
                    TdApi.SetChatPermissions(
                        chatId,
                        tdPermissionsOf(current.withPermission(key, allowed)),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change member permissions")
                }
            }
        }
    }

    /**
     * C1 slice 4: set the supergroup slow-mode delay. Only the
     * fixed Telegram steps are sent, and the restrict-members
     * right is re-checked before sending.
     * UpdateSupergroupFullInfo refreshes the banner state.
     */
    fun updateGroupSlowMode(
        chatId: Long,
        delaySeconds: Int,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (delaySeconds !in SlowModePolicy.DELAYS) {
            onResult(false, "That slow mode delay is not available")
            return
        }
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupInfoEditFlow"))
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canSetSlowMode) {
                    error("You need the Restrict members permission to change slow mode")
                }
                sendQuery(TdApi.SetChatSlowModeDelay(chatId, delaySeconds))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change slow mode")
                }
            }
        }
    }

    fun updateGroupPaidMessageStarCount(
        chatId: Long,
        starCount: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (!PaidMessageSettingsPolicy.isValidStarCount(starCount)) {
            onResult(
                false,
                "Star price must be between 0 and ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}",
            )
            return
        }
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupInfoEditFlow"))
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canSetPaidMessages) {
                    error("You need permission to configure paid messages in this chat")
                }
                sendQuery(TdApi.SetChatPaidMessageStarCount(chatId, starCount))
                onPaidMessageStarCountUpdated(chatId, starCount)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update paid message price")
                }
            }
        }
    }

    fun updateChannelAutomaticTranslation(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupInfoEditFlow"))
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canToggleAutomaticTranslation) {
                    error("You need the Change info permission to change channel auto-translation")
                }
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val supergroupType =
                    (chat.type as? TdApi.ChatTypeSupergroup)?.takeIf { it.isChannel }
                        ?: error("Automatic translation is only available for channels")
                sendQuery(
                    TdApi.ToggleSupergroupHasAutomaticTranslation(
                        supergroupType.supergroupId,
                        enabled,
                    ),
                )
                onAutomaticTranslationUpdated(chatId, enabled)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update channel auto-translation")
                }
            }
        }
    }

    fun updateGroupTitle(
        chatId: Long,
        rawTitle: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val title = GroupInfoEditPolicy.cleanTitle(rawTitle)
        if (title == null) {
            onResult(false, "Title must be 1-${GroupInfoEditPolicy.MAX_TITLE_LENGTH} characters")
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(TdApi.SetChatTitle(chatId, title))
                applyChatTitle(chatId, title)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change the title")
                }
            }
        }
    }

    fun updateGroupDescription(
        chatId: Long,
        rawDescription: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val description = GroupInfoEditPolicy.cleanDescription(rawDescription)
        if (description == null) {
            onResult(
                false,
                "Description must be at most " +
                    "${GroupInfoEditPolicy.MAX_DESCRIPTION_LENGTH} characters",
            )
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(TdApi.SetChatDescription(chatId, description))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change the description")
                }
            }
        }
    }

    /**
     * C1 slice 2: set the group/channel photo from a local file
     * (already copied into the cache by the picker route). The
     * change-info right is re-checked before sending, same as
     * title/description; UpdateChatPhoto refreshes the avatar.
     */
    fun updateGroupPhoto(
        chatId: Long,
        filePath: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val file = java.io.File(filePath)
        if (!file.isFile || file.length() == 0L) {
            onResult(false, "That photo file could not be read")
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(
                    TdApi.SetChatPhoto(
                        chatId,
                        TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(filePath)),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change the photo")
                }
            }
        }
    }

    /** C1 slice 2: remove the group/channel photo (null photo deletes it). */
    fun removeGroupPhoto(
        chatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(TdApi.SetChatPhoto(chatId, null))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not remove the photo")
                }
            }
        }
    }
}
