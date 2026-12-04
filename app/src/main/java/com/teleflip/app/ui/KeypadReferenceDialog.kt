// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R

/*
 * In-app keypad reference dialog (standards gap list A11Y-02,
 * Dec 4 2026): the README keypad table, reachable from the phone
 * via the Settings "⌨️ Keypad" button. Read-only: the ScrollView
 * takes focus so D-pad scrolls the text, RSK or Back closes.
 * The content comes from the pure KeypadReference object so the
 * dialog can never drift from the documented map.
 */
class KeypadReferenceDialog(
    context: Context,
) : BaseDialog(context) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_keypad_reference)
        setupSoftkeys(
            left = "",
            center = "",
            right = "Close",
            onLeft = null,
            onCenter = null,
            onRight = { dismiss() },
        )

        val tvRef = findViewById<TextView>(R.id.tv_keypad_ref)
        val btnClose = findViewById<Button>(R.id.btn_close_keypad)
        val scrollRef = findViewById<ScrollView>(R.id.scroll_keypad_ref)

        tvRef?.text = KeypadReference.formatAsText()

        btnClose?.setOnClickListener {
            dismiss()
        }

        scrollRef?.requestFocus()
    }

    override fun onBackPressed() {
        dismiss()
    }
}
