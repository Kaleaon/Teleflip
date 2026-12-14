package com.teleflip.app.telegram

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Storage-location switch (internal <-> MicroSD): validates the
 * target, persists the choice, restarts TDLib on the new files
 * directory and enqueues the background media migration.
 * Extracted verbatim from TelegramManager (CODE-01 slice 111);
 * TelegramManager keeps a delegating stub with the original
 * signature. The client-lifecycle state (tdClient, starting/
 * closing flags, reconnect-pending) stays in TelegramManager
 * and arrives as provider/setter seams, with the shared
 * clientLock guarding the same critical sections as before.
 */
@Suppress("LongParameterList")
class StorageSwitchFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val tag: String,
    private val clientLock: Any,
    private val tdClient: () -> Client?,
    private val clearTdClient: () -> Unit,
    private val isStartingClient: () -> Boolean,
    private val setClosingClient: (Boolean) -> Unit,
    private val setReconnectPending: (Boolean) -> Unit,
    private val resultHandler: Client.ResultHandler,
    private val start: () -> Unit,
) {
    fun switchStorageLocation(
        newType: com.teleflip.app.storage.StorageLocationType,
        onComplete: (Boolean, String) -> Unit,
    ) {
        if (newType == com.teleflip.app.storage.StorageLocationType.SD_CARD &&
            !com.teleflip.app.storage.StorageManager.isSdCardAvailable(context)
        ) {
            onComplete(false, "Storage location is not available or not mounted")
            return
        }

        if (com.teleflip.app.storage.MediaMigrationWorker.isMigrationRunning) {
            onComplete(false, "Media migration already in progress. Please wait.")
            return
        }

        val currentType = com.teleflip.app.storage.StorageManager.getSelectedStorageType(context)
        val oldDir = com.teleflip.app.storage.StorageManager.getFilesDirectoryForType(context, currentType)
        val newDir = com.teleflip.app.storage.StorageManager.getFilesDirectoryForType(context, newType)

        if (currentType != newType) {
            val success = com.teleflip.app.storage.StorageManager.setSelectedStorageType(context, newType)
            if (!success) {
                onComplete(false, "Storage location is not available or not mounted")
                return
            }
        }

        // Restart TDLib with updated filesDirectory
        val activeClient: Client?
        synchronized(clientLock) {
            activeClient = tdClient()
            if (activeClient == null && !isStartingClient()) {
                setReconnectPending(false)
                start()
            } else {
                setClosingClient(true)
                setReconnectPending(true)
                scope.launch(Dispatchers.IO) {
                    try {
                        activeClient?.send(TdApi.Close(), resultHandler)
                    } catch (e: Throwable) {
                        Log.w(tag, "Error closing client for storage switch: ${e.message}")
                        synchronized(clientLock) {
                            setClosingClient(false)
                            clearTdClient()
                        }
                        start()
                    }
                }
            }
        }

        // Enqueue background migration via WorkManager
        if (oldDir.absolutePath != newDir.absolutePath) {
            com.teleflip.app.storage.MediaMigrationWorker.enqueue(
                context = context,
                sourceDir = oldDir,
                targetDir = newDir,
                targetType = newType,
            )
        }

        val label =
            if (newType == com.teleflip.app.storage.StorageLocationType.SD_CARD) {
                "MicroSD Card"
            } else {
                "Internal Storage"
            }
        onComplete(true, "Storage switched to $label. Background migration started.")
    }
}
