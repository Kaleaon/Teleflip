package com.teleflip.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.view.KeyEvent
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.SecretChatKeyFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class EncryptionKeyDialogTest {
    private val sampleKeyHash =
        byteArrayOf(
            0xA4.toByte(),
            0xF2.toByte(),
            0x9C.toByte(),
            0x18.toByte(),
            0x7E.toByte(),
            0x03.toByte(),
            0xB6.toByte(),
            0x51.toByte(),
            0x3D.toByte(),
            0x80.toByte(),
            0xF1.toByte(),
            0x2A.toByte(),
            0x6C.toByte(),
            0x49.toByte(),
            0xE7.toByte(),
            0xB5.toByte(),
            0x91.toByte(),
            0x0E.toByte(),
            0x4B.toByte(),
            0x77.toByte(),
            0xD2.toByte(),
            0xA6.toByte(),
            0x58.toByte(),
            0xC3.toByte(),
            0x0F.toByte(),
            0x64.toByte(),
            0x82.toByte(),
            0xDE.toByte(),
            0x1A.toByte(),
            0x9B.toByte(),
            0xC4.toByte(),
            0x30.toByte(),
        )

    private fun createActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        val activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        return activity
    }

    @Test
    fun dialogRendersIdenticonFingerprintGuidanceAndSoftkeys() {
        val activity = createActivity()
        val dialog = EncryptionKeyDialog(activity, "Alice", sampleKeyHash)
        dialog.show()

        assertTrue(dialog.isShowing)
        assertEquals("🔒 Encryption Key", dialog.findViewById<TextView>(R.id.tv_encryption_key_title).text.toString())
        assertEquals("Secret Chat with Alice", dialog.findViewById<TextView>(R.id.tv_encryption_key_subtitle).text.toString())
        assertEquals(
            SecretChatKeyFormatter.formatHexFingerprint(sampleKeyHash),
            dialog.findViewById<TextView>(R.id.tv_encryption_key_fingerprint).text.toString(),
        )
        assertTrue(
            dialog.findViewById<TextView>(R.id.tv_encryption_key_guidance).text.toString()
                .contains("Compare this image and key with Alice"),
        )

        val identicon = dialog.findViewById<ImageView>(R.id.iv_encryption_key_identicon)
        val bitmapDrawable = identicon.drawable as? BitmapDrawable
        assertNotNull(bitmapDrawable)
        assertEquals(192, bitmapDrawable!!.bitmap.width)
        assertEquals(192, bitmapDrawable.bitmap.height)

        assertEquals("Copy", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Done", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Back", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        dialog.dismiss()
    }

    @Test
    fun leftSoftkeyCopiesFingerprintAndCenterRightDismissDialog() {
        val activity = createActivity()
        var copiedNotified = false
        val dialog = EncryptionKeyDialog(activity, "Alice", sampleKeyHash, onCopied = { copiedNotified = true })
        dialog.show()

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals(SecretChatKeyFormatter.formatHexFingerprint(sampleKeyHash), copied)
        assertTrue(copiedNotified)
        assertTrue(dialog.isShowing)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(dialog.isShowing)

        val dialog2 = EncryptionKeyDialog(activity, "Alice", sampleKeyHash)
        dialog2.show()
        assertTrue(dialog2.isShowing)
        dialog2.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertFalse(dialog2.isShowing)
    }
}
