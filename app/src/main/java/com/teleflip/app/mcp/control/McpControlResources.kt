package com.teleflip.app.mcp.control

import android.os.Handler
import android.os.Looper
import com.teleflip.app.IdleTimeoutExecutors
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ExecutorService

/**
 * Lazily allocated runtime resources for [McpControl]. Kept in a separate
 * holder so [McpControl] allocates zero caches, RNGs, handlers, or worker
 * threads until MCP controls are actually used.
 */
internal class McpControlResources(
    private val prefsName: String,
    private val keyEvents: String,
    private val maxEvents: Int,
) {
    @Volatile
    private var eventLogCacheLazy: Lazy<McpEventLogCache> = newEventLogCacheLazy()
    val eventLogCache: McpEventLogCache
        get() = eventLogCacheLazy.value

    @Volatile
    private var defaultSecureRandomLazy: Lazy<SecureRandom> = lazy { SecureRandom() }

    @Volatile
    private var customSecureRandom: SecureRandom? = null
    var secureRandom: SecureRandom
        get() = customSecureRandom ?: defaultSecureRandomLazy.value
        set(value) {
            customSecureRandom = value
        }

    @Volatile
    private var closeExecutorLazy: Lazy<ExecutorService> = newCloseExecutorLazy()
    val closeExecutor: ExecutorService
        get() = closeExecutorLazy.value

    @Volatile
    private var mainHandlerLazy: Lazy<Handler> = lazy { Handler(Looper.getMainLooper()) }
    val mainHandler: Handler
        get() = mainHandlerLazy.value

    fun closeSocketAsync(toClose: Socket?) {
        if (toClose != null) closeExecutor.execute { closeQuietly(toClose) }
    }

    fun closeQuietly(toClose: Socket?) {
        if (toClose == null) return
        try {
            toClose.close()
        } catch (ignored: Exception) {
            // Already gone; disabling must never crash the app.
        }
    }

    fun isEventLogCacheInitialized(): Boolean = eventLogCacheLazy.isInitialized()

    fun isCloseExecutorInitialized(): Boolean = closeExecutorLazy.isInitialized()

    fun isDefaultSecureRandomInitialized(): Boolean = defaultSecureRandomLazy.isInitialized()

    fun isMainHandlerInitialized(): Boolean = mainHandlerLazy.isInitialized()

    fun resetForTesting() {
        if (eventLogCacheLazy.isInitialized()) {
            eventLogCacheLazy.value.resetForTesting()
        }
        eventLogCacheLazy = newEventLogCacheLazy()
        if (closeExecutorLazy.isInitialized()) {
            closeExecutorLazy.value.shutdown()
        }
        closeExecutorLazy = newCloseExecutorLazy()
        defaultSecureRandomLazy = lazy { SecureRandom() }
        customSecureRandom = null
        mainHandlerLazy = lazy { Handler(Looper.getMainLooper()) }
    }

    private fun newEventLogCacheLazy(): Lazy<McpEventLogCache> = lazy { McpEventLogCache(prefsName, keyEvents, maxEvents) }

    private fun newCloseExecutorLazy(): Lazy<ExecutorService> = lazy { IdleTimeoutExecutors.newSingleThreadExecutor("mcp-control-close") }
}
