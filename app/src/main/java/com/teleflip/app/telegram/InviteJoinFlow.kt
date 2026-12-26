package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.model.JoinRequestPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Invite-link (parity C3) and join-request (parity C4) handling
 * extracted verbatim from TelegramManager (CODE-01 slice 72):
 * listing/creating/revoking invite links and listing/approving/
 * declining join requests, each behind its plain-language rights
 * gate. TelegramManager keeps delegating stubs for every entry
 * point; the coroutine scope, TDLib client lookup, query funnel,
 * and user cache arrive as seams so behaviour is unchanged.
 */
class InviteJoinFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val userCache: BoundedCache<Long, TdApi.User>,
) {
    /**
     * C3: invite links Joe created for this group/channel. The
     * invite-users right is checked first so the refusal is plain
     * instead of a raw TDLib error.
     */
    fun loadInviteLinks(
        chatId: Long,
        onResult: (List<InviteLinkPolicy.InviteLinkInfo>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val result =
                    sendQuery(
                        TdApi.GetChatInviteLinks(chatId, me.id, false, 0, "", 50),
                    ) as TdApi.ChatInviteLinks
                val links = result.inviteLinks.map { inviteLinkInfoOf(it) }
                withContext(Dispatchers.Main) { onResult(links, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    /** C3: create an invite link with optional name, expiration, limit, or approval. */
    fun createInviteLink(
        chatId: Long,
        rawName: String,
        expirationDate: Int = 0,
        memberLimit: Int = 0,
        createsJoinRequest: Boolean = false,
        onResult: (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit,
    ) {
        val params =
            validateLinkParams(
                rawName = rawName,
                expirationDate = expirationDate,
                memberLimit = memberLimit,
                createsJoinRequest = createsJoinRequest,
                onInvalid = { onResult(null, it) },
            ) ?: return
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                val created =
                    sendQuery(
                        TdApi.CreateChatInviteLink(
                            chatId,
                            params.name,
                            params.expirationDate,
                            params.memberLimit,
                            params.createsJoinRequest,
                        ),
                    ) as TdApi.ChatInviteLink
                withContext(Dispatchers.Main) {
                    onResult(inviteLinkInfoOf(created), null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not create invite link")
                }
            }
        }
    }

    /** C3: edit an existing secondary invite link in place. */
    fun editInviteLink(
        chatId: Long,
        inviteLink: String,
        rawName: String,
        expirationDate: Int = 0,
        memberLimit: Int = 0,
        createsJoinRequest: Boolean = false,
        onResult: (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit,
    ) {
        if (inviteLink.isBlank()) {
            onResult(null, "Invite link is required")
            return
        }
        val params =
            validateLinkParams(
                rawName = rawName,
                expirationDate = expirationDate,
                memberLimit = memberLimit,
                createsJoinRequest = createsJoinRequest,
                onInvalid = { onResult(null, it) },
            ) ?: return
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                val edited =
                    sendQuery(
                        TdApi.EditChatInviteLink(
                            chatId,
                            inviteLink,
                            params.name,
                            params.expirationDate,
                            params.memberLimit,
                            params.createsJoinRequest,
                        ),
                    ) as TdApi.ChatInviteLink
                withContext(Dispatchers.Main) {
                    onResult(inviteLinkInfoOf(edited), null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not update invite link")
                }
            }
        }
    }

    private data class ValidatedLinkParams(
        val name: String,
        val expirationDate: Int,
        val memberLimit: Int,
        val createsJoinRequest: Boolean,
    )

    private fun validateLinkParams(
        rawName: String,
        expirationDate: Int,
        memberLimit: Int,
        createsJoinRequest: Boolean,
        onInvalid: (String) -> Unit,
    ): ValidatedLinkParams? {
        val name = InviteLinkPolicy.cleanName(rawName)
        val effectiveLimit = InviteLinkPolicy.effectiveMemberLimit(memberLimit, createsJoinRequest)
        val error =
            when {
                name == null ->
                    "Link name must be at most ${InviteLinkPolicy.MAX_NAME_LENGTH} characters"
                expirationDate < 0 -> "Expiration date cannot be negative"
                !InviteLinkPolicy.isValidMemberLimit(effectiveLimit) ->
                    "Member limit must be between 0 and ${InviteLinkPolicy.MAX_MEMBER_LIMIT}"
                else -> null
            }
        return if (error != null) {
            onInvalid(error)
            null
        } else {
            ValidatedLinkParams(
                name = name!!,
                expirationDate = expirationDate,
                memberLimit = effectiveLimit,
                createsJoinRequest = createsJoinRequest,
            )
        }
    }

    /** C3: revoke a link; revoking the primary replaces it. */
    fun revokeInviteLink(
        chatId: Long,
        link: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                sendQuery(TdApi.RevokeChatInviteLink(chatId, link))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not revoke invite link")
                }
            }
        }
    }

    private fun inviteLinkInfoOf(link: TdApi.ChatInviteLink): InviteLinkPolicy.InviteLinkInfo =
        InviteLinkPolicy.InviteLinkInfo(
            link = link.inviteLink.orEmpty(),
            name = link.name.orEmpty(),
            isPrimary = link.isPrimary,
            memberCount = link.memberCount,
            memberLimit = link.memberLimit,
            expirationDate = link.expirationDate,
            createsJoinRequest = link.createsJoinRequest,
            pendingJoinRequestCount = link.pendingJoinRequestCount,
        )

    /** C3 gate: creator, invite-right admin, or allowed member. */
    private suspend fun inviteRefusal(chatId: Long): String? {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(
                TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
            ) as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator ->
                    GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember ->
                    GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        return InviteLinkPolicy.refusalReason(
            selfStatus = status,
            adminCanInviteUsers =
                (self.status as? TdApi.ChatMemberStatusAdministrator)
                    ?.rights?.canInviteUsers == true,
            memberCanInviteUsers = chat.permissions?.canInviteUsers == true,
            isGroupOrChannel =
                chat.type is TdApi.ChatTypeBasicGroup ||
                    chat.type is TdApi.ChatTypeSupergroup,
        )
    }

    /**
     * C4: pending join requests for this group/channel. The
     * invite-users administrator right is checked first so the
     * refusal is plain instead of a raw TDLib error.
     */
    fun loadJoinRequests(
        chatId: Long,
        onResult: (List<JoinRequestPolicy.RequestInfo>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                joinRequestRefusal(chatId)?.let { error(it) }
                val result =
                    sendQuery(
                        TdApi.GetChatJoinRequests(chatId, "", "", null, 100),
                    ) as TdApi.ChatJoinRequests
                val rawRequests = result.requests.toList()
                val users =
                    UserBatchResolver.resolveUsers(
                        userIds = rawRequests.map { it.userId },
                        userCache = userCache,
                        sendQuery = sendQuery,
                    )
                val requests =
                    rawRequests.map { request ->
                        val user = users.getValue(request.userId)
                        JoinRequestPolicy.RequestInfo(
                            userId = request.userId,
                            name = "${user.firstName} ${user.lastName}".trim(),
                            username =
                                user.usernames?.activeUsernames
                                    ?.firstOrNull().orEmpty(),
                            bio = request.bio.orEmpty(),
                            date = request.date,
                        )
                    }
                withContext(Dispatchers.Main) { onResult(requests, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    /** C4: approve or decline one pending join request. */
    fun processJoinRequest(
        chatId: Long,
        userId: Long,
        approve: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                joinRequestRefusal(chatId)?.let { error(it) }
                sendQuery(TdApi.ProcessChatJoinRequest(chatId, userId, approve))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not handle join request")
                }
            }
        }
    }

    /** C4: approve or decline every pending join request at once. */
    fun processAllJoinRequests(
        chatId: Long,
        approve: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("InviteJoinFlow"))
            return
        }
        scope.launch {
            try {
                joinRequestRefusal(chatId)?.let { error(it) }
                sendQuery(TdApi.ProcessChatJoinRequests(chatId, "", approve))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not handle join requests")
                }
            }
        }
    }

    /** C4 gate: creator or invite-users administrator only. */
    private suspend fun joinRequestRefusal(chatId: Long): String? {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(
                TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
            ) as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator ->
                    GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember ->
                    GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        return JoinRequestPolicy.refusalReason(
            selfStatus = status,
            adminCanInviteUsers =
                (self.status as? TdApi.ChatMemberStatusAdministrator)
                    ?.rights?.canInviteUsers == true,
            isGroupOrChannel =
                chat.type is TdApi.ChatTypeBasicGroup ||
                    chat.type is TdApi.ChatTypeSupergroup,
        )
    }
}
