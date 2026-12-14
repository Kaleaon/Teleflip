package com.teleflip.app.telegram

import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * TDLib client lifecycle: start, stop, session-backup quiesce,
 * restart after backup, and clean reconnection. Extracted
 * verbatim from TelegramManager (CODE-01 slice 125);
 * TelegramManager keeps delegating stubs with the original
 * signatures. The client-lifecycle state (tdClient, starting/
 * closing flags, reconnect-pending, quiesce latch) stays in
 * TelegramManager — AuthStateFlow's closed-client release,
 * StorageSwitchFlow, logOut and close share it — and arrives
 * as provider/setter seams, with the shared clientLock
 * guarding the same critical sections as before.
 */
@Suppress("LongParameterList")
class ClientLifecycleFlow(
    private val scope: CoroutineScope,
    private val tag: String,
    private val clientLock: Any,
    private val tdClient: () -> Client?,
    private val setTdClient: (Client?) -> Unit,
    private val isStartingClient: () -> Boolean,
    private val setStartingClient: (Boolean) -> Unit,
    private val isClosingClient: () -> Boolean,
    private val setClosingClient: (Boolean) -> Unit,
    private val setReconnectPending: (Boolean) -> Unit,
    private val quiesceLatch: () -> CountDownLatch?,
    private val setQuiesceLatch: (CountDownLatch?) -> Unit,
    private val connectionState: MutableStateFlow<String>,
    private val resultHandler: Client.ResultHandler,
    private val restoreChatCache: () -> Unit,
    private val startChatCacheSnapshotCollectors: () -> Unit,
    private val applySavedProxy: () -> Unit,
    private val clearCallSession: () -> Unit,
    private val clearAuthTimeoutSafeguard: () -> Unit,
    private val setAuthQueryInProgress: (Boolean) -> Unit,
) {
    fun start() {
        synchronized(clientLock) {
            if (tdClient() != null || isStartingClient()) {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib Client already active or starting; skipping start()")
                return
            }
            if (isClosingClient()) {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib Client is closing; queuing reconnect on close")
                setReconnectPending(true)
                return
            }
            setStartingClient(true)
        }
        // Cache restore runs BESIDE client creation, not before
        // it (Joe-reported 1.1.6 startup, Dec 12 2026): parsing
        // the whole cache first delayed TDLib connect by however
        // long the SD-card JSON took, on every cold start.
        // restoreChatCache re-checks for live data before
        // applying, so the race is safe.
        scope.launch(Dispatchers.IO) {
            try {
                restoreChatCache()
                startChatCacheSnapshotCollectors()
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportError(tag, "Chat cache restore failed: ${e.message}")
            } catch (_: OutOfMemoryError) {
                // Restore is a convenience; never let it kill start.
            }
        }
        scope.launch(Dispatchers.IO) {
            try {
                connectionState.value = "Connecting..."
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Creating TDLib Client...")
                // Crash-report port (P-04, spec §5.3): the client
                // creation is a trail point — a connect crash then
                // shows whether the client was ever created.
                com.teleflip.app.report.AdbReporter.recordBreadcrumb("telegram", "creating TDLib client")
                val client = Client.create(resultHandler, null, null)
                synchronized(clientLock) {
                    setStartingClient(false)
                    if (client == null) {
                        connectionState.value = "Init error"
                        com.teleflip.app.report.AdbReporter.reportError(tag, "Client.create returned null")
                    } else {
                        setTdClient(client)
                        applySavedProxy()
                    }
                }
            } catch (e: Throwable) {
                synchronized(clientLock) {
                    setStartingClient(false)
                }
                com.teleflip.app.report.AdbReporter.reportError(tag, "Client creation error: ${e.message}", e)
                connectionState.value = "Init error"
            }
        }
    }

    fun stop() {
        clearCallSession()
        clearAuthTimeoutSafeguard()
        setAuthQueryInProgress(false)
        scope.launch(Dispatchers.IO) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client instance...")
                tdClient()?.send(TdApi.Close(), resultHandler)
            } catch (e: Throwable) {
                Log.w(tag, "Error during native client teardown: ${e.message}")
            }
            setTdClient(null)
            connectionState.value = "Offline"
        }
    }

    /**
     * Stop TDLib writing its database directory so a session backup
     * (parity A1) can copy it, blocking the calling thread until
     * AuthorizationStateClosed confirms the client is released or
     * [timeoutMs] passes. True means the database directory is
     * quiesced (or no client was running); false means the backup
     * must not proceed — client still starting, another quiesce in
     * flight, or the close did not land in time. Never call on the
     * main thread. The caller restarts TDLib afterwards with
     * [restartAfterSessionBackup], whatever the outcome; if a timed
     * -out close lands later, that restart is queued behind it by
     * [start]'s reconnect-pending path.
     */
    fun quiesceForSessionBackupBlocking(timeoutMs: Long): Boolean {
        val client: Client?
        val latch = CountDownLatch(1)
        synchronized(clientLock) {
            if (quiesceLatch() != null || isStartingClient()) return false
            client = tdClient()
            if (client == null && !isClosingClient()) return true
            setQuiesceLatch(latch)
            setClosingClient(true)
            setReconnectPending(false)
        }
        if (client != null) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client for session backup...")
                client.send(TdApi.Close(), resultHandler)
            } catch (e: Throwable) {
                Log.w(tag, "Error closing TDLib for session backup: ${e.message}")
                synchronized(clientLock) {
                    if (quiesceLatch() === latch) setQuiesceLatch(null)
                }
                return false
            }
        }
        return try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } finally {
            synchronized(clientLock) {
                if (quiesceLatch() === latch) setQuiesceLatch(null)
            }
        }
    }

    /** Restart TDLib after a session backup/restore quiesce. */
    fun restartAfterSessionBackup() {
        start()
    }

    fun retryConnection() {
        clearAuthTimeoutSafeguard()
        setAuthQueryInProgress(false)
        val activeClient: Client?
        synchronized(clientLock) {
            activeClient = tdClient()
            if (activeClient == null && !isStartingClient()) {
                setReconnectPending(false)
                start()
                return
            }
            setClosingClient(true)
            setReconnectPending(true)
        }
        scope.launch(Dispatchers.IO) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client for clean reconnection...")
                activeClient?.send(TdApi.Close(), resultHandler)
            } catch (e: Throwable) {
                Log.w(tag, "Error during native client teardown: ${e.message}")
                synchronized(clientLock) {
                    setClosingClient(false)
                    setTdClient(null)
                }
                start()
            }
        }
    }
}
