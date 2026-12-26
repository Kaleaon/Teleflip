package com.teleflip.app.ui

import android.content.Context
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.mcp.control.McpControl
import com.teleflip.app.mcp.control.McpControlState
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class McpControlLifecycleTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        McpControl.resetForTesting()
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        McpControl.initialBackoffMs = 5_000L
        McpControl.socketConnector = { _, _, _ -> throw IOException("offline test") }
    }

    @After
    fun tearDown() {
        McpControl.resetForTesting()
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun mcpControlDialogRemovesHandlerCallbacksOnStopAndRestartsOnStart() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val dialog = McpControlDialog(activity)
        dialog.show()
        assertTrue("Showing dialog should schedule refresh ticker", dialog.hasPendingRefreshForTesting())

        // Simulate onStop() without dismiss() (e.g., Activity backgrounded).
        val onStopMethod = android.app.Dialog::class.java.getDeclaredMethod("onStop")
        onStopMethod.isAccessible = true
        onStopMethod.invoke(dialog)
        assertFalse("onStop() must remove pending Handler callbacks", dialog.hasPendingRefreshForTesting())

        // Simulate onStart() returning to foreground.
        val onStartMethod = android.app.Dialog::class.java.getDeclaredMethod("onStart")
        onStartMethod.isAccessible = true
        onStartMethod.invoke(dialog)
        assertTrue("onStart() must restart refresh ticker when shown", dialog.hasPendingRefreshForTesting())

        dialog.dismiss()
        assertFalse("dismiss() must remove pending Handler callbacks", dialog.hasPendingRefreshForTesting())
    }

    @Test
    fun settingsBindingUnbindDismissesTrackedMcpControlDialog() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val binding = SettingsBinding(View(activity))
        val dialog = McpControlDialog(activity)
        binding.mcpControlDialog = dialog
        dialog.show()
        assertTrue(dialog.isShowing)
        assertTrue(dialog.hasPendingRefreshForTesting())

        binding.unbind()
        assertFalse("SettingsBinding.unbind() must dismiss open McpControlDialog", dialog.isShowing)
        assertFalse("Dismissed dialog must have zero pending Handler callbacks", dialog.hasPendingRefreshForTesting())
        assertNull(binding.mcpControlDialog)
    }

    @Test
    fun mainActivityOnDestroyDisablesMcpControlOnlyWhenFinishing() {
        // Non-finishing destroy (e.g., theme recreation / config change) must keep MCP enabled.
        val recreateController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val recreateActivity = recreateController.get()
        McpControl.enable(recreateActivity)
        assertTrue(McpControl.enabled)

        recreateController.pause().stop().destroy()
        assertFalse(recreateActivity.isFinishing)
        assertTrue("Non-finishing onDestroy() must keep McpControl enabled", McpControl.enabled)

        // Finishing destroy must disable McpControl.
        val finishController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val finishActivity = finishController.get()
        assertTrue(McpControl.enabled)

        finishActivity.finish()
        finishController.pause().stop().destroy()
        assertTrue(finishActivity.isFinishing)
        assertFalse("Finishing onDestroy() must disable McpControl", McpControl.enabled)
    }

    @Test
    fun normalMainActivityLaunchDoesNotInitializeMcpControlResourcesOrRegisterHost() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        assertFalse("Normal launch must leave McpControlState inactive", McpControlState.isActive)
        assertFalse("Normal launch must not register McpControl host", McpControl.hasRegisteredHostForTesting())
        assertFalse("Normal launch must not initialize eventLogCache", McpControl.resources.isEventLogCacheInitialized())
        assertFalse("Normal launch must not initialize closeExecutor", McpControl.resources.isCloseExecutorInitialized())
        assertFalse("Normal launch must not initialize defaultSecureRandom", McpControl.resources.isDefaultSecureRandomInitialized())
        assertFalse("Normal launch must not initialize mainHandler", McpControl.resources.isMainHandlerInitialized())

        activity.finish()
        controller.pause().stop().destroy()

        assertFalse("Finishing normal launch must still not initialize eventLogCache", McpControl.resources.isEventLogCacheInitialized())
        assertFalse("Finishing normal launch must still not initialize closeExecutor", McpControl.resources.isCloseExecutorInitialized())
        assertFalse("Finishing normal launch must still not initialize defaultSecureRandom", McpControl.resources.isDefaultSecureRandomInitialized())
        assertFalse("Finishing normal launch must still not initialize mainHandler", McpControl.resources.isMainHandlerInitialized())
    }

    @Test
    fun enablingMcpRegistersHostAndActivityRecreationReRegistersHostWhileEnabled() {
        val firstController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val firstActivity = firstController.get()
        assertFalse(McpControl.hasRegisteredHostForTesting())

        var hostRegistered = false
        val dialog =
            McpControlDialog(
                context = firstActivity,
                onBeforeEnable = {
                    hostRegistered = true
                    McpControl.registerHost(
                        object : McpControl.Host {
                            override fun screenName(): String = "SETTINGS"

                            override fun navigate(action: String): Boolean = false
                        },
                    )
                },
            )
        dialog.show()
        dialog.findViewById<View>(R.id.btn_mcp_control_toggle).performClick()
        dialog.dismiss()

        assertTrue("Enabling via McpControlDialog must invoke onBeforeEnable", hostRegistered)
        assertTrue(McpControl.enabled)
        assertTrue(McpControlState.isActive)
        assertTrue("Enabling MCP must register a host", McpControl.hasRegisteredHostForTesting())

        // Non-finishing destroy (Activity recreation) keeps MCP enabled.
        firstController.pause().stop().destroy()
        assertTrue(McpControl.enabled)
        assertTrue(McpControlState.isActive)

        // Recreated Activity must automatically re-register its host in onCreate().
        val recreatedController = Robolectric.buildActivity(MainActivity::class.java).setup()
        val recreatedActivity = recreatedController.get()
        assertTrue("Recreated Activity must keep MCP enabled", McpControl.enabled)
        assertTrue("Recreated Activity must re-register McpControl host", McpControl.hasRegisteredHostForTesting())

        // Finishing destroy unregisters host and disables MCP.
        recreatedActivity.finish()
        recreatedController.pause().stop().destroy()
        assertFalse(McpControl.enabled)
        assertFalse(McpControlState.isActive)
        assertFalse("Finishing Activity must unregister McpControl host", McpControl.hasRegisteredHostForTesting())
    }

    @Test
    fun autoRefreshTogglePausesPollingPersistsAcrossStopStartAndExposesSwitchSemantics() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val dialog = McpControlDialog(activity)
        dialog.show()

        val btnCopy = dialog.findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnAutoRefresh = dialog.findViewById<Button>(R.id.btn_mcp_control_auto_refresh)
        val btnClear = dialog.findViewById<Button>(R.id.btn_mcp_control_clear)
        val tvEvents = dialog.findViewById<TextView>(R.id.tv_mcp_control_events)

        assertTrue("Auto-refresh toggle must be focusable", btnAutoRefresh.isFocusable)
        assertEquals(R.id.btn_mcp_control_auto_refresh, btnCopy.nextFocusDownId)
        assertEquals(R.id.btn_mcp_control_toggle, btnAutoRefresh.nextFocusUpId)
        assertEquals(R.id.btn_mcp_control_clear, btnAutoRefresh.nextFocusDownId)
        assertEquals(R.id.btn_mcp_control_auto_refresh, btnClear.nextFocusUpId)

        assertTrue("Dialog should start with auto-refresh polling active", dialog.hasPendingRefreshForTesting())
        assertEquals("Pause auto-refresh", btnAutoRefresh.text.toString())
        assertSwitchSemantics(btnAutoRefresh, expectedChecked = true, expectedState = "On")

        // Pause auto-refresh.
        btnAutoRefresh.performClick()
        assertFalse("Pausing auto-refresh must cancel pending Handler callbacks", dialog.hasPendingRefreshForTesting())
        assertEquals("Resume auto-refresh", btnAutoRefresh.text.toString())
        assertSwitchSemantics(btnAutoRefresh, expectedChecked = false, expectedState = "Off")

        // Log an event while paused and verify onStop/onStart refreshes snapshot once without restarting polling.
        McpControl.log("snapshot while paused")
        val onStopMethod = android.app.Dialog::class.java.getDeclaredMethod("onStop")
        onStopMethod.isAccessible = true
        onStopMethod.invoke(dialog)
        assertFalse(dialog.hasPendingRefreshForTesting())

        val onStartMethod = android.app.Dialog::class.java.getDeclaredMethod("onStart")
        onStartMethod.isAccessible = true
        onStartMethod.invoke(dialog)
        assertFalse("onStart() must not restart polling while auto-refresh is paused", dialog.hasPendingRefreshForTesting())
        assertTrue(
            "onStart() should still refresh the snapshot once while paused",
            tvEvents.text.toString().contains("snapshot while paused"),
        )

        // Resume auto-refresh.
        btnAutoRefresh.performClick()
        assertTrue("Resuming auto-refresh must restart polling", dialog.hasPendingRefreshForTesting())
        assertEquals("Pause auto-refresh", btnAutoRefresh.text.toString())
        assertSwitchSemantics(btnAutoRefresh, expectedChecked = true, expectedState = "On")

        dialog.dismiss()
    }

    @Test
    fun pausedAutoRefreshStillUpdatesViewsOnExplicitButtonClicks() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val dialog = McpControlDialog(activity)
        dialog.show()

        val btnToggle = dialog.findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnCopy = dialog.findViewById<Button>(R.id.btn_mcp_control_copy)
        val btnAutoRefresh = dialog.findViewById<Button>(R.id.btn_mcp_control_auto_refresh)
        val btnClear = dialog.findViewById<Button>(R.id.btn_mcp_control_clear)
        val tvEvents = dialog.findViewById<TextView>(R.id.tv_mcp_control_events)

        btnAutoRefresh.performClick()
        assertFalse(dialog.hasPendingRefreshForTesting())
        assertFalse(btnCopy.isEnabled)

        // Explicit toggle click updates views immediately without restarting polling.
        btnToggle.performClick()
        assertTrue(McpControl.enabled)
        assertEquals("Turn MCP controls OFF", btnToggle.text.toString())
        assertTrue(btnCopy.isEnabled)
        assertFalse("Explicit toggle click must not restart paused polling", dialog.hasPendingRefreshForTesting())

        // Explicit clear click updates event log immediately without restarting polling.
        McpControl.log("event before clear")
        btnClear.performClick()
        assertFalse(
            "Explicit clear click must remove prior events immediately",
            tvEvents.text.toString().contains("event before clear"),
        )
        assertTrue(
            "Explicit clear click must render cleared confirmation immediately",
            tvEvents.text.toString().contains("event log cleared"),
        )
        assertFalse("Explicit clear click must not restart paused polling", dialog.hasPendingRefreshForTesting())

        dialog.dismiss()
    }

    @Test
    fun unchangedRefreshTicksDoNotRewriteViewsOrReapplyToggleSemantics() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val dialog = McpControlDialog(activity)
        dialog.show()

        val tvStatus = dialog.findViewById<TextView>(R.id.tv_mcp_control_status)
        val btnToggle = dialog.findViewById<Button>(R.id.btn_mcp_control_toggle)
        val btnAutoRefresh = dialog.findViewById<Button>(R.id.btn_mcp_control_auto_refresh)
        val tvEvents = dialog.findViewById<TextView>(R.id.tv_mcp_control_events)

        var statusWrites = 0
        var toggleWrites = 0
        var autoRefreshWrites = 0
        var eventsWrites = 0
        tvStatus.addTextChangedListener(countingWatcher { statusWrites++ })
        btnToggle.addTextChangedListener(countingWatcher { toggleWrites++ })
        btnAutoRefresh.addTextChangedListener(countingWatcher { autoRefreshWrites++ })
        tvEvents.addTextChangedListener(countingWatcher { eventsWrites++ })

        // Advance two full refresh intervals with no underlying state change.
        shadowOf(Looper.getMainLooper()).idleFor(4_500L, TimeUnit.MILLISECONDS)
        assertEquals("Unchanged ticks must not rewrite tvStatus", 0, statusWrites)
        assertEquals("Unchanged ticks must not rewrite btnToggle", 0, toggleWrites)
        assertEquals("Unchanged ticks must not rewrite btnAutoRefresh", 0, autoRefreshWrites)
        assertEquals("Unchanged ticks must not rewrite tvEvents", 0, eventsWrites)

        // Now log a new event and advance one interval: only tvEvents should update.
        McpControl.log("tick update event")
        shadowOf(Looper.getMainLooper()).idleFor(2_100L, TimeUnit.MILLISECONDS)
        assertEquals(0, statusWrites)
        assertEquals(0, toggleWrites)
        assertEquals(0, autoRefreshWrites)
        assertEquals(1, eventsWrites)
        assertTrue(tvEvents.text.toString().contains("tick update event"))

        dialog.dismiss()
    }

    private fun assertSwitchSemantics(
        view: View,
        expectedChecked: Boolean,
        expectedState: String,
    ) {
        val nodeInfo = view.createAccessibilityNodeInfo()
        try {
            val compat = AccessibilityNodeInfoCompat.wrap(nodeInfo)
            assertEquals(Switch::class.java.name, compat.className?.toString())
            assertTrue("Switch must be checkable", compat.isCheckable)
            assertEquals(expectedChecked, compat.isChecked)
            assertEquals("Auto-refresh", view.contentDescription?.toString())
            val stateDesc = ViewCompat.getStateDescription(view)?.toString() ?: compat.stateDescription?.toString()
            assertEquals(expectedState, stateDesc)
        } finally {
            @Suppress("DEPRECATION")
            nodeInfo.recycle()
        }
    }

    private fun countingWatcher(onChanged: () -> Unit): TextWatcher =
        object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int,
            ) = Unit

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int,
            ) {
                onChanged()
            }

            override fun afterTextChanged(s: Editable?) = Unit
        }
}
