package com.teleflip.app.telegram

import android.Manifest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallAudioState
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.CallAudioRouteType
import com.teleflip.app.model.CallState
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.storage.AccountSlots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.atLeast
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.isA
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class TelegramCallTransportTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var manager: TelegramManager
    private lateinit var client: Client
    private lateinit var audio: CallAudioSession
    private lateinit var tonePlayer: CallTonePlayer
    private val transport = TestTransport()
    private var transportFactoryCalls = 0
    private var protocolLookups = 0

    private class TestTransport : CallTransport {
        var starts = 0
        var stops = 0
        var releases = 0
        var muted = false
        var connection: ((TransportState) -> Unit)? = null
        var outgoingSignal: ((ByteArray) -> Unit)? = null
        val received = mutableListOf<ByteArray>()

        override fun protocol() = TdApi.CallProtocol(true, true, 92, 220, arrayOf("supported"))

        override fun start(
            callId: Int,
            isOutgoing: Boolean,
            ready: TdApi.CallStateReady,
            initiallyMuted: Boolean,
            onSignaling: (ByteArray) -> Unit,
            onState: (TransportState) -> Unit,
        ) {
            starts++
            connection = onState
            outgoingSignal = onSignaling
        }

        override fun receiveSignaling(
            callId: Int,
            data: ByteArray,
        ) {
            received.add(data)
        }

        override fun setMuted(
            callId: Int,
            muted: Boolean,
        ) {
            this.muted = muted
        }

        override fun stop(callId: Int) {
            stops++
        }

        override fun release() {
            releases++
        }
    }

    @Before fun setUp() {
        setTestMainDispatcher(dispatcher)
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        AccountSlots.setActiveSlot(context, 1)
        transportFactoryCalls = 0
        protocolLookups = 0
        audio = mock(CallAudioSession::class.java)
        tonePlayer = mock(CallTonePlayer::class.java)
        client = mock(Client::class.java)
        manager =
            TelegramManager(
                context,
                transportFactory = {
                    transportFactoryCalls++
                    transport
                },
                audioFactory = { audio },
                callTaskDispatcher = dispatcher,
                tonePlayerFactory = { tonePlayer },
                protocolProvider = {
                    protocolLookups++
                    transport.protocol()
                },
            )
        manager.setTdClientForTesting(client)
    }

    @After fun tearDown() {
        manager.activeCall.value?.let { manager.handleCallUpdate(call(TdApi.CallStateDiscarded())) }
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun call(state: TdApi.CallState) =
        TdApi.Call().apply {
            id = 7
            userId = 10
            isOutgoing = true
            this.state = state
        }

    private fun ready() =
        TdApi.CallStateReady().apply {
            encryptionKey = ByteArray(256)
            protocol = transport.protocol()
            servers = arrayOf(TdApi.CallServer())
            emojis = arrayOf("🔑", "☎️", "⭐", "🌻")
        }

    @Test fun readyStartsAudioButOnlyConnectedStartsCallTimer() {
        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        assertEquals(CallState.CONNECTING, manager.activeCall.value?.state)
        assertEquals(0, manager.activeCall.value?.durationSec)
        assertEquals(1, transport.starts)
        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        assertEquals(1, transport.starts)
        transport.connection!!(TransportState.CONNECTED)
        dispatcher.scheduler.runCurrent()
        assertEquals(CallState.READY, manager.activeCall.value?.state)
        assertEquals(4, manager.activeCall.value?.verificationEmojis?.size)
        manager.updateCallAudioState(isMuted = true, isSpeakerOn = true)
        dispatcher.scheduler.runCurrent()
        assertTrue(transport.muted)
        verify(audio).selectRoute(CallAudioRoute.SPEAKER)
        assertTrue(manager.activeCall.value!!.isSpeakerOn)
        assertEquals(CallAudioRoute.SPEAKER, manager.activeCall.value!!.audioRoute)
    }

    @Test fun bluetoothAutoSelectionSwitchAndDisconnectUpdateActiveCallState() {
        val btRoute = CallAudioRoute(id = "bt_7", type = CallAudioRouteType.BLUETOOTH, label = "Pixel Buds", deviceId = 7)
        val initialRoutes = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, btRoute)
        var routeCallback: ((CallAudioState) -> Unit)? = null
        val fakeAudio =
            object : CallAudioSession {
                var active: CallAudioRoute = CallAudioRoute.EARPIECE
                var routes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)

                override fun start(
                    onFocusLost: () -> Unit,
                    onRoutesChanged: (CallAudioState) -> Unit,
                ) {
                    routeCallback = onRoutesChanged
                    routes = initialRoutes
                    active = btRoute
                    onRoutesChanged(CallAudioState(activeRoute = active, availableRoutes = routes))
                }

                override fun availableRoutes(): List<CallAudioRoute> = routes

                override fun activeRoute(): CallAudioRoute = active

                override fun selectRoute(route: CallAudioRoute) {
                    active = route
                    routeCallback?.invoke(CallAudioState(activeRoute = active, availableRoutes = routes))
                }

                override fun refreshRoutes() = Unit

                override fun stop() = Unit
            }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val routingManager =
            TelegramManager(
                context,
                transportFactory = { transport },
                audioFactory = { fakeAudio },
                callTaskDispatcher = dispatcher,
                tonePlayerFactory = { tonePlayer },
                protocolProvider = { transport.protocol() },
            )
        routingManager.setTdClientForTesting(client)

        routingManager.handleCallUpdate(call(TdApi.CallStatePending()).apply { isOutgoing = false })
        routingManager.acceptCall(7)
        dispatcher.scheduler.runCurrent()

        assertEquals(btRoute, routingManager.activeCall.value?.audioRoute)
        assertFalse(routingManager.activeCall.value?.isSpeakerOn ?: true)
        assertEquals(3, routingManager.activeCall.value?.availableAudioRoutes?.size)

        routingManager.selectCallAudioRoute(CallAudioRoute.SPEAKER)
        assertEquals(CallAudioRoute.SPEAKER, routingManager.activeCall.value?.audioRoute)
        assertTrue(routingManager.activeCall.value?.isSpeakerOn ?: false)

        routingManager.selectCallAudioRoute(btRoute)
        assertEquals(btRoute, routingManager.activeCall.value?.audioRoute)
        assertFalse(routingManager.activeCall.value?.isSpeakerOn ?: true)

        fakeAudio.routes = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER)
        fakeAudio.active = CallAudioRoute.EARPIECE
        routeCallback?.invoke(CallAudioState(activeRoute = CallAudioRoute.EARPIECE, availableRoutes = fakeAudio.routes))
        assertEquals(CallAudioRoute.EARPIECE, routingManager.activeCall.value?.audioRoute)
        assertEquals(2, routingManager.activeCall.value?.availableAudioRoutes?.size)
        assertFalse(routingManager.activeCall.value?.isSpeakerOn ?: true)
    }

    @Test fun signalingTravelsBothDirectionsAndHangupStopsTransport() {
        manager.onResult(TdApi.UpdateCall(call(TdApi.CallStatePending())))
        manager.onResult(TdApi.UpdateNewCallSignalingData(7, byteArrayOf(1, 2)))
        dispatcher.scheduler.runCurrent()
        assertTrue(transport.received.isEmpty())
        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        assertArrayEquals(byteArrayOf(1, 2), transport.received.single())
        transport.outgoingSignal!!(byteArrayOf(3))
        verify(client).send(isA(TdApi.SendCallSignalingData::class.java), any())
        manager.handleCallUpdate(call(TdApi.CallStateDiscarded()))
        dispatcher.scheduler.runCurrent()
        assertEquals(1, transport.stops)
        verify(audio).stop()
        assertEquals(CallState.DISCARDED, manager.activeCall.value?.state)
    }

    @Test fun lateReadyUpdateCannotRestartHungUpCall() {
        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        manager.handleCallUpdate(call(TdApi.CallStateDiscarded()))
        dispatcher.scheduler.runCurrent()
        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        assertEquals(1, transport.starts)
        assertEquals(CallState.DISCARDED, manager.activeCall.value?.state)
    }

    @Test fun repeatedAcceptAndHangupKeysSendEachRequestOnce() {
        manager.handleCallUpdate(call(TdApi.CallStatePending()).apply { isOutgoing = false })
        manager.acceptCall(7)
        manager.acceptCall(7)
        verify(client).send(isA(TdApi.AcceptCall::class.java), any())
        manager.discardCall(7)
        manager.discardCall(7)
        verify(client).send(isA(TdApi.DiscardCall::class.java), any())
        dispatcher.scheduler.runCurrent()
        assertEquals(CallState.HANGING_UP, manager.activeCall.value?.state)
    }

    @Test fun missingMicrophonePermissionNeverCreatesCall() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.RECORD_AUDIO)
        var success: Boolean? = null
        manager.initiateTelegramCall(10) { ok, _ -> success = ok }
        assertEquals(false, success)
        verifyNoInteractions(client)
        assertTrue(mockingDetails(audio).invocations.none { it.method.name == "start" })
    }

    @Test fun outgoingCallPlaysDialToneWhilePendingAndStopsWhenReadyOrDiscarded() {
        manager.handleCallUpdate(call(TdApi.CallStatePending()))
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer).startDialTone()

        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer).stop()

        manager.handleCallUpdate(call(TdApi.CallStateDiscarded()))
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer, atLeast(2)).stop()
    }

    @Test fun outgoingCallPlaysBusyToneWhenDeclinedWhilePending() {
        manager.handleCallUpdate(call(TdApi.CallStatePending()))
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer).startDialTone()

        manager.handleCallUpdate(call(TdApi.CallStateDiscarded()))
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer).playBusyTone()
    }

    @Test fun incomingCallPlaysRingtoneAndNeverStartsDialTone() {
        manager.handleCallUpdate(call(TdApi.CallStatePending()).apply { isOutgoing = false })
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer).startRingtone()
        verify(tonePlayer, never()).startDialTone()

        manager.handleCallUpdate(call(TdApi.CallStateDiscarded()).apply { isOutgoing = false })
        dispatcher.scheduler.runCurrent()
        verify(tonePlayer, atLeast(1)).stop()
    }

    @Test fun initiateAndAcceptFailureBeforeReadyUseStaticProtocolWithoutCreatingTransport() {
        doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Error(400, "USER_PRIVACY_RESTRICTED"))
            null
        }.`when`(client).send(isA(TdApi.CreateCall::class.java), any())

        var createSuccess: Boolean? = null
        manager.initiateTelegramCall(10) { ok, _ -> createSuccess = ok }
        dispatcher.scheduler.runCurrent()
        assertEquals(false, createSuccess)
        assertEquals(1, protocolLookups)
        assertEquals(0, transportFactoryCalls)
        assertFalse(manager.hasActiveCallTransportForTesting)

        doAnswer { invocation ->
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            handler.onResult(TdApi.Error(400, "CALL_ALREADY_DECLINED"))
            null
        }.`when`(client).send(isA(TdApi.AcceptCall::class.java), any())

        manager.handleCallUpdate(call(TdApi.CallStatePending()).apply { isOutgoing = false })
        var acceptSuccess: Boolean? = null
        manager.acceptCall(7) { ok, _ -> acceptSuccess = ok }
        dispatcher.scheduler.runCurrent()
        assertEquals(false, acceptSuccess)
        assertEquals(2, protocolLookups)
        assertEquals(0, transportFactoryCalls)
        assertFalse(manager.hasActiveCallTransportForTesting)
    }

    @Test fun secondCallAfterPriorCallEndsCreatesFreshTransportAndSuppressesStaleCallbacks() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val created = mutableListOf<TestTransport>()
        val multiManager =
            TelegramManager(
                context,
                transportFactory = {
                    TestTransport().also { created.add(it) }
                },
                audioFactory = { audio },
                callTaskDispatcher = dispatcher,
                tonePlayerFactory = { tonePlayer },
                protocolProvider = { transport.protocol() },
            )
        multiManager.setTdClientForTesting(client)

        multiManager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        assertEquals(1, created.size)
        val first = created[0]
        val staleConnection = first.connection!!
        val staleSignal = first.outgoingSignal!!
        first.connection!!(TransportState.CONNECTED)
        dispatcher.scheduler.runCurrent()
        assertEquals(CallState.READY, multiManager.activeCall.value?.state)

        multiManager.handleCallUpdate(call(TdApi.CallStateDiscarded()))
        dispatcher.scheduler.runCurrent()
        assertEquals(1, first.stops)
        assertEquals(1, first.releases)
        assertFalse(multiManager.hasActiveCallTransportForTesting)

        val secondCall = call(ready()).apply { id = 8 }
        multiManager.handleCallUpdate(secondCall)
        dispatcher.scheduler.runCurrent()
        assertEquals(2, created.size)
        val second = created[1]
        staleConnection(TransportState.FAILED)
        staleSignal(byteArrayOf(9))
        dispatcher.scheduler.runCurrent()
        assertEquals(CallState.CONNECTING, multiManager.activeCall.value?.state)

        second.connection!!(TransportState.CONNECTED)
        dispatcher.scheduler.runCurrent()
        assertEquals(CallState.READY, multiManager.activeCall.value?.state)

        multiManager.handleCallUpdate(call(TdApi.CallStateDiscarded()).apply { id = 8 })
        dispatcher.scheduler.runCurrent()
        assertEquals(1, second.stops)
        assertEquals(1, second.releases)
        assertFalse(multiManager.hasActiveCallTransportForTesting)
    }

    @Test fun callTeardownDropsTransportAndTerminatesInternalExecutorThread() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val startedLatch = CountDownLatch(1)
        val releasedLatch = CountDownLatch(1)
        val capturedThread = AtomicReference<Thread?>()
        val realExecutorTransport =
            object : CallTransport {
                var stops = 0
                var releases = 0

                override fun protocol() = transport.protocol()

                override fun start(
                    callId: Int,
                    isOutgoing: Boolean,
                    ready: TdApi.CallStateReady,
                    initiallyMuted: Boolean,
                    onSignaling: (ByteArray) -> Unit,
                    onState: (TransportState) -> Unit,
                ) {
                    capturedThread.set(Thread.currentThread())
                    startedLatch.countDown()
                }

                override fun receiveSignaling(
                    callId: Int,
                    data: ByteArray,
                ) = Unit

                override fun setMuted(
                    callId: Int,
                    muted: Boolean,
                ) = Unit

                override fun stop(callId: Int) {
                    stops++
                }

                override fun release() {
                    releases++
                    releasedLatch.countDown()
                }
            }
        val realExecutorManager =
            TelegramManager(
                context,
                transportFactory = { realExecutorTransport },
                audioFactory = { audio },
                callTaskDispatcher = null,
                tonePlayerFactory = { tonePlayer },
                protocolProvider = { transport.protocol() },
            )
        realExecutorManager.setTdClientForTesting(client)

        realExecutorManager.handleCallUpdate(call(ready()))
        assertTrue(startedLatch.await(3, TimeUnit.SECONDS))
        val workerThread = capturedThread.get()
        assertNotNull(workerThread)
        assertTrue(workerThread!!.name.startsWith("TeleFlipCall"))
        assertTrue(realExecutorManager.hasActiveCallTransportForTesting)
        assertTrue(realExecutorManager.hasActiveCallExecutorForTesting)

        realExecutorManager.handleCallUpdate(call(TdApi.CallStateDiscarded()))
        assertTrue(releasedLatch.await(3, TimeUnit.SECONDS))
        workerThread.join(3000)

        assertFalse(workerThread.isAlive)
        assertEquals(1, realExecutorTransport.stops)
        assertEquals(1, realExecutorTransport.releases)
        assertFalse(realExecutorManager.hasActiveCallTransportForTesting)
        assertFalse(realExecutorManager.hasActiveCallExecutorForTesting)
    }

    @Test fun onTrimMemoryPreservesOngoingCallAndReleasesIdleCallTransport() {
        manager.handleCallUpdate(call(ready()))
        dispatcher.scheduler.runCurrent()
        assertTrue(manager.hasActiveCallTransportForTesting)

        manager.onTrimMemory(MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL)
        dispatcher.scheduler.runCurrent()
        assertTrue(manager.hasActiveCallTransportForTesting)
        assertEquals(0, transport.releases)

        // Simulate an idle transport remaining after call is no longer ongoing.
        val activeCallField = TelegramManager::class.java.getDeclaredField("_activeCall").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (activeCallField.get(manager) as MutableStateFlow<ActiveCall?>).value = null

        manager.onTrimMemory(MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL - 1)
        dispatcher.scheduler.runCurrent()
        assertTrue(manager.hasActiveCallTransportForTesting)
        assertEquals(0, transport.releases)

        manager.onTrimMemory(MemoryTrimPolicy.TRIM_HEAVY_CACHE_LEVEL)
        dispatcher.scheduler.runCurrent()
        assertFalse(manager.hasActiveCallTransportForTesting)
        assertEquals(1, transport.releases)
    }

    @Test fun switchAccountSlotReleasesCallTransportAndShutsDownInternalExecutor() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val startedLatch = CountDownLatch(1)
        val releasedLatch = CountDownLatch(1)
        val capturedThread = AtomicReference<Thread?>()
        val switchTransport =
            object : CallTransport {
                var stops = 0
                var releases = 0

                override fun protocol() = transport.protocol()

                override fun start(
                    callId: Int,
                    isOutgoing: Boolean,
                    ready: TdApi.CallStateReady,
                    initiallyMuted: Boolean,
                    onSignaling: (ByteArray) -> Unit,
                    onState: (TransportState) -> Unit,
                ) {
                    capturedThread.set(Thread.currentThread())
                    startedLatch.countDown()
                }

                override fun receiveSignaling(
                    callId: Int,
                    data: ByteArray,
                ) = Unit

                override fun setMuted(
                    callId: Int,
                    muted: Boolean,
                ) = Unit

                override fun stop(callId: Int) {
                    stops++
                }

                override fun release() {
                    releases++
                    releasedLatch.countDown()
                }
            }
        val switchManager =
            TelegramManager(
                context,
                transportFactory = { switchTransport },
                audioFactory = { audio },
                callTaskDispatcher = null,
                tonePlayerFactory = { tonePlayer },
                protocolProvider = { transport.protocol() },
            )
        switchManager.setTdClientForTesting(client)

        switchManager.handleCallUpdate(call(ready()))
        assertTrue(startedLatch.await(3, TimeUnit.SECONDS))
        val workerThread = capturedThread.get()!!

        var switched = false
        switchManager.switchAccountSlot(2) { ok, _ -> switched = ok }
        assertTrue(switched)
        assertTrue(releasedLatch.await(3, TimeUnit.SECONDS))
        workerThread.join(3000)

        assertFalse(workerThread.isAlive)
        assertEquals(1, switchTransport.stops)
        assertEquals(1, switchTransport.releases)
        assertFalse(switchManager.hasActiveCallTransportForTesting)
        assertFalse(switchManager.hasActiveCallExecutorForTesting)
        AccountSlots.setActiveSlot(context, 1)
    }
}
