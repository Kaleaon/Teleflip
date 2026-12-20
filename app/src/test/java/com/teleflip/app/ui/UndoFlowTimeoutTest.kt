package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.ManagerSettingsFlow
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 29], application = Application::class)
class UndoFlowTimeoutTest {
    private fun createHost(): UndoHost =
        object : UndoHost {
            override fun currentScreen(): Screen = Screen.CHAT_LIST

            override fun activeDialogCount(): Int = 0

            override fun showToast(msg: String) {}

            override fun refreshVisibleChats() {}

            override fun refreshVisibleFolders() {}

            override fun refreshVisibleConversationMessages(chatId: Long) {}
        }

    @Test
    fun manualModeReturnsNullTimeoutAndExposesLeftConfirmSoftkey() {
        val activityController = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = activityController.get()
        val root = FrameLayout(activity)
        val banner = LayoutInflater.from(activity).inflate(R.layout.view_undo_banner, root, false)
        root.addView(banner)
        activity.setContentView(root)

        assertTrue("layout_undo_banner must be focusable", banner.isFocusable)
        assertTrue("layout_undo_banner must be clickable", banner.isClickable)

        val tm = mock(TelegramManager::class.java)
        `when`(tm.undoTimeoutSeconds).thenReturn(0)

        val tvLeft = TextView(activity)
        val tvCenter = TextView(activity)
        val tvRight = TextView(activity)
        val softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)
        softkeyManager.update(left = "Menu", center = "Open", right = "Back")

        val undoFlow =
            UndoFlow(
                activity = activity,
                telegramManager = tm,
                softkeyManager = { softkeyManager },
                scope = { activity.lifecycleScope },
                host = createHost(),
                views =
                    UndoViews(
                        rvChats = { null },
                        rvMessages = { null },
                        etComposeInput = { null },
                        mainContainer = { root },
                    ),
            )
        undoFlow.startCollecting()
        activityController.start().resume()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(undoFlow.resolveEffectiveUndoTimeoutSeconds())

        undoFlow.controller.schedule(
            PendingUndoAction.ClearHistory(
                chatId = 123L,
                chatTitle = "Alice",
                revoke = false,
            ),
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, banner.visibility)
        assertEquals("Confirm", tvLeft.text.toString())
        assertEquals("Undo", tvRight.text.toString())
        assertEquals("LSK: Confirm | RSK: Undo", banner.findViewById<TextView>(R.id.tv_undo_banner_action).text.toString())
        verify(tm, never()).deleteChatHistory(123L, false, false)

        tvLeft.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        verify(tm, times(1)).deleteChatHistory(123L, false, false)
        assertFalse(undoFlow.controller.hasPendingAction())
        assertEquals(View.GONE, banner.visibility)
        assertEquals("Menu", tvLeft.text.toString())
        assertEquals("Back", tvRight.text.toString())

        activityController.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    @Config(sdk = [26])
    fun api26UsesConfiguredTimeoutWithoutAccessibilityRecommendedTimeout() {
        val activityController = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = activityController.get()
        val tm = mock(TelegramManager::class.java)
        `when`(tm.undoTimeoutSeconds).thenReturn(60)

        val undoFlow =
            UndoFlow(
                activity = activity,
                telegramManager = tm,
                softkeyManager = { mock(SoftkeyManager::class.java) },
                scope = { activity.lifecycleScope },
                host = createHost(),
                views =
                    UndoViews(
                        rvChats = { null },
                        rvMessages = { null },
                        etComposeInput = { null },
                        mainContainer = { FrameLayout(activity) },
                    ),
            )

        assertEquals(60, undoFlow.resolveEffectiveUndoTimeoutSeconds())

        activityController.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    @Config(sdk = [29])
    fun api29UsesLargerOfConfiguredAndRecommendedAccessibilityTimeout() {
        val activityController = Robolectric.buildActivity(AppCompatActivity::class.java).create()
        val activity = activityController.get()
        val am = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(am).setEnabled(true)

        val tm = mock(TelegramManager::class.java)
        `when`(tm.undoTimeoutSeconds).thenReturn(5)

        val undoFlow =
            UndoFlow(
                activity = activity,
                telegramManager = tm,
                softkeyManager = { mock(SoftkeyManager::class.java) },
                scope = { activity.lifecycleScope },
                host = createHost(),
                views =
                    UndoViews(
                        rvChats = { null },
                        rvMessages = { null },
                        etComposeInput = { null },
                        mainContainer = { FrameLayout(activity) },
                    ),
            )

        val resolved = undoFlow.resolveEffectiveUndoTimeoutSeconds()
        assertTrue("Resolved timeout must be at least configured 5s, got $resolved", (resolved ?: 0) >= 5)

        `when`(tm.undoTimeoutSeconds).thenReturn(60)
        val resolvedLong = undoFlow.resolveEffectiveUndoTimeoutSeconds()
        assertTrue("Resolved timeout must be at least configured 60s, got $resolvedLong", (resolvedLong ?: 0) >= 60)

        activityController.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    @Config(sdk = [26], qualifiers = "w320dp-h533dp-hdpi")
    fun settingsUndoTimeoutPickerPersistsSixtySecondsAndManualMode() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PasscodeManager.disablePasscode(context)
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            .edit()
            .putInt(ManagerSettingsFlow.KEY_UNDO_TIMEOUT_SECONDS, 999)
            .commit()

        val activityController = Robolectric.buildActivity(MainActivity::class.java, Intent(context, MainActivity::class.java)).setup().visible()
        val activity = activityController.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0, 0))
        shadowOf(Looper.getMainLooper()).idle()
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4, 0))
        shadowOf(Looper.getMainLooper()).idle()

        val btnUndoTimeout = activity.findViewById<Button>(R.id.btn_undo_timeout)
        assertNotNull(btnUndoTimeout)
        assertEquals(5, activity.telegramManager.undoTimeoutSeconds)
        assertTrue(btnUndoTimeout.text.toString().contains("5s (Default)"))

        assertTrue(btnUndoTimeout.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        btnUndoTimeout.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog60 = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog60)
        dialog60!!.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(60, activity.telegramManager.undoTimeoutSeconds)
        assertTrue(btnUndoTimeout.text.toString().contains("60s"))

        btnUndoTimeout.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialogManual = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialogManual)
        dialogManual!!.onKeyDown(KeyEvent.KEYCODE_5, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(0, activity.telegramManager.undoTimeoutSeconds)
        assertTrue(btnUndoTimeout.text.toString().contains("Manual"))

        activityController.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        TelegramManager.resetInstanceForTesting()
    }
}
