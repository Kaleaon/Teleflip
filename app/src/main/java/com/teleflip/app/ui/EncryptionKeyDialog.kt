package com.teleflip.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.SecretChatKeyFormatter

/**
 * Full-screen D-pad-friendly dialog displaying a secret chat's visual
 * identicon and grouped hex encryption key fingerprint for out-of-band
 * verification against man-in-the-middle attacks.
 */
class EncryptionKeyDialog(
    context: Context,
    private val contactName: String,
    private val keyHash: ByteArray,
    private val onCopied: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var formattedFingerprint: String = ""

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_encryption_key)

        val displayName = contactName.trim().ifEmpty { "your contact" }
        formattedFingerprint = SecretChatKeyFormatter.formatHexFingerprint(keyHash)

        findViewById<TextView>(R.id.tv_encryption_key_title).setText(R.string.ui_encryptionkeydialog_encryption_key)
        findViewById<TextView>(R.id.tv_encryption_key_subtitle).apply {
            text =
                context.getString(
                    R.string.ui_encryptionkeydialog_secret_chat_with,
                    displayName,
                )
        }
        findViewById<TextView>(R.id.tv_encryption_key_fingerprint).text = formattedFingerprint
        findViewById<TextView>(R.id.tv_encryption_key_guidance).text =
            context.getString(R.string.ui_encryption_key_compare, displayName)

        val identiconView = findViewById<ImageView>(R.id.iv_encryption_key_identicon)
        renderIdenticonBitmap(keyHash)?.let { identiconView.setImageBitmap(it) }

        val scrollView = findViewById<ScrollView>(R.id.scroll_encryption_key_body)
        registerDpadScroll(scrollView, requestInitialFocus = true)

        setupSoftkeys(
            left = "Copy",
            center = "Done",
            right = "Back",
            onLeft = { copyFingerprint() },
            onCenter = { dismiss() },
            onRight = { dismiss() },
        )
    }

    private fun copyFingerprint() {
        if (formattedFingerprint.isEmpty()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Encryption Key", formattedFingerprint))
        if (onCopied != null) {
            onCopied.invoke()
        } else {
            val root = window?.decorView ?: activityDecorView()
            if (root != null) {
                StatusMessageDispatcher.showStatus(root, "Fingerprint copied", isError = false)
            }
        }
    }

    // Unwrap the context chain to the hosting
    // activity's decor view (findMainActivity
    // was referenced but never defined, which
    // broke compileDebugKotlin on main).
    private fun activityDecorView(): View? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) {
                return current.window?.decorView
            }
            current = current.baseContext
        }
        return null
    }

    companion object {
        private const val CELL_PIXEL_SIZE = 16

        fun renderIdenticonBitmap(
            keyHash: ByteArray,
            gridSize: Int = SecretChatKeyFormatter.DEFAULT_GRID_SIZE,
            cellSizePx: Int = CELL_PIXEL_SIZE,
        ): Bitmap? {
            val grid = SecretChatKeyFormatter.buildIdenticonGrid(keyHash, gridSize)
            if (grid.isEmpty() || cellSizePx <= 0) return null
            val dimension = grid.size * cellSizePx
            val bitmap = Bitmap.createBitmap(dimension, dimension, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint().apply { style = Paint.Style.FILL }
            for (row in grid.indices) {
                val top = (row * cellSizePx).toFloat()
                val bottom = top + cellSizePx
                for (col in grid[row].indices) {
                    paint.color = grid[row][col]
                    val left = (col * cellSizePx).toFloat()
                    canvas.drawRect(left, top, left + cellSizePx, bottom, paint)
                }
            }
            return bitmap
        }
    }
}
