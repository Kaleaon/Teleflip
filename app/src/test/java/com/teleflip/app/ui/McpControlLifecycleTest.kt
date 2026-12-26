package com.teleflip.app.ui

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.mcp.control.McpControl
import com.teleflip.app.mcp.control.McpControlState
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.io.IOException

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
}
