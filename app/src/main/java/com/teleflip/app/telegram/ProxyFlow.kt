package com.teleflip.app.telegram

import android.content.Context
import android.net.Uri
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ProxyType
import com.teleflip.app.storage.ProxyStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.util.Locale

/**
 * Proxy management extracted verbatim from TelegramManager (CODE-01
 * slice 69): saved-proxy apply/add/enable/disable/delete, ping
 * benchmarks, tg:// and t.me proxy-link parsing, auto-failover
 * selection, and deep-link proxy activation. TelegramManager keeps
 * delegating stubs for every public entry point; the TDLib query
 * funnel, failover-status flow, reconnect, and client-presence check
 * arrive as seams so behaviour is unchanged.
 */
class ProxyFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val setFailoverStatus: (String?) -> Unit,
    private val retryConnection: () -> Unit,
    private val hasClient: () -> Boolean,
) {
    private val tag = "TelegramManager"

    var activeProxyId: Int = 0

    fun getProxies(): List<ProxyItem> {
        return ProxyStorage.getProxies(context)
    }

    fun getEnabledProxy(): ProxyItem? {
        return ProxyStorage.getEnabledProxy(context)
    }

    private fun buildTdApiProxy(proxyItem: ProxyItem): TdApi.Proxy {
        val proxyType: TdApi.ProxyType =
            when (proxyItem.type) {
                ProxyType.SOCKS5 -> TdApi.ProxyTypeSocks5(proxyItem.username, proxyItem.password)
                ProxyType.MTPROTO -> TdApi.ProxyTypeMtproto(proxyItem.secret)
            }
        return TdApi.Proxy(proxyItem.server, proxyItem.port, proxyType)
    }

    fun applySavedProxy() {
        val enabledProxy = ProxyStorage.getEnabledProxy(context) ?: return
        scope.launch {
            try {
                val tdProxy = buildTdApiProxy(enabledProxy)
                val result = sendQuery(TdApi.AddProxy(tdProxy, true, ""))
                if (result is TdApi.AddedProxy) {
                    activeProxyId = result.id
                    sendQuery(TdApi.EnableProxy(result.id))
                    val updatedItem = enabledProxy.copy(id = result.id, isEnabled = true)
                    ProxyStorage.saveProxy(context, updatedItem)
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Applied saved proxy id=${result.id} (${enabledProxy.server}:${enabledProxy.port})",
                    )
                }
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "Failed to apply saved proxy: ${e.message}")
            }
        }
    }

    @Suppress("LongParameterList")
    fun addProxy(
        server: String,
        port: Int,
        type: ProxyType,
        username: String = "",
        password: String = "",
        secret: String = "",
        enableNow: Boolean = true,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val item = ProxyItem(server = server, port = port, type = type, username = username, password = password, secret = secret)
                val result = sendQuery(TdApi.AddProxy(buildTdApiProxy(item), enableNow, "")) as TdApi.AddedProxy
                ProxyStorage.saveProxy(context, item.copy(id = result.id, isEnabled = enableNow))
                if (enableNow) activeProxyId = result.id
                callback?.invoke(true, null)
            } catch (e: Exception) {
                callback?.invoke(false, e.message ?: "Could not add proxy")
            }
        }
    }

    private suspend fun enableProxyInternal(proxyId: Int): ProxyItem? {
        val item = ProxyStorage.getProxies(context).find { it.id == proxyId } ?: error("Proxy not found")
        val added = sendQuery(TdApi.AddProxy(buildTdApiProxy(item), true, "")) as TdApi.AddedProxy
        ProxyStorage.deleteProxy(context, proxyId)
        val updated = ProxyStorage.saveProxy(context, item.copy(id = added.id, isEnabled = true))
        activeProxyId = added.id
        return updated
    }

    fun enableProxy(
        proxyId: Int,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                enableProxyInternal(proxyId)
                withContext(Dispatchers.Main) { callback?.invoke(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback?.invoke(false, e.message ?: "Could not enable proxy") }
            }
        }
    }

    fun disableProxy(callback: ((Boolean, String?) -> Unit)? = null) {
        scope.launch {
            try {
                sendQuery(TdApi.DisableProxy())
                ProxyStorage.disableAllProxies(context)
                activeProxyId = 0
                callback?.invoke(true, null)
            } catch (e: Exception) {
                callback?.invoke(false, e.message ?: "Could not disable proxy")
            }
        }
    }

    fun deleteProxy(
        proxyId: Int,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                if (activeProxyId == proxyId) sendQuery(TdApi.DisableProxy())
                sendQuery(TdApi.RemoveProxy(proxyId))
                ProxyStorage.deleteProxy(context, proxyId)
                if (activeProxyId == proxyId) activeProxyId = 0
                callback?.invoke(true, null)
            } catch (e: Exception) {
                callback?.invoke(false, e.message ?: "Could not delete proxy")
            }
        }
    }

    fun pingProxy(
        proxy: ProxyItem,
        callback: (Long?) -> Unit,
    ) {
        scope.launch {
            try {
                val tdProxy = buildTdApiProxy(proxy)
                val result = sendQuery(TdApi.PingProxy(tdProxy))
                val latencyMs =
                    if (result is TdApi.Seconds) {
                        (result.seconds * 1000.0).toLong()
                    } else {
                        null
                    }
                withContext(Dispatchers.Main) { callback(latencyMs) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(null) }
            }
        }
    }

    suspend fun pingProxy(
        proxy: ProxyItem,
        timeoutMs: Long = 3000L,
    ): Long? {
        if (hasClient()) {
            try {
                val tdProxy = buildTdApiProxy(proxy)
                val startTime = System.currentTimeMillis()
                val result =
                    withTimeoutOrNull(timeoutMs) {
                        sendQuery(TdApi.PingProxy(tdProxy))
                    }
                if (result is TdApi.Seconds) {
                    val duration = (result.seconds * 1000).toLong()
                    return if (duration > 0) duration else (System.currentTimeMillis() - startTime)
                }
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportInfo(
                    tag,
                    "TdApi.PingProxy failed for ${proxy.server}:${proxy.port}: ${e.message}",
                )
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val startTime = System.currentTimeMillis()
                val socket = java.net.Socket()
                socket.connect(java.net.InetSocketAddress(proxy.server, proxy.port), timeoutMs.toInt())
                val latency = System.currentTimeMillis() - startTime
                socket.close()
                latency
            } catch (_: Exception) {
                null
            }
        }
    }

    fun pingProxy(
        proxyId: Int,
        callback: (Long?) -> Unit,
    ) {
        val proxy = getProxies().find { it.id == proxyId }
        if (proxy != null) {
            pingProxy(proxy, callback)
        } else {
            callback(null)
        }
    }

    fun parseProxyUri(uri: Uri): ProxyItem? {
        val scheme = uri.scheme?.lowercase(Locale.getDefault()) ?: return null
        val host = uri.host?.lowercase(Locale.getDefault()) ?: ""
        val path = uri.path?.lowercase(Locale.getDefault()) ?: ""

        val isMtproto: Boolean
        val isSocks5: Boolean

        if (scheme == "tg") {
            isMtproto = host == "proxy"
            isSocks5 = host == "socks"
        } else if (scheme == "http" || scheme == "https") {
            if (host != "t.me" && host != "telegram.me") return null
            isMtproto = path.startsWith("/proxy")
            isSocks5 = path.startsWith("/socks")
        } else {
            return null
        }

        if (!isMtproto && !isSocks5) return null

        val server = uri.getQueryParameter("server") ?: uri.getQueryParameter("host") ?: ""
        if (server.isBlank()) return null

        val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 1080

        return if (isMtproto) {
            val secret = uri.getQueryParameter("secret") ?: ""
            ProxyItem(server = server, port = port, type = ProxyType.MTPROTO, secret = secret)
        } else {
            val username = uri.getQueryParameter("user") ?: uri.getQueryParameter("username") ?: ""
            val password = uri.getQueryParameter("pass") ?: uri.getQueryParameter("password") ?: ""
            ProxyItem(server = server, port = port, type = ProxyType.SOCKS5, username = username, password = password)
        }
    }

    fun parseProxyUrl(url: String): ProxyItem? {
        return try {
            parseProxyUri(Uri.parse(url))
        } catch (e: Exception) {
            null
        }
    }

    fun runAutoProxyFailover(callback: ((ProxyItem?, Long?) -> Unit)? = null) {
        if (!ProxyStorage.isAutoProxyFailoverEnabled(context)) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "Auto proxy failover disabled by user preference")
            setFailoverStatus("Auto failover disabled in settings")
            callback?.invoke(null, null)
            return
        }

        val storedProxies = ProxyStorage.getProxies(context)
        if (storedProxies.isEmpty()) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "No saved proxies available for failover")
            setFailoverStatus("Connection timeout. No saved proxies found.")
            callback?.invoke(null, null)
            return
        }

        scope.launch {
            setFailoverStatus("⚠️ Network block detected. Benchmarking proxies...")
            com.teleflip.app.report.AdbReporter.reportInfo(
                tag,
                "Starting proxy failover ping benchmarks across ${storedProxies.size} proxies",
            )

            var bestProxy: ProxyItem? = null
            var bestIndex = -1
            var bestPing: Long = Long.MAX_VALUE

            for ((index, proxy) in storedProxies.withIndex()) {
                setFailoverStatus("Benchmarking proxy ${index + 1}/${storedProxies.size} (${proxy.server}:${proxy.port})...")
                val ping = pingProxy(proxy, timeoutMs = 2500L)
                if (ping != null) {
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Proxy benchmark: #${index + 1} (${proxy.type}) = ${ping}ms",
                    )
                    if (ping < bestPing) {
                        bestPing = ping
                        bestProxy = proxy
                        bestIndex = index
                    }
                    if (bestPing < 300L) {
                        break
                    }
                } else {
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Proxy benchmark: #${index + 1} (${proxy.type}) = Failed",
                    )
                }
            }

            if (bestProxy != null && bestPing != Long.MAX_VALUE) {
                val pingMs = bestPing
                setFailoverStatus("🟢 Auto-selected Proxy: ${bestProxy.server}:${bestProxy.port} (${pingMs}ms)")
                com.teleflip.app.report.AdbReporter.reportInfo(
                    tag,
                    "Selected best proxy: #${bestIndex + 1} (${bestProxy.type}) with latency ${pingMs}ms",
                )

                try {
                    val updatedProxy = enableProxyInternal(bestProxy.id)
                    val activeProxy = ProxyStorage.getEnabledProxy(context) ?: updatedProxy
                    if (updatedProxy != null) {
                        retryConnection()
                        callback?.invoke(activeProxy, pingMs)
                    } else {
                        callback?.invoke(null, null)
                    }
                } catch (_: Exception) {
                    callback?.invoke(null, null)
                }
            } else {
                setFailoverStatus("🔴 Proxy failover: All stored proxies unreachable")
                // Unreachable proxies are a network condition, not
                // an app fault: the status above tells the user and
                // each benchmark is already logged, so warn only
                // instead of filing a bug report per attempt.
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "Proxy failover failed: no working proxy found")
                callback?.invoke(null, null)
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "MagicNumber")
    fun handleDeepLinkProxy(
        uri: android.net.Uri,
        callback: ((Boolean, String) -> Unit)? = null,
    ) {
        val server = uri.getQueryParameter("server") ?: uri.getQueryParameter("host") ?: ""
        if (server.isBlank()) {
            val err = "Invalid proxy link: missing server"
            setFailoverStatus("🔴 $err")
            callback?.invoke(false, err)
            return
        }

        val portStr = uri.getQueryParameter("port") ?: ""
        val secret = uri.getQueryParameter("secret") ?: ""
        val username = uri.getQueryParameter("username") ?: uri.getQueryParameter("user") ?: ""
        val password = uri.getQueryParameter("password") ?: uri.getQueryParameter("pass") ?: ""

        val type = if (secret.isNotBlank()) ProxyType.MTPROTO else ProxyType.SOCKS5
        val defaultPort = if (type == ProxyType.MTPROTO) 443 else 1080
        val port = portStr.toIntOrNull() ?: defaultPort

        val newItem =
            ProxyItem(
                server = server,
                port = port,
                type = type,
                username = username,
                password = password,
                secret = secret,
                isEnabled = false,
            )

        val savedProxy = ProxyStorage.saveProxy(context, newItem)
        setFailoverStatus("Verifying deep-link proxy ${savedProxy.server}:${savedProxy.port}...")

        scope.launch {
            val ping = pingProxy(savedProxy, timeoutMs = 3000L)
            if (ping != null) {
                try {
                    enableProxyInternal(savedProxy.id)
                    val msg = "🟢 Proxy deep-link activated: ${savedProxy.server}:${savedProxy.port} (${ping}ms)"
                    setFailoverStatus(msg)
                    callback?.invoke(true, msg)
                } catch (e: Exception) {
                    val msg = "🔴 Failed to enable deep-link proxy: ${e.message ?: "Unknown error"}"
                    setFailoverStatus(msg)
                    callback?.invoke(false, msg)
                }
            } else {
                val msg = "🔴 Deep-link proxy failed latency ping test: ${savedProxy.server}:${savedProxy.port}"
                setFailoverStatus(msg)
                callback?.invoke(false, msg)
            }
        }
    }
}
