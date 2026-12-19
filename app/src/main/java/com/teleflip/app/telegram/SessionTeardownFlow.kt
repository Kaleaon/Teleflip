package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.UserProfileModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Session teardown cluster (CODE-01 slice 131): call-session
 * clear, log-out, and graceful TDLib close, moved verbatim from
 * TelegramManager. Lifecycle fields (reconnectPending,
 * isClosingClient) stay in the manager behind get/set seams —
 * ClientLifecycleFlow/AuthStateFlow share them.
 */
@Suppress("LongParameterList")
internal class SessionTeardownFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val tag: String,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val clientLock: Any,
    private val isClosingClient: () -> Boolean,
    private val setIsClosingClient: (Boolean) -> Unit,
    private val setReconnectPending: (Boolean) -> Unit,
    private val currentUser: MutableStateFlow<UserProfileModel?>,
    private val clearCallFlowSession: () -> Unit,
    private val clearPaidMediaQuotes: () -> Unit,
    private val clearAllChatActions: () -> Unit,
    private val clearAccountScopedState: () -> Unit,
    private val start: () -> Unit,
    private val clearMutePrefsForSlot: (Int) -> Unit = {},
) {
    fun clearCallSession() {
        clearCallFlowSession()
        clearPaidMediaQuotes()
    }

    fun logOut() {
        clearCallSession()
        val loggedOutSlot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val occupiedBefore = com.teleflip.app.storage.AccountSlots.occupiedSlots(context)
        val fallbackSlot =
            com.teleflip.app.model.AccountSlotPolicy.fallbackSlotAfterLogout(
                occupiedBefore,
                loggedOutSlot,
            )
        // B12 slice 2: the slot keeps its (now signed-out)
        // database, but its account-list name goes with the login,
        // and the slot is released so another occupied account can
        // take over automatically.
        com.teleflip.app.storage.AccountSlots.clearLabel(context, loggedOutSlot)
        com.teleflip.app.storage.AccountSlots.unmarkOccupied(context, loggedOutSlot)
        clearMutePrefsForSlot(loggedOutSlot)
        if (fallbackSlot != null) {
            com.teleflip.app.storage.AccountSlots.setActiveSlot(context, fallbackSlot)
            clearAccountScopedState()
        } else if (loggedOutSlot != com.teleflip.app.model.AccountSlotPolicy.PRIMARY_SLOT) {
            com.teleflip.app.storage.AccountSlots.setActiveSlot(
                context,
                com.teleflip.app.model.AccountSlotPolicy.PRIMARY_SLOT,
            )
        }
        currentUser.value = null
        clearAllChatActions()
        val client = tdClient()
        synchronized(clientLock) {
            setReconnectPending(fallbackSlot != null && client != null)
        }
        if (client != null) {
            client.send(TdApi.LogOut(), resultHandler)
        } else if (fallbackSlot != null) {
            start()
        }
    }

    fun close() {
        clearCallSession()
        val client: Client?
        synchronized(clientLock) {
            setReconnectPending(false)
            client = tdClient()
            if (client == null || isClosingClient()) return
            setIsClosingClient(true)
        }
        scope.launch(Dispatchers.IO) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client gracefully...")
                client?.send(TdApi.Close(), resultHandler)
            } catch (e: Throwable) {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "Error during native close: ${e.message}")
            }
        }
    }
}
