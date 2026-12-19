package com.teleflip.app.ui

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.mcp.control.McpControl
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
}
