// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.storage.AutoSaveGalleryConfig
import com.teleflip.app.storage.AutoSaveScope
import com.teleflip.app.storage.AutoSaveScopeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Syncs per-scope and per-chat gallery auto-save rules with TDLib via
 * `GetAutosaveSettings`, `SetAutosaveSettings`, and `ClearAutosaveSettingsExceptions`,
 * falling back cleanly to local storage when offline or when TDLib is unavailable.
 */
class AutoSaveSyncFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val isReady: () -> Boolean,
    private val readLocalConfig: () -> AutoSaveGalleryConfig,
    private val applyRemoteConfig: (AutoSaveGalleryConfig) -> Unit,
    private val hasPendingSync: () -> Boolean,
    private val setPendingSync: (Boolean) -> Unit,
) {
    private val syncedWithTelegram = AtomicBoolean(false)

    fun isSyncedWithTelegram(): Boolean = syncedWithTelegram.get() && tdClient() != null && isReady() && !hasPendingSync()

    fun fetchSettings(onResult: ((Boolean) -> Unit)? = null) {
        val client = tdClient()
        if (client == null || !isReady()) {
            notifyResult(onResult, false)
            return
        }
        if (hasPendingSync()) {
            pushFullConfig(readLocalConfig(), onResult)
            return
        }
        client.send(TdApi.GetAutosaveSettings()) { obj ->
            val ok = obj is TdApi.AutosaveSettings
            if (ok) {
                val remote = AutoSaveTdMapper.fromTdAutosaveSettings(obj as TdApi.AutosaveSettings)
                applyRemoteConfig(remote)
                syncedWithTelegram.set(true)
            }
            notifyResult(onResult, ok)
        }
    }

    fun flushPendingSyncIfNeeded(onResult: ((Boolean) -> Unit)? = null) {
        if (!hasPendingSync()) {
            notifyResult(onResult, true)
            return
        }
        pushFullConfig(readLocalConfig(), onResult)
    }

    fun syncScope(
        autoSaveScope: AutoSaveScope,
        rule: AutoSaveScopeRule,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null || !isReady()) {
            setPendingSync(true)
            notifyResult(onResult, false)
            return
        }
        val req =
            TdApi.SetAutosaveSettings(
                AutoSaveTdMapper.toTdScope(autoSaveScope),
                AutoSaveTdMapper.toTdScopeSettings(rule),
            )
        client.send(req) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                setPendingSync(false)
                syncedWithTelegram.set(true)
            } else {
                setPendingSync(true)
            }
            notifyResult(onResult, ok)
        }
    }

    fun syncChatException(
        chatId: Long,
        rule: AutoSaveScopeRule?,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null || !isReady()) {
            setPendingSync(true)
            notifyResult(onResult, false)
            return
        }
        val tdSettings = rule?.let { AutoSaveTdMapper.toTdScopeSettings(it) }
        val req = TdApi.SetAutosaveSettings(AutoSaveTdMapper.toTdChatScope(chatId), tdSettings)
        client.send(req) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                setPendingSync(false)
                syncedWithTelegram.set(true)
            } else {
                setPendingSync(true)
            }
            notifyResult(onResult, ok)
        }
    }

    fun clearExceptions(onResult: ((Boolean) -> Unit)? = null) {
        val client = tdClient()
        if (client == null || !isReady()) {
            setPendingSync(true)
            notifyResult(onResult, false)
            return
        }
        client.send(TdApi.ClearAutosaveSettingsExceptions()) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                setPendingSync(false)
                syncedWithTelegram.set(true)
            } else {
                setPendingSync(true)
            }
            notifyResult(onResult, ok)
        }
    }

    fun pushFullConfig(
        config: AutoSaveGalleryConfig,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null || !isReady()) {
            setPendingSync(true)
            notifyResult(onResult, false)
            return
        }
        val scopeRequests =
            listOf(
                TdApi.SetAutosaveSettings(
                    AutoSaveTdMapper.toTdScope(AutoSaveScope.PRIVATE_CHATS),
                    AutoSaveTdMapper.toTdScopeSettings(config.privateChats),
                ),
                TdApi.SetAutosaveSettings(
                    AutoSaveTdMapper.toTdScope(AutoSaveScope.GROUPS),
                    AutoSaveTdMapper.toTdScopeSettings(config.groups),
                ),
                TdApi.SetAutosaveSettings(
                    AutoSaveTdMapper.toTdScope(AutoSaveScope.CHANNELS),
                    AutoSaveTdMapper.toTdScopeSettings(config.channels),
                ),
            )
        // 3 scope updates + 1 clear-exceptions (which chains any per-chat exceptions).
        val remaining = AtomicInteger(scopeRequests.size + 1)
        val allOk = AtomicBoolean(true)

        fun finishStep(stepOk: Boolean) {
            if (!stepOk) allOk.set(false)
            if (remaining.decrementAndGet() == 0) {
                val succeeded = allOk.get()
                if (succeeded) {
                    setPendingSync(false)
                    syncedWithTelegram.set(true)
                } else {
                    setPendingSync(true)
                }
                notifyResult(onResult, succeeded)
            }
        }

        scopeRequests.forEach { req ->
            client.send(req) { obj -> finishStep(obj is TdApi.Ok) }
        }

        client.send(TdApi.ClearAutosaveSettingsExceptions()) { clearObj ->
            if (clearObj !is TdApi.Ok || config.exceptions.isEmpty()) {
                finishStep(clearObj is TdApi.Ok)
                return@send
            }
            val excRemaining = AtomicInteger(config.exceptions.size)
            val excAllOk = AtomicBoolean(true)
            for ((chatId, rule) in config.exceptions) {
                val excReq =
                    TdApi.SetAutosaveSettings(
                        AutoSaveTdMapper.toTdChatScope(chatId),
                        AutoSaveTdMapper.toTdScopeSettings(rule),
                    )
                client.send(excReq) { excObj ->
                    if (excObj !is TdApi.Ok) excAllOk.set(false)
                    if (excRemaining.decrementAndGet() == 0) {
                        finishStep(excAllOk.get())
                    }
                }
            }
        }
    }

    fun handleAutosaveUpdate(update: TdApi.UpdateAutosaveSettings) {
        if (hasPendingSync()) return
        val updated = AutoSaveTdMapper.applyTdUpdate(readLocalConfig(), update)
        applyRemoteConfig(updated)
        syncedWithTelegram.set(true)
    }

    private fun notifyResult(
        onResult: ((Boolean) -> Unit)?,
        ok: Boolean,
    ) {
        onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(ok) } }
    }
}
