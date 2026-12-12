package com.teleflip.app.ui

import android.app.Application
import android.os.Looper
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.report.AdbReporter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.LooperMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class DiagnosticsDialogTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        AdbReporter.resetForTest()
    }

    @Test
    fun diagnosticsDialog_loadsLogsAsynchronouslyOnIoDispatcher() {
        val ioDispatcher = StandardTestDispatcher()
        var loadCalled = false
        var requestedMaxLines = -1

        val dialog =
            DiagnosticsDialog(
                context = context,
                ioDispatcher = ioDispatcher,
                loadLogs = { maxLines ->
                    loadCalled = true
                    requestedMaxLines = maxLines
                    listOf("line 1", "line 2", "line 3")
                },
            )

        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        assertNotNull(tvLogs)
        assertFalse("Log fetching should be offloaded to the IO dispatcher, not run synchronously", loadCalled)
        assertEquals("Loading logs...", tvLogs!!.text.toString())

        ioDispatcher.scheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Expected log loader to execute on IO dispatcher", loadCalled)
        assertEquals(30, requestedMaxLines)
        assertEquals("line 1\nline 2\nline 3", tvLogs.text.toString())
        dialog.dismiss()
    }

    @Test
    fun diagnosticsDialog_cancelsLogLoadOnDismiss() {
        val ioDispatcher = StandardTestDispatcher()
        var loadCalled = false

        val dialog =
            DiagnosticsDialog(
                context = context,
                ioDispatcher = ioDispatcher,
                loadLogs = {
                    loadCalled = true
                    listOf("should not be rendered")
                },
            )

        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        assertNotNull(tvLogs)

        dialog.dismiss()
        ioDispatcher.scheduler.advanceUntilIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertFalse("Dismissing before IO starts should cancel log loading", loadCalled)
        assertEquals("Loading logs...", tvLogs!!.text.toString())
    }

    @Test
    fun diagnosticsDialog_rendersAdbReporterTailLogs() {
        val logFile = tempFolder.newFile("diag_test.log")
        AdbReporter.setLogFile(logFile)
        AdbReporter.reportInfo("DiagTest", "First diagnostic entry")
        AdbReporter.reportWarning("DiagTest", "Second diagnostic entry")

        val dialog =
            DiagnosticsDialog(
                context = context,
                ioDispatcher = UnconfinedTestDispatcher(),
            )

        dialog.show()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val tvLogs = dialog.findViewById<TextView>(R.id.tv_diag_logs)
        assertNotNull(tvLogs)
        val rendered = tvLogs!!.text.toString()
        assertTrue("Expected first entry in tvLogs, got: $rendered", rendered.contains("First diagnostic entry"))
        assertTrue("Expected second entry in tvLogs, got: $rendered", rendered.contains("Second diagnostic entry"))
        dialog.dismiss()
    }
}
