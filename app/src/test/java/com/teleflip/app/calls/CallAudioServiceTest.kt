package com.teleflip.app.calls

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowPowerManager
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class CallAudioServiceTest {
    private lateinit var manager: TelegramManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        TelegramManager.resetInstanceForTesting()
        manager =
            TelegramManager(
                context,
                audioFactory = { mock(CallAudioSession::class.java) },
                tonePlayerFactory = { mock(CallTonePlayer::class.java) },
            )
        TelegramManager.setInstanceForTesting(manager)
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
        ShadowLooper.idleMainLooper()
    }

    private fun setActiveCall(call: ActiveCall?) {
        val field = TelegramManager::class.java.getDeclaredField("_activeCall").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(manager) as MutableStateFlow<ActiveCall?>).value = call
    }

    @Test
    fun onCreateAcquiresBoundedNonRefCountedWakeLockAndOnDestroyReleasesIt() {
        val controller = Robolectric.buildService(CallAudioService::class.java).create()
        val wakeLock = ShadowPowerManager.getLatestWakeLock()
        assertNotNull(wakeLock)
        assertTrue(wakeLock!!.isHeld)
        assertFalse(shadowOf(wakeLock).isReferenceCounted)

        controller.destroy()
        assertFalse(wakeLock.isHeld)
    }

    @Test
    fun wakeLockRefreshesWhileCallIsOngoingAndReleasesWhenCallEnds() {
        setActiveCall(
            ActiveCall(
                callId = 7,
                userId = 10L,
                userName = "Alice",
                isOutgoing = true,
                state = CallState.READY,
                durationSec = 5,
            ),
        )
        val controller = Robolectric.buildService(CallAudioService::class.java).create()
        val wakeLock = ShadowPowerManager.getLatestWakeLock()!!
        assertTrue(wakeLock.isHeld)

        // Advance past the initial 10-minute timeout across two 8-minute refresh intervals while call is ongoing.
        ShadowLooper.idleMainLooper(CallAudioService.WAKE_LOCK_REFRESH_INTERVAL_MS, TimeUnit.MILLISECONDS)
        assertTrue(wakeLock.isHeld)
        ShadowLooper.idleMainLooper(CallAudioService.WAKE_LOCK_REFRESH_INTERVAL_MS, TimeUnit.MILLISECONDS)
        assertTrue(wakeLock.isHeld)

        // Once the call is no longer ongoing, the next refresh tick releases the wake lock.
        setActiveCall(null)
        ShadowLooper.idleMainLooper(CallAudioService.WAKE_LOCK_REFRESH_INTERVAL_MS, TimeUnit.MILLISECONDS)
        assertFalse(wakeLock.isHeld)

        controller.destroy()
        assertFalse(wakeLock.isHeld)
    }
}
