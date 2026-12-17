package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.CallAudioRouteType
import com.teleflip.app.model.CallState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class InCallAudioRoutePickerTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity

    private fun mockDevice(
        id: Int,
        type: Int,
        name: String,
    ): AudioDeviceInfo =
        mock(AudioDeviceInfo::class.java).apply {
            `when`(this.id).thenReturn(id)
            `when`(this.type).thenReturn(type)
            `when`(this.productName).thenReturn(name)
        }

    @Before
    fun setUp() {
        resetTelegramManagerSingleton()
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()
        val audioManager = app.getSystemService(AudioManager::class.java)
        val earpiece = mockDevice(1, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, "Phone")
        val speaker = mockDevice(2, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Speaker")
        val bt = mockDevice(11, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Pixel Buds")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            shadowOf(audioManager).setAvailableCommunicationDevices(listOf(earpiece, speaker, bt))
        } else {
            shadowOf(audioManager).setOutputDevices(listOf(earpiece, speaker, bt))
        }
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        setActiveCall(null)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
    }

    @After
    fun tearDown() {
        ShadowDialog.getLatestDialog()?.dismiss()
        setActiveCall(null)
        controller.pause().stop().destroy()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        resetTelegramManagerSingleton()
    }

    private fun resetTelegramManagerSingleton() {
        val field = TelegramManager::class.java.getDeclaredField("instance")
        field.isAccessible = true
        field.set(null, null)
    }

    @Test
    fun twoRoutesTogglesSpeakerDirectlyWithoutOpeningPicker() {
        val call =
            ActiveCall(
                callId = 201,
                userId = 301L,
                userName = "Alice",
                isOutgoing = true,
                state = CallState.READY,
                audioRoute = CallAudioRoute.EARPIECE,
                availableAudioRoutes = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
            )
        setActiveCall(call)
        showInCallScreen(call)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnSpeaker = activity.findViewById<Button>(R.id.btn_call_speaker)
        val tvIndicator = activity.findViewById<TextView>(R.id.tv_call_speaker_indicator)
        assertEquals("Speaker", btnSpeaker.text.toString())
        assertEquals("🔈 Earpiece", tvIndicator.text.toString())

        btnSpeaker.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertNull("Picker dialog must not open when only 2 routes exist", ShadowDialog.getLatestDialog())
        assertEquals("Earpiece", btnSpeaker.text.toString())
        assertEquals("🔊 Speaker", tvIndicator.text.toString())
    }

    @Test
    fun threeOrMoreRoutesOpensOptionsMenuDialogAndSelectsWithNumberKeys() {
        val btRoute = CallAudioRoute(id = "bt_11", type = CallAudioRouteType.BLUETOOTH, label = "Pixel Buds", deviceId = 11)
        val routes = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER, btRoute)
        val call =
            ActiveCall(
                callId = 202,
                userId = 302L,
                userName = "Bob",
                isOutgoing = true,
                state = CallState.READY,
                isSpeakerOn = false,
                audioRoute = btRoute,
                availableAudioRoutes = routes,
            )
        setActiveCall(call)
        showInCallScreen(call)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnSpeaker = activity.findViewById<Button>(R.id.btn_call_speaker)
        val tvIndicator = activity.findViewById<TextView>(R.id.tv_call_speaker_indicator)
        assertEquals("Audio", btnSpeaker.text.toString())
        assertEquals("🎧 Pixel Buds", tvIndicator.text.toString())

        btnSpeaker.requestFocus()
        btnSpeaker.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("OptionsMenuDialog should open when Bluetooth route is available", dialog)
        assertTrue(dialog!!.isShowing)

        // Press '2' to select Speaker (1=Earpiece, 2=Speaker, 3=Pixel Buds)
        dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(dialog.isShowing)
        assertEquals(CallAudioRoute.SPEAKER, activity.telegramManager.activeCall.value?.audioRoute)
        assertTrue(activity.telegramManager.activeCall.value?.isSpeakerOn ?: false)
        assertEquals("🔊 Speaker", tvIndicator.text.toString())
        assertTrue("Focus should return to btn_call_speaker after route selection", btnSpeaker.isFocused)
    }

    @Test
    @Config(sdk = [33])
    fun deniedBluetoothConnectPermissionDoesNotBlockCallSetup() {
        shadowOf(activity.application).denyPermissions(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
        val inCallScreen = getInCallScreen()
        var started = false
        inCallScreen.withCallMicrophone { started = true }
        assertFalse("Call should wait for RECORD_AUDIO before starting", started)

        val requested = shadowOf(activity).lastRequestedPermission
        assertNotNull("Permissions should have been requested", requested)
        assertEquals(getCallAudioRequestCode(), requested.requestCode)
        assertEquals(
            listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT),
            requested.requestedPermissions.toList(),
        )

        var permissionResultStarted = false
        val flow =
            PermissionResultFlow(
                activity = activity,
                codes = PermissionResultCodes(requested.requestCode, 2, 3, 4, 5, 6, 7),
                state = PermissionResultState({ activity.telegramManager }, { null }, { com.teleflip.app.Screen.IN_CALL }),
                actions =
                    PermissionResultActions(
                        takePendingCallPermission = { { permissionResultStarted = true } },
                        showToast = { _, _ -> },
                        startVoiceRecording = {},
                        startVideoNote = {},
                        sendLocation = {},
                        showLoginScreen = {},
                    ),
            )
        flow.onRequestPermissionsResult(
            requestCode = requested.requestCode,
            grantResults = intArrayOf(PackageManager.PERMISSION_GRANTED, PackageManager.PERMISSION_DENIED),
            permissions = arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT),
        )
        assertTrue("Call must proceed when RECORD_AUDIO is granted even if BLUETOOTH_CONNECT is denied", permissionResultStarted)
    }

    @Test
    @Config(sdk = [33])
    fun grantedMicWithDeniedBluetoothProceedsImmediatelyAndRequestsBluetooth() {
        shadowOf(activity.application).grantPermissions(Manifest.permission.RECORD_AUDIO)
        shadowOf(activity.application).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        val inCallScreen = getInCallScreen()
        var started = false

        inCallScreen.withCallMicrophone { started = true }

        assertTrue("Call must not block when RECORD_AUDIO is granted and BLUETOOTH_CONNECT is denied", started)
        val requested = shadowOf(activity).lastRequestedPermission
        assertNotNull("BLUETOOTH_CONNECT should be requested on API 31+", requested)
        assertEquals(listOf(Manifest.permission.BLUETOOTH_CONNECT), requested.requestedPermissions.toList())
    }

    private fun setActiveCall(call: ActiveCall?) {
        val field = TelegramManager::class.java.getDeclaredField("_activeCall")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val flow = field.get(activity.telegramManager) as MutableStateFlow<ActiveCall?>
        flow.value = call
    }

    private fun showInCallScreen(call: ActiveCall) {
        val method = MainActivity::class.java.getDeclaredMethod("showInCallScreen", ActiveCall::class.java)
        method.isAccessible = true
        method.invoke(activity, call)
    }

    private fun getInCallScreen(): InCallScreen {
        val field = MainActivity::class.java.getDeclaredField("inCallScreen\$delegate")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val lazy = field.get(activity) as Lazy<InCallScreen>
        return lazy.value
    }

    private fun getCallAudioRequestCode(): Int {
        val field = MainActivity::class.java.getDeclaredField("REQ_CALL_AUDIO_PERM")
        field.isAccessible = true
        return field.getInt(null)
    }
}
