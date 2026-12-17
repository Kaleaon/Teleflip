package com.teleflip.app.telegram

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.CallTransportController
import com.teleflip.app.calls.NtgCallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.showMissedCallNotification
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Voice-call subsystem: call state, transport/audio wiring,
 * initiate/accept/discard, update + signaling handling and
 * session teardown. Extracted verbatim from TelegramManager
 * (CODE-01 slice 113); TelegramManager keeps delegating stubs
 * with the original signatures. The active-call state flow
 * (tests reflect on the manager's backing field), the
 * missed-call count/notified set, the user cache and the chat
 * map stay in TelegramManager and arrive as shared-state
 * seams; tdClient, backgroundPushEnabled and
 * reportOperationError arrive as provider/lambda seams.
 */
@Suppress("LongParameterList")
class CallFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val tag: String,
    private val activeCall: MutableStateFlow<ActiveCall?>,
    private val missedCallCount: MutableStateFlow<Int>,
    private val missedNotifiedCallIds: MutableSet<Int>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val tdClient: () -> Client?,
    private val backgroundPushEnabled: () -> Boolean,
    private val reportOperationError: (String) -> Unit,
    private val transportFactory: (Context) -> CallTransport,
    private val audioFactory: (Context) -> CallAudioSession,
    private val callTaskDispatcher: CoroutineDispatcher?,
    private val tonePlayerFactory: (Context) -> CallTonePlayer,
    private val protocolProvider: () -> TdApi.CallProtocol = { NtgCallTransport.supportedProtocol() },
) {
    private val transportLock = Any()
    private var transportGeneration = 0L
    private var transportController: CallTransportController? = null
    private var ownedExecutor: ExecutorService? = null
    private var ownedDispatcher: ExecutorCoroutineDispatcher? = null
    private val callAudio by lazy { audioFactory(context) }
    private val callTonePlayer by lazy { tonePlayerFactory(context) }
    private var callClock: Job? = null
    private var acceptingCallId: Int? = null
    private var connectedAt: Long? = null

    @Volatile private var callAudioPrepared = false

    @Volatile private var callRequestPending = false

    @Volatile private var cancelCallRequest = false

    val hasOngoingCall: Boolean get() = callRequestPending || activeCall.value?.state?.let { it != CallState.ERROR && it != CallState.DISCARDED } == true

    internal val hasActiveTransportForTesting: Boolean
        get() = synchronized(transportLock) { transportController != null }

    internal val hasActiveExecutorForTesting: Boolean
        get() = synchronized(transportLock) { ownedExecutor != null }

    private fun ActiveCall.isActiveFor(callId: Int): Boolean = this.callId == callId && state !in TERMINAL_OR_ENDING_STATES

    private fun obtainCallDispatcher(): CoroutineDispatcher {
        if (callTaskDispatcher != null) return callTaskDispatcher
        return synchronized(transportLock) {
            ownedDispatcher ?: run {
                val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "TeleFlipCall").apply { isDaemon = true } }
                val dispatcher = executor.asCoroutineDispatcher()
                ownedExecutor = executor
                ownedDispatcher = dispatcher
                dispatcher
            }
        }
    }

    private fun createTransportController(): CallTransportController =
        CallTransportController(
            transportFactory(context),
            onSignaling = { id, data ->
                tdClient()?.send(TdApi.SendCallSignalingData(id, data)) { result ->
                    if (result is TdApi.Error) failCall(id, result.message)
                }
            },
            onState = { id, state ->
                scope.launch(Dispatchers.Main) {
                    val current = activeCall.value
                    if (current != null && current.isActiveFor(id)) {
                        when (state) {
                            TransportState.CONNECTED -> {
                                activeCall.value = current.copy(state = CallState.READY)
                                if (connectedAt == null) connectedAt = SystemClock.elapsedRealtime()
                                if (callClock?.isActive != true) {
                                    callClock =
                                        scope.launch {
                                            while (activeCall.value?.callId == id) {
                                                activeCall.update {
                                                    it?.takeIf {
                                                            call ->
                                                        call.callId == id
                                                    }?.copy(durationSec = ((SystemClock.elapsedRealtime() - (connectedAt ?: SystemClock.elapsedRealtime())) / 1000).toInt()) ?: it
                                                }
                                                delay(1000)
                                            }
                                        }
                                }
                            }
                            TransportState.CONNECTING -> activeCall.value = current.copy(state = CallState.CONNECTING)
                            else -> failCall(id, "Call audio connection ended")
                        }
                    }
                }
            },
        )

    private fun getOrCreateCallTransport(): CallTransportController? {
        val generation =
            synchronized(transportLock) {
                transportController?.let { return it }
                transportGeneration
            }
        val created = createTransportController()
        val stale =
            synchronized(transportLock) {
                if (transportGeneration != generation) {
                    true
                } else {
                    transportController = created
                    false
                }
            }
        if (stale) {
            runCatching { created.release() }
            return null
        }
        return created
    }

    private fun teardownCallTransport(callId: Int?) {
        val controller: CallTransportController?
        val dispatcher: CoroutineDispatcher?
        val executor: ExecutorService?
        synchronized(transportLock) {
            transportGeneration++
            controller = transportController
            transportController = null
            dispatcher = ownedDispatcher
            ownedDispatcher = null
            executor = ownedExecutor
            ownedExecutor = null
        }
        if (controller == null) {
            executor?.shutdown()
            return
        }
        val teardownDispatcher = callTaskDispatcher ?: dispatcher
        if (teardownDispatcher != null) {
            scope.launch(teardownDispatcher) {
                try {
                    if (callId != null) runCatching { controller.stop(callId) }
                    runCatching { controller.release() }
                } finally {
                    executor?.shutdown()
                }
            }
        } else {
            try {
                if (callId != null) runCatching { controller.stop(callId) }
                runCatching { controller.release() }
            } finally {
                executor?.shutdown()
            }
        }
    }

    private fun prepareCallAudio() {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { "Microphone permission is required for calls" }
        callAudio.start { activeCall.value?.let { failCall(it.callId, "Call audio focus was lost") } }
        callAudioPrepared = true
        callAudio.speaker(activeCall.value?.isSpeakerOn ?: false)
    }

    private fun stopPreparedCallAudio() {
        callTonePlayer.stop()
        callAudioPrepared = false
        runCatching { callAudio.stop() }
    }

    private fun releaseCallAudio(id: Int) {
        callTonePlayer.stop()
        if (acceptingCallId == id) acceptingCallId = null
        callClock?.cancel()
        callClock = null
        connectedAt = null
        teardownCallTransport(id)
        stopPreparedCallAudio()
    }

    fun onCallAudioServiceStopped() {
        if (callAudioPrepared) activeCall.value?.let { failCall(it.callId, "Call audio service stopped") }
    }

    private fun failCall(
        id: Int,
        message: String,
    ) {
        scope.launch(Dispatchers.Main) {
            callTonePlayer.stop()
            if (activeCall.value?.callId != id || activeCall.value?.state == CallState.DISCARDED || activeCall.value?.state == CallState.ERROR) return@launch
            activeCall.update { it?.copy(state = CallState.ERROR) }
            releaseCallAudio(id)
            reportOperationError(message)
            tdClient()?.send(TdApi.DiscardCall(id, true, "", activeCall.value?.durationSec ?: 0, false, 0L)) { }
        }
    }

    fun initiateTelegramCall(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val userName =
            userCache[userId]?.let { u ->
                if (!u.lastName.isNullOrBlank()) "${u.firstName} ${u.lastName}" else u.firstName
            } ?: chatMap[userId]?.title ?: "Telegram Call"

        val client = tdClient()
        if (client == null) {
            onResult?.invoke(false, "TDLib client is not available")
            return
        }
        if (hasOngoingCall) {
            onResult?.invoke(false, "Another call is already active")
            return
        }
        try {
            prepareCallAudio()
            callRequestPending = true
            cancelCallRequest = false
            val protocol = protocolProvider()
            val req = TdApi.CreateCall(userId, protocol, false)
            client.send(req) { result ->
                scope.launch(Dispatchers.Main) {
                    callRequestPending = false
                    if (result is TdApi.CallId) {
                        if (cancelCallRequest) {
                            client.send(TdApi.DiscardCall(result.id, false, "", 0, false, 0L)) { }
                            stopPreparedCallAudio()
                            onResult?.invoke(false, "Call canceled")
                            return@launch
                        }
                        if (activeCall.value?.callId != result.id) {
                            activeCall.value =
                                ActiveCall(
                                    callId = result.id,
                                    userId = userId,
                                    userName = userName,
                                    isOutgoing = true,
                                    state = CallState.PENDING,
                                    durationSec = 0,
                                )
                        }
                        callTonePlayer.startDialTone()
                        onResult?.invoke(true, "Call initiated (ID: ${result.id})")
                    } else if (result is TdApi.Error) {
                        stopPreparedCallAudio()
                        onResult?.invoke(false, result.message)
                    } else {
                        stopPreparedCallAudio()
                        onResult?.invoke(false, "Call initiation returned unexpected result")
                    }
                }
            }
        } catch (e: Throwable) {
            callRequestPending = false
            if (activeCall.value == null) stopPreparedCallAudio()
            Log.e(tag, "Failed to create call: ${e.message}")
            onResult?.invoke(false, e.message)
        }
    }

    fun acceptCall(
        callId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(false, "TDLib client is not available")
            return
        }
        if (acceptingCallId == callId) {
            onResult?.invoke(true, "Call acceptance is already in progress")
            return
        }
        if (activeCall.value?.callId != callId || activeCall.value?.state != CallState.PENDING) {
            onResult?.invoke(false, "This call is no longer available")
            return
        }
        val protocol =
            try {
                prepareCallAudio()
                protocolProvider()
            } catch (error: Throwable) {
                runCatching { callAudio.stop() }
                onResult?.invoke(false, error.message)
                reportOperationError(error.message ?: "Unable to start call audio")
                return
            }
        val req =
            TdApi.AcceptCall().apply {
                this.callId = callId
                this.protocol = protocol
            }
        acceptingCallId = callId
        client.send(req) { result ->
            scope.launch(Dispatchers.Main) {
                if (activeCall.value?.callId != callId) return@launch
                if (result is TdApi.Ok) {
                    activeCall.update { if (it?.callId == callId && it.state == CallState.PENDING) it.copy(state = CallState.EXCHANGING_KEYS) else it }
                    onResult?.invoke(true, "Call accepted")
                } else if (result is TdApi.Error) {
                    releaseCallAudio(callId)
                    onResult?.invoke(false, result.message)
                } else {
                    releaseCallAudio(callId)
                    onResult?.invoke(false, "Failed to accept call")
                }
            }
        }
    }

    fun endCurrentCall(discard: (Int, Int) -> Unit = { callId, durationSec -> discardCall(callId, durationSec) }) {
        callTonePlayer.stop()
        val call = activeCall.value
        if (call != null) {
            discard(call.callId, call.durationSec)
        } else if (callRequestPending) {
            cancelCallRequest = true
            stopPreparedCallAudio()
        }
    }

    fun stopDialTone() {
        callTonePlayer.stop()
    }

    fun discardCall(
        callId: Int,
        durationSec: Int = 0,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        if (activeCall.value?.callId == callId && activeCall.value?.state in setOf(CallState.HANGING_UP, CallState.DISCARDED, CallState.ERROR)) {
            onResult?.invoke(true, "Call is already ending")
            return
        }
        val client = tdClient()
        if (activeCall.value?.callId != callId) {
            onResult?.invoke(false, "This call is no longer active")
            return
        }
        if (client == null) {
            releaseCallAudio(callId)
            activeCall.update { if (it?.callId == callId) it.copy(state = CallState.DISCARDED) else it }
            onResult?.invoke(false, "TDLib is not initialized")
            return
        }
        releaseCallAudio(callId)
        activeCall.update { if (it?.callId == callId) it.copy(state = CallState.HANGING_UP) else it }
        val req =
            TdApi.DiscardCall().apply {
                this.callId = callId
                this.isDisconnected = false
                this.inviteLink = ""
                this.duration = durationSec
                this.isVideo = activeCall.value?.isVideo ?: false
                this.connectionId = 0L
            }
        client.send(req) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.Ok) {
                    activeCall.update { if (it?.callId == callId) it.copy(state = CallState.DISCARDED) else it }
                    scope.launch {
                        delay(1200L)
                        if (activeCall.value?.callId == callId) activeCall.value = null
                    }
                    onResult?.invoke(true, "Call discarded")
                } else if (result is TdApi.Error) {
                    activeCall.update { if (it?.callId == callId) it.copy(state = CallState.ERROR) else it }
                    reportOperationError(result.message)
                    onResult?.invoke(false, result.message)
                }
            }
        }
    }

    fun updateCallAudioState(
        isMuted: Boolean? = null,
        isSpeakerOn: Boolean? = null,
    ) {
        val curr = activeCall.value ?: return
        try {
            if (isSpeakerOn != null) callAudio.speaker(isSpeakerOn)
            val dispatcher =
                synchronized(transportLock) {
                    if (transportController == null) null else callTaskDispatcher ?: ownedDispatcher
                }
            if (isMuted != null && dispatcher != null) {
                scope.launch(dispatcher) {
                    try {
                        val transport = synchronized(transportLock) { transportController } ?: return@launch
                        transport.setMuted(curr.callId, isMuted)
                    } catch (error: Throwable) {
                        failCall(curr.callId, error.message ?: "Unable to mute call")
                    }
                }
            }
        } catch (error: Exception) {
            reportOperationError(error.message ?: "Unable to change audio output")
            return
        }
        activeCall.value =
            curr.copy(
                isMuted = isMuted ?: curr.isMuted,
                isSpeakerOn = isSpeakerOn ?: curr.isSpeakerOn,
            )
    }

    fun updateCallDuration(durationSec: Int) {
        val curr = activeCall.value ?: return
        activeCall.value = curr.copy(durationSec = durationSec)
    }

    fun handleCallUpdate(call: TdApi.Call) {
        val previous = activeCall.value
        val terminalUpdate = call.state is TdApi.CallStateDiscarded || call.state is TdApi.CallStateError
        if (previous?.callId == call.id && (previous.state == CallState.ERROR || previous.state == CallState.DISCARDED || previous.state == CallState.HANGING_UP) && !terminalUpdate) return
        if (callRequestPending && !call.isOutgoing) {
            tdClient()?.send(TdApi.DiscardCall(call.id, false, "", 0, call.isVideo, 0L)) { }
            return
        }
        if (previous != null && previous.callId != call.id && previous.state != CallState.ERROR && previous.state != CallState.DISCARDED) {
            tdClient()?.send(TdApi.DiscardCall(call.id, false, "", 0, call.isVideo, 0L)) { }
            return
        }
        val state =
            when (call.state.constructor) {
                TdApi.CallStatePending.CONSTRUCTOR -> CallState.PENDING
                TdApi.CallStateExchangingKeys.CONSTRUCTOR -> CallState.EXCHANGING_KEYS
                TdApi.CallStateReady.CONSTRUCTOR -> if (activeCall.value?.callId == call.id && activeCall.value?.state == CallState.READY) CallState.READY else CallState.CONNECTING
                TdApi.CallStateHangingUp.CONSTRUCTOR -> CallState.HANGING_UP
                TdApi.CallStateDiscarded.CONSTRUCTOR -> CallState.DISCARDED
                TdApi.CallStateError.CONSTRUCTOR -> CallState.ERROR
                else -> CallState.PENDING
            }

        val userName =
            userCache[call.userId]?.let { u ->
                if (!u.lastName.isNullOrBlank()) "${u.firstName} ${u.lastName}" else u.firstName
            } ?: chatMap[call.userId]?.title ?: "Telegram Call"

        val existing = activeCall.value?.takeIf { it.callId == call.id }
        val updated =
            ActiveCall(
                callId = call.id,
                userId = call.userId,
                userName = userName,
                isOutgoing = call.isOutgoing,
                state = state,
                durationSec = existing?.durationSec ?: 0,
                verificationEmojis = (call.state as? TdApi.CallStateReady)?.emojis?.toList() ?: existing?.verificationEmojis.orEmpty(),
                isMuted = existing?.isMuted ?: false,
                isSpeakerOn = existing?.isSpeakerOn ?: false,
                isVideo = call.isVideo,
            )
        activeCall.value = updated
        if (call.isOutgoing) {
            if ((state == CallState.PENDING || state == CallState.EXCHANGING_KEYS) && call.state !is TdApi.CallStateReady) {
                callTonePlayer.startDialTone()
            } else {
                callTonePlayer.stop()
                if ((state == CallState.DISCARDED || state == CallState.ERROR) &&
                    (existing?.state == CallState.PENDING || existing?.state == CallState.EXCHANGING_KEYS || existing?.state == CallState.CONNECTING)
                ) {
                    callTonePlayer.playBusyTone()
                }
            }
        } else {
            if (state == CallState.PENDING) {
                callTonePlayer.startRingtone()
            } else {
                callTonePlayer.stop()
            }
        }
        if (state != CallState.PENDING) {
            runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager)?.cancel(900000 + call.id) }
        }
        if (call.state is TdApi.CallStateReady) {
            val dispatcher = obtainCallDispatcher()
            scope.launch(dispatcher) {
                try {
                    val current = activeCall.value?.takeIf { it.isActiveFor(call.id) } ?: return@launch
                    val transport = getOrCreateCallTransport() ?: return@launch
                    transport.select(call.id)
                    (call.state as? TdApi.CallStateReady)?.let { ready ->
                        transport.setMuted(call.id, current.isMuted)
                        transport.start(call.id, call.isOutgoing, ready)
                    }
                } catch (error: Throwable) {
                    failCall(call.id, error.message ?: "Unable to start call transport")
                }
            }
        } else if (state == CallState.DISCARDED || state == CallState.ERROR || state == CallState.HANGING_UP) {
            releaseCallAudio(call.id)
        }
        if (!call.isOutgoing && state == CallState.PENDING && backgroundPushEnabled()) {
            NotificationHelper.showIncomingCallNotification(context, call.id, userName, call.isVideo)
        }

        val discardedReason = (call.state as? TdApi.CallStateDiscarded)?.reason
        if (!call.isOutgoing && discardedReason is TdApi.CallDiscardReasonMissed && missedNotifiedCallIds.add(call.id)) {
            missedCallCount.value += 1
            NotificationHelper.showMissedCallNotification(context, call.id, userName, call.isVideo)
        }

        if (state == CallState.DISCARDED || state == CallState.ERROR) {
            scope.launch {
                delay(1500L)
                if (activeCall.value?.callId == call.id) {
                    activeCall.value = null
                }
            }
        }
    }

    fun handleCallSignalingData(
        callId: Int,
        data: ByteArray,
    ) {
        scope.launch(Dispatchers.Main) {
            if (activeCall.value?.isActiveFor(callId) != true) return@launch
            val dispatcher = obtainCallDispatcher()
            scope.launch(dispatcher) {
                try {
                    if (activeCall.value?.isActiveFor(callId) == true) {
                        val transport = getOrCreateCallTransport() ?: return@launch
                        transport.select(callId)
                        transport.receiveSignaling(callId, data)
                    }
                } catch (error: Throwable) {
                    failCall(callId, error.message ?: "Invalid call signaling")
                }
            }
        }
    }

    fun onTrimMemory(level: Int) {
        if (!MemoryTrimPolicy.shouldClearHeavyCaches(level)) return
        if (hasOngoingCall) return
        teardownCallTransport(callId = null)
    }

    fun clearCallSession() {
        cancelCallRequest = true
        callRequestPending = false
        activeCall.value?.let { releaseCallAudio(it.callId) }
        teardownCallTransport(callId = null)
        if (callAudioPrepared) stopPreparedCallAudio()
        activeCall.value = null
    }

    companion object {
        private val TERMINAL_OR_ENDING_STATES = setOf(CallState.ERROR, CallState.DISCARDED, CallState.HANGING_UP)
    }
}
