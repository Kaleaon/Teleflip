package com.teleflip.app.ui

import android.app.Application
import android.net.Uri
import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.notifications.NotificationToneCatalog
import com.teleflip.app.notifications.NotificationToneOption
import com.teleflip.app.notifications.NotificationTonePreviewPlayer
import com.teleflip.app.notifications.TonePreviewHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class NotificationTonePickerDialogTest {
    private lateinit var context: Application
    private val playedUris = mutableListOf<String>()
    private var stopCount = 0
    private var activePlaying = false

    private fun createTestPreviewPlayer(): NotificationTonePreviewPlayer =
        NotificationTonePreviewPlayer(
            context = context,
            handleFactory = { _, uri: Uri ->
                object : TonePreviewHandle {
                    override fun play() {
                        playedUris.add(uri.toString())
                        activePlaying = true
                    }

                    override fun stop() {
                        if (activePlaying) {
                            activePlaying = false
                            stopCount++
                        }
                    }
                }
            },
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        playedUris.clear()
        stopCount = 0
        activePlaying = false
        NotificationToneCatalog.testTonesProvider = {
            listOf(
                NotificationToneOption("Default", null, isSilent = false),
                NotificationToneOption("Silent", null, isSilent = true),
                NotificationToneOption("Chime (Device)", "content://media/external/audio/media/101"),
                NotificationToneOption("Crystal Drop", "content://media/external/audio/media/102"),
            )
        }
    }

    @After
    fun tearDown() {
        NotificationToneCatalog.testTonesProvider = null
    }

    @Test
    fun testLoadsDeviceTonesShowsSoftkeysAndPreviewsThenStopsOnFocusMoveAndDismiss() {
        var selectedTone: NotificationToneOption? = null
        val dispatcher = UnconfinedTestDispatcher()
        val dialog =
            NotificationTonePickerDialog(
                context = context,
                title = "🔔 Sound: Groups",
                currentSoundUri = "content://media/external/audio/media/101",
                isCurrentlySilent = false,
                ioDispatcher = dispatcher,
                mainDispatcher = dispatcher,
                previewPlayer = createTestPreviewPlayer(),
                onToneSelected = { selectedTone = it },
            )
        dialog.show()

        assertEquals("Select", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Preview", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_notification_tones)
        assertNotNull(rv)
        rv.measure(320, 480)
        rv.layout(0, 0, 320, 480)
        ShadowLooper.idleMainLooper()
        assertEquals(4, rv.adapter?.itemCount)

        // Trigger Preview (center softkey) on focused tone (Chime (Device))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Preview should start playing", activePlaying)
        assertEquals(listOf("content://media/external/audio/media/101"), playedUris)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_tone_preview_strip).visibility)

        // Moving focus to another row stops preview immediately
        val nextRow = rv.findViewHolderForAdapterPosition(3)?.itemView
        assertNotNull(nextRow)
        nextRow!!.requestFocus()
        assertFalse("Moving focus must stop audio preview immediately", activePlaying)
        assertEquals(1, stopCount)

        // Preview the newly focused row then dismiss via Back -> stops preview and does not select
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(activePlaying)
        assertEquals("content://media/external/audio/media/102", playedUris.last())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertFalse(dialog.isShowing)
        assertFalse("Closing dialog must stop audio preview", activePlaying)
        assertNull(selectedTone)
    }

    @Test
    fun testSelectSoftkeyConfirmsFocusedToneAndStopsPreview() {
        var selectedTone: NotificationToneOption? = null
        val dispatcher = UnconfinedTestDispatcher()
        val dialog =
            NotificationTonePickerDialog(
                context = context,
                currentSoundUri = null,
                isCurrentlySilent = false,
                ioDispatcher = dispatcher,
                mainDispatcher = dispatcher,
                previewPlayer = createTestPreviewPlayer(),
                onToneSelected = { selectedTone = it },
            )
        dialog.show()
        ShadowLooper.idleMainLooper()

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_notification_tones)
        rv.measure(320, 480)
        rv.layout(0, 0, 320, 480)
        rv.findViewHolderForAdapterPosition(2)?.itemView?.requestFocus()

        // Preview then press Left Softkey (Select)
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(activePlaying)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertFalse(dialog.isShowing)
        assertFalse(activePlaying)
        assertEquals("Chime (Device)", selectedTone?.title)
        assertEquals("content://media/external/audio/media/101", selectedTone?.uri)
    }
}
