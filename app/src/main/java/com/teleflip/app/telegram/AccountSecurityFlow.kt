package com.teleflip.app.telegram

import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.SessionModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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
                val blockedList = mutableListOf<ContactModel>()
                val latch = java.util.concurrent.atomic.AtomicInteger(userIds.size)
                for (uid in userIds) {
                    client.send(TdApi.GetUser(uid)) { uObj ->
                        if (uObj is TdApi.User) {
                            blockedList.add(
                                ContactModel(
                                    userId = uObj.id,
                                    firstName = uObj.firstName,
                                    lastName = uObj.lastName,
                                    phoneNumber = uObj.phoneNumber,
                                    username = uObj.usernames?.activeUsernames?.firstOrNull() ?: "",
                                    isOnline = false,
                                ),
                            )
                        }
                        if (latch.decrementAndGet() == 0) {
                            scope.launch(Dispatchers.Main) { onResult(blockedList) }
                        }
                    }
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
    fun loadActiveSessions(onResult: (List<SessionModel>) -> Unit) {
        val client = tdClient()
        if (client == null) {
            onResult(emptyList())
            return
        }
        client.send(TdApi.GetActiveSessions()) { obj ->
            if (obj is TdApi.Sessions) {
                val list =
                    obj.sessions.map { s ->
                        val dateStr = formatTime(s.lastActiveDate.toLong() * 1000)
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
                            activeDate = dateStr,
                        )
                    }
                scope.launch(Dispatchers.Main) {
                    onResult(list)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(emptyList())
                }
            }
        }
    }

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
