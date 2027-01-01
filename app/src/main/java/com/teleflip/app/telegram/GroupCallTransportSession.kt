package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallAudioState
import com.teleflip.app.calls.GroupCallTransport
import com.teleflip.app.model.CallAudioRoute
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Owns the NTgCalls group-call transport instance, dedicated serial executor/dispatcher,
 * and [CallAudioSession] route lifecycle for [GroupCallFlow].
 */
internal class GroupCallTransportSession(
    private val context: Context,
    private val scope: CoroutineScope,
    private val transportFactory: (Context) -> GroupCallTransport,
    private val audioFactory: (Context) -> CallAudioSession,
    private val callTaskDispatcher: CoroutineDispatcher? = null,
) {
    private val transportLock = Any()
    private var transportGeneration = 0L
    private var transport: GroupCallTransport? = null
    private var ownedExecutor: ExecutorService? = null
    private var ownedDispatcher: ExecutorCoroutineDispatcher? = null
    private val callAudio by lazy { audioFactory(context) }

    @Volatile var audioPrepared: Boolean = false
        private set

    @Volatile var lastAudioState: CallAudioState = CallAudioState()
        private set

    fun prepareAudio(
        onFocusLost: () -> Unit,
        onState: (CallAudioState) -> Unit,
    ) {
        callAudio.start(
            onFocusLost = onFocusLost,
            onRoutesChanged = { state -> updateAudioState(state, onState) },
        )
        audioPrepared = true
        val active = runCatching { callAudio.activeRoute() }.getOrDefault(lastAudioState.activeRoute)
        val available =
            runCatching { callAudio.availableRoutes() }.getOrNull()?.takeIf { it.isNotEmpty() }
                ?: lastAudioState.availableRoutes
        updateAudioState(CallAudioState(activeRoute = active, availableRoutes = available), onState)
    }

    fun selectRoute(
        route: CallAudioRoute,
        onState: (CallAudioState) -> Unit,
    ) {
        if (!audioPrepared) return
        runCatching { callAudio.selectRoute(route) }
        val active = runCatching { callAudio.activeRoute() }.getOrDefault(route)
        val available = runCatching { callAudio.availableRoutes() }.getOrDefault(lastAudioState.availableRoutes)
        updateAudioState(CallAudioState(activeRoute = active, availableRoutes = available), onState)
    }

    fun refreshRoutes() {
        if (audioPrepared) {
            runCatching { callAudio.refreshRoutes() }
        }
    }

    fun stopAudio() {
        audioPrepared = false
        lastAudioState = CallAudioState()
        runCatching { callAudio.stop() }
    }

    private fun updateAudioState(
        state: CallAudioState,
        onState: (CallAudioState) -> Unit,
    ) {
        val routes = state.availableRoutes.ifEmpty { listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER) }
        val normalized = CallAudioState(activeRoute = state.activeRoute, availableRoutes = routes)
        lastAudioState = normalized
        onState(normalized)
    }

    fun dispatcher(): CoroutineDispatcher {
        if (callTaskDispatcher != null) return callTaskDispatcher
        return synchronized(transportLock) {
            ownedDispatcher ?: run {
                val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "TeleFlipGroupCall").apply { isDaemon = true } }
                val dispatcher = executor.asCoroutineDispatcher()
                ownedExecutor = executor
                ownedDispatcher = dispatcher
                dispatcher
            }
        }
    }

    fun currentTransport(): GroupCallTransport? = synchronized(transportLock) { transport }

    fun getOrCreateTransport(): GroupCallTransport? {
        val generation =
            synchronized(transportLock) {
                transport?.let { return it }
                transportGeneration
            }
        val created = transportFactory(context)
        val stale =
            synchronized(transportLock) {
                if (transportGeneration != generation) {
                    true
                } else {
                    transport = created
                    false
                }
            }
        return if (stale) {
            runCatching { created.release() }
            null
        } else {
            created
        }
    }

    fun teardownTransport(groupCallId: Int?) {
        val activeTransport: GroupCallTransport?
        val dispatcher: CoroutineDispatcher?
        val executor: ExecutorService?
        synchronized(transportLock) {
            transportGeneration++
            activeTransport = transport
            transport = null
            dispatcher = ownedDispatcher
            ownedDispatcher = null
            executor = ownedExecutor
            ownedExecutor = null
        }
        if (activeTransport == null) {
            executor?.shutdown()
            return
        }
        val teardownDispatcher = callTaskDispatcher ?: dispatcher
        if (teardownDispatcher != null) {
            scope.launch(teardownDispatcher) {
                try {
                    if (groupCallId != null) runCatching { activeTransport.stop(groupCallId) }
                    runCatching { activeTransport.release() }
                } finally {
                    executor?.shutdown()
                }
            }
        } else {
            try {
                if (groupCallId != null) runCatching { activeTransport.stop(groupCallId) }
                runCatching { activeTransport.release() }
            } finally {
                executor?.shutdown()
            }
        }
    }
}
