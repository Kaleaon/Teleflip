package com.teleflip.app.telegram

import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.NetworkAutoDownloadPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Syncs per-network auto-download presets and user changes with TDLib via
 * `GetAutoDownloadSettingsPresets` and `SetAutoDownloadSettings`, falling back
 * cleanly to local defaults when TDLib is unavailable or offline.
 */
class AutoDownloadSyncFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val isReady: () -> Boolean,
) {
    private val cachedPresets = ConcurrentHashMap<AutoDownloadPreset, NetworkAutoDownloadPolicy>()
    private val syncedWithTelegram = AtomicBoolean(false)

    fun isSyncedWithTelegram(): Boolean = syncedWithTelegram.get() && tdClient() != null && isReady()

    fun getPresetPolicy(preset: AutoDownloadPreset): NetworkAutoDownloadPolicy {
        return cachedPresets[preset] ?: AutoDownloadPolicy.defaultPresetPolicy(preset)
    }

    fun fetchPresets(onResult: ((Boolean) -> Unit)? = null) {
        val client = tdClient()
        if (client == null || !isReady()) {
            onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(false) } }
            return
        }
        client.send(TdApi.GetAutoDownloadSettingsPresets()) { obj ->
            val ok = obj is TdApi.AutoDownloadSettingsPresets
            if (ok) {
                cachedPresets.putAll(AutoDownloadTdMapper.fromTdPresets(obj as TdApi.AutoDownloadSettingsPresets))
                syncedWithTelegram.set(true)
            }
            onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(ok) } }
        }
    }

    fun syncSettings(
        network: AutoDownloadNetwork,
        policy: NetworkAutoDownloadPolicy,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null || !isReady()) {
            onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(false) } }
            return
        }
        val req =
            TdApi.SetAutoDownloadSettings(
                AutoDownloadTdMapper.toTdSettings(policy),
                AutoDownloadTdMapper.toTdNetworkType(network),
            )
        client.send(req) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                syncedWithTelegram.set(true)
            }
            onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(ok) } }
        }
    }
}
