package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.SessionModel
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
        val client = tdClient()
        if (client == null) {
            onResult(emptyList())
            return
        }
        val req = TdApi.GetBlockedMessageSenders(TdApi.BlockListMain(), 0, 100)
        client.send(req) { obj ->
            if (obj is TdApi.MessageSenders) {
                val userIds =
                    obj.senders.mapNotNull { sender ->
                        if (sender is TdApi.MessageSenderUser) sender.userId else null
                    }
                if (userIds.isEmpty()) {
                    scope.launch(Dispatchers.Main) { onResult(emptyList()) }
                    return@send
                }
                scope.launch {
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
                    withContext(Dispatchers.Main) { onResult(blockedList) }
                }
            } else {
                scope.launch(Dispatchers.Main) { onResult(emptyList()) }
            }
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
        val client = tdClient()
        if (client == null) {
            onResult(ActiveSessionsResult(emptyList(), 0))
            return
        }
        client.send(TdApi.GetActiveSessions()) { obj ->
            if (obj is TdApi.Sessions) {
                val list = obj.sessions.map { s -> toSessionModel(s) }
                val ttlDays = obj.inactiveSessionTtlDays
                scope.launch(Dispatchers.Main) {
                    onResult(ActiveSessionsResult(list, ttlDays))
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(ActiveSessionsResult(emptyList(), 0))
                }
            }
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
}
