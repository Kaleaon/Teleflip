package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import coil.load
import com.teleflip.app.R
import java.io.File

class GifPreviewDialog(
    context: Context,
    private val title: String,
    private val filePath: String,
    private val onSend: () -> Unit,
) : BaseDialog(context) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_gif_preview)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        val resolvedTitle = title.ifBlank { "GIF" }
        findViewById<TextView>(R.id.tv_gif_preview_title)?.text = resolvedTitle
        findViewById<ImageView>(R.id.iv_gif_preview)?.apply {
            contentDescription = resolvedTitle
            load(File(filePath))
        }

        setupSoftkeys(
            left = "",
            center = "Send",
            right = "Back",
            onLeft = null,
            onCenter = {
                dismiss()
                onSend()
            },
            onRight = { dismiss() },
        )
    }

    override fun onBackPressed() {
        dismiss()
    }
}
