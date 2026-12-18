package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.media.QrCodeScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
class QrScannerDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    private fun down(keyCode: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0)

    private fun <T> anyArg(fallback: T): T {
        any<T>()
        return fallback
    }

    @Test
    fun leftSoftkeyStopsScannerAndOpensManualPaste() {
        var pasteCalled = false
        val mockScanner = mock(QrCodeScanner::class.java)
        val dialog =
            QrScannerDialog(
                context = context,
                onQrDecoded = {},
                onPasteLink = { pasteCalled = true },
                onCameraUnavailable = {},
            )
        dialog.scanner = mockScanner
        dialog.show()

        dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_SOFT_LEFT))

        assertTrue(pasteCalled)
        assertFalse(dialog.isShowing)
        verify(mockScanner, atLeastOnce()).stopScanning()
    }

    @Test
    fun rightSoftkeyStopsScannerAndDismisses() {
        var pasteCalled = false
        val mockScanner = mock(QrCodeScanner::class.java)
        val dialog =
            QrScannerDialog(
                context = context,
                onQrDecoded = {},
                onPasteLink = { pasteCalled = true },
                onCameraUnavailable = {},
            )
        dialog.scanner = mockScanner
        dialog.show()

        dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_SOFT_RIGHT))

        assertFalse(pasteCalled)
        assertFalse(dialog.isShowing)
        verify(mockScanner, atLeastOnce()).stopScanning()
    }

    @Test
    fun cameraUnavailableFallsBackToManualEntry() {
        var unavailableCalled = false
        val mockScanner = mock(QrCodeScanner::class.java)
        val mockHolder = mock(SurfaceHolder::class.java)
        `when`(
            mockScanner.startScanning(
                anyArg(mockHolder),
                anyArg({ _: String -> }),
                anyArg({ _: String -> }),
            ),
        ).thenReturn(false)

        val dialog =
            QrScannerDialog(
                context = context,
                onQrDecoded = {},
                onPasteLink = {},
                onCameraUnavailable = { unavailableCalled = true },
            )
        dialog.scanner = mockScanner
        dialog.show()
        dialog.surfaceHolder = mockHolder

        val startMethod = QrScannerDialog::class.java.getDeclaredMethod("startCameraScanning")
        startMethod.isAccessible = true
        startMethod.invoke(dialog)

        assertTrue(unavailableCalled)
        assertFalse(dialog.isShowing)
        verify(mockScanner, atLeastOnce()).stopScanning()
    }

    @Test
    fun validDecodeStopsScannerAndDeliversLinkOnce() {
        val decodedLinks = mutableListOf<String>()
        var capturedOnDecoded: ((String) -> Unit)? = null
        val mockScanner = mock(QrCodeScanner::class.java)
        val mockHolder = mock(SurfaceHolder::class.java)
        `when`(
            mockScanner.startScanning(
                anyArg(mockHolder),
                anyArg({ _: String -> }),
                anyArg({ _: String -> }),
            ),
        ).thenAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            capturedOnDecoded = inv.arguments[1] as (String) -> Unit
            true
        }

        val dialog =
            QrScannerDialog(
                context = context,
                onQrDecoded = { decodedLinks.add(it) },
                onPasteLink = {},
                onCameraUnavailable = {},
            )
        dialog.scanner = mockScanner
        dialog.show()
        dialog.surfaceHolder = mockHolder

        val startMethod = QrScannerDialog::class.java.getDeclaredMethod("startCameraScanning")
        startMethod.isAccessible = true
        startMethod.invoke(dialog)

        capturedOnDecoded?.invoke("tg://login?token=abc123")
        capturedOnDecoded?.invoke("tg://login?token=abc123")

        assertEquals(listOf("tg://login?token=abc123"), decodedLinks)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun invalidQrShowsErrorStatusAndCenterKeyRetries() {
        var capturedOnInvalid: ((String) -> Unit)? = null
        val mockScanner = mock(QrCodeScanner::class.java)
        val mockHolder = mock(SurfaceHolder::class.java)
        var startCount = 0
        `when`(mockScanner.isScanning()).thenReturn(false)
        `when`(
            mockScanner.startScanning(
                anyArg(mockHolder),
                anyArg({ _: String -> }),
                anyArg({ _: String -> }),
            ),
        ).thenAnswer { inv ->
            startCount++
            @Suppress("UNCHECKED_CAST")
            capturedOnInvalid = inv.arguments[2] as (String) -> Unit
            true
        }

        val dialog =
            QrScannerDialog(
                context = context,
                onQrDecoded = {},
                onPasteLink = {},
                onCameraUnavailable = {},
            )
        dialog.scanner = mockScanner
        dialog.show()
        dialog.surfaceHolder = mockHolder

        val startMethod = QrScannerDialog::class.java.getDeclaredMethod("startCameraScanning")
        startMethod.isAccessible = true
        startMethod.invoke(dialog)

        capturedOnInvalid?.invoke("https://example.com")
        val statusTv = dialog.findViewById<TextView>(R.id.tv_qr_scanner_status)
        assertEquals(QrScannerDialog.INVALID_QR_STATUS_TEXT, statusTv.text.toString())
        assertTrue(dialog.isShowing)

        // Pressing Center ("Retry") restarts scanning
        dialog.dispatchKeyEvent(down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(2, startCount)
        assertEquals(QrScannerDialog.DEFAULT_STATUS_TEXT, statusTv.text.toString())
    }
}
