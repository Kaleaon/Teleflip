package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ConnectedWebsiteModel
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.SessionModel
import com.teleflip.app.model.itemsOrEmpty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Blocked-users management and active-sessions security,
 * extracted verbatim from TelegramManager (CODE-01 slice 76).
 * TelegramManager keeps delegating stubs for every entry point;
 * the coroutine scope, TDLib client lookup, and time formatting
 * arrive as seams so behaviour is unchanged.
 */
class AccountSecurityFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val formatTime: (Long) -> String,
    private val userCache: BoundedCache<Long, TdApi.User> = BoundedCache(TelegramManager.USER_CACHE_LIMIT),
    private val maxConcurrentUserFetches: Int = UserHydration.DEFAULT_MAX_CONCURRENCY,
) {
    // =========================================================================
    // Blocked Users Management
    // =========================================================================
    fun loadBlockedUsers(onResult: (List<ContactModel>) -> Unit) {
        loadBlockedUsersOutcome { outcome -> onResult(outcome.itemsOrEmpty()) }
    }

    fun loadBlockedUsersOutcome(onResult: (ListLoadOutcome<List<ContactModel>>) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED))
            return
        }
        val req = TdApi.GetBlockedMessageSenders(TdApi.BlockListMain(), 0, 100)
        try {
            client.send(req) { obj ->
                when (obj) {
                    is TdApi.MessageSenders -> hydrateBlockedUsers(client, obj, onResult)
                    is TdApi.Error -> {
                        val reason = ListLoadErrorReason.fromTdError(obj.code, obj.message)
                        scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(reason)) }
                    }
                    else -> {
                        scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(ListLoadErrorReason.SERVER_ERROR)) }
                    }
                }
            }
        } catch (e: Exception) {
            val reason = ListLoadErrorReason.fromException(e)
            scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(reason)) }
        }
    }

    private fun hydrateBlockedUsers(
        client: Client,
        senders: TdApi.MessageSenders,
        onResult: (ListLoadOutcome<List<ContactModel>>) -> Unit,
    ) {
        val userIds =
            senders.senders.mapNotNull { sender ->
                if (sender is TdApi.MessageSenderUser) sender.userId else null
            }
        if (userIds.isEmpty()) {
            scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Success(emptyList())) }
            return
        }
        scope.launch {
            val outcome =
                try {
                    val users =
                        UserHydration.hydrateUsers(
                            userIds = userIds,
                            userCache = userCache,
                            maxConcurrency = maxConcurrentUserFetches,
                        ) { uid ->
                            UserHydration.fetchUser(client, uid)
                        }
                    val blockedList =
                        users.map { uObj ->
                            ContactModel(
                                userId = uObj.id,
                                firstName = uObj.firstName,
                                lastName = uObj.lastName,
                                phoneNumber = uObj.phoneNumber,
                                username = uObj.usernames?.activeUsernames?.firstOrNull() ?: "",
                                isOnline = false,
                            )
                        }
                    ListLoadOutcome.Success(blockedList)
                } catch (e: Exception) {
                    ListLoadOutcome.Failure(ListLoadErrorReason.fromException(e))
                }
            withContext(Dispatchers.Main) { onResult(outcome) }
        }
    }

    fun blockUser(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(false, "Not connected")
            return
        }
        val req = TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), TdApi.BlockListMain())
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult?.invoke(true, null)
                } else if (obj is TdApi.Error) {
                    onResult?.invoke(false, obj.message)
                } else {
                    onResult?.invoke(false, "Failed to block user")
                }
            }
        }
    }

    fun unblockUser(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(false, "Not connected")
            return
        }
        val req = TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), null)
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult?.invoke(true, null)
                } else if (obj is TdApi.Error) {
                    onResult?.invoke(false, obj.message)
                } else {
                    onResult?.invoke(false, "Failed to unblock user")
                }
            }
        }
    }

    // =========================================================================
    // Active Sessions & Devices Security
    // =========================================================================
    data class ActiveSessionsResult(
        val sessions: List<SessionModel>,
        val inactiveSessionTtlDays: Int,
    )

    fun loadActiveSessions(onResult: (List<SessionModel>) -> Unit) {
        loadActiveSessionsWithTtl { result ->
            onResult(result.sessions)
        }
    }

    fun loadActiveSessionsWithTtl(onResult: (ActiveSessionsResult) -> Unit) {
        loadActiveSessionsWithTtlOutcome { outcome ->
            onResult(outcome.dataOrNull ?: ActiveSessionsResult(emptyList(), 0))
        }
    }

    fun loadActiveSessionsWithTtlOutcome(onResult: (ListLoadOutcome<ActiveSessionsResult>) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED))
            return
        }
        try {
            client.send(TdApi.GetActiveSessions()) { obj ->
                val outcome =
                    when (obj) {
                        is TdApi.Sessions -> {
                            val list = obj.sessions.map { s -> toSessionModel(s) }
                            ListLoadOutcome.Success(ActiveSessionsResult(list, obj.inactiveSessionTtlDays))
                        }
                        is TdApi.Error -> {
                            ListLoadOutcome.Failure(ListLoadErrorReason.fromTdError(obj.code, obj.message))
                        }
                        else -> {
                            ListLoadOutcome.Failure(ListLoadErrorReason.SERVER_ERROR)
                        }
                    }
                scope.launch(Dispatchers.Main) { onResult(outcome) }
            }
        } catch (e: Exception) {
            val reason = ListLoadErrorReason.fromException(e)
            scope.launch(Dispatchers.Main) { onResult(ListLoadOutcome.Failure(reason)) }
        }
    }

    fun confirmQrCodeAuthentication(
        link: String,
        onResult: (SessionModel?, String?) -> Unit,
    ) {
        val normalized = QrLoginLinkValidator.normalize(link)
        if (normalized == null) {
            onResult(null, "Invalid QR login link. Expected a tg://login?token=... link.")
            return
        }
        val client = tdClient()
        if (client == null) {
            onResult(null, "Not connected")
            return
        }
        client.send(TdApi.ConfirmQrCodeAuthentication(normalized)) { obj ->
            scope.launch(Dispatchers.Main) {
                when (obj) {
                    is TdApi.Session -> onResult(toSessionModel(obj), null)
                    is TdApi.Error -> onResult(null, obj.message)
                    else -> onResult(null, "Failed to confirm QR login")
                }
            }
        }
    }

    fun setInactiveSessionTtl(
        days: Int,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (!QrLoginLinkValidator.isValidTtlDays(days)) {
            onResult(
                false,
                "Inactivity timeout must be between ${QrLoginLinkValidator.MIN_TTL_DAYS} and ${QrLoginLinkValidator.MAX_TTL_DAYS} days",
            )
            return
        }
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.SetInactiveSessionTtl(days)) { obj ->
            scope.launch(Dispatchers.Main) {
                when (obj) {
                    is TdApi.Ok -> onResult(true, null)
                    is TdApi.Error -> onResult(false, obj.message)
                    else -> onResult(false, "Failed to update auto-terminate period")
                }
            }
        }
    }

    private fun toSessionModel(s: TdApi.Session): SessionModel =
        SessionModel(
            id = s.id,
            isCurrent = s.isCurrent,
            deviceModel = s.deviceModel,
            platform = s.platform,
            systemVersion = s.systemVersion,
            appName = s.applicationName,
            appVersion = s.applicationVersion,
            ip = s.ipAddress,
            country = s.location,
            activeDate = formatTime(s.lastActiveDate.toLong() * 1000),
        )

    fun terminateAllOtherSessions(onResult: (Boolean, String?) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.TerminateAllOtherSessions()) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to terminate sessions")
                }
            }
        }
    }

    fun terminateSession(
        sessionId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.TerminateSession(sessionId)) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to terminate session")
                }
            }
        }
    }

    // =========================================================================
    // Connected Websites (Telegram Login)
    // =========================================================================
    fun loadConnectedWebsites(onResult: (List<ConnectedWebsiteModel>, String?) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(emptyList(), "Not connected")
            return
        }
        client.send(TdApi.GetConnectedWebsites()) { obj ->
            scope.launch(Dispatchers.Main) {
                when (obj) {
                    is TdApi.ConnectedWebsites -> {
                        val list = obj.websites.orEmpty().map { w -> toConnectedWebsiteModel(w) }
                        onResult(list, null)
                    }
                    is TdApi.Error -> onResult(emptyList(), obj.message)
                    else -> onResult(emptyList(), "Failed to load connected websites")
                }
            }
        }
    }

    fun disconnectWebsite(
        websiteId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.DisconnectWebsite(websiteId)) { obj ->
            scope.launch(Dispatchers.Main) {
                when (obj) {
                    is TdApi.Ok -> onResult(true, null)
                    is TdApi.Error -> onResult(false, obj.message)
                    else -> onResult(false, "Failed to disconnect website")
                }
            }
        }
    }

    fun disconnectAllWebsites(onResult: (Boolean, String?) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.DisconnectAllWebsites()) { obj ->
            scope.launch(Dispatchers.Main) {
                when (obj) {
                    is TdApi.Ok -> onResult(true, null)
                    is TdApi.Error -> onResult(false, obj.message)
                    else -> onResult(false, "Failed to disconnect websites")
                }
            }
        }
    }

    private fun toConnectedWebsiteModel(w: TdApi.ConnectedWebsite): ConnectedWebsiteModel =
        ConnectedWebsiteModel(
            id = w.id,
            domainName = w.domainName.orEmpty(),
            botUserId = w.botUserId,
            browser = w.browser.orEmpty(),
            platform = w.platform.orEmpty(),
            ipAddress = w.ipAddress.orEmpty(),
            location = w.location.orEmpty(),
            loginDate = if (w.logInDate > 0) formatTime(w.logInDate.toLong() * 1000L) else "",
            lastActiveDate = if (w.lastActiveDate > 0) formatTime(w.lastActiveDate.toLong() * 1000L) else "",
        )
}
