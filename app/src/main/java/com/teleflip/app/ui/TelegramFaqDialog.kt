// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy

/**
 * In-app, offline, D-pad navigable Telegram FAQ dialog.
 * - D-Pad Up/Down scrolls the current category's questions and answers.
 * - D-Pad Left/Right, * / #, or LSK/Center switches categories.
 * - Number keys 1..N jump directly to a category.
 * - RSK, Back, or Close button dismisses the dialog.
 */
class TelegramFaqDialog(
    context: Context,
) : BaseDialog(context) {
    internal var currentCategoryIndex: Int = 0
        private set

    private var tvCategory: TextView? = null
    private var tvContent: TextView? = null
    private var scrollView: ScrollView? = null

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_telegram_faq)

        tvCategory = findViewById(R.id.tv_faq_category)
        tvContent = findViewById(R.id.tv_faq_content)
        scrollView = findViewById(R.id.scroll_faq)
        val btnClose = findViewById<Button>(R.id.btn_close_faq)

        btnClose?.setOnClickListener {
            dismiss()
        }
        btnClose?.setOnFocusChangeListener { _, hasFocus ->
            updateSoftkeysForFocus(closeFocused = hasFocus)
        }

        scrollView?.let {
            registerDpadScroll(
                scrollView = it,
                requestInitialFocus = true,
                entryFocusView = { btnClose },
            )
        }

        updateSoftkeysForFocus(closeFocused = false)
        renderCategory()
    }

    private fun updateSoftkeysForFocus(closeFocused: Boolean) {
        if (closeFocused) {
            setupSoftkeys(
                left = "Prev",
                center = "Close",
                right = "Close",
                onLeft = { stepCategory(-1) },
                onCenter = { dismiss() },
                onRight = { dismiss() },
            )
        } else {
            setupSoftkeys(
                left = "Prev",
                center = "Next",
                right = "Close",
                onLeft = { stepCategory(-1) },
                onCenter = { stepCategory(1) },
                onRight = { dismiss() },
            )
        }
    }

    private fun stepCategory(delta: Int) {
        val total = TelegramFaqContent.CATEGORIES.size
        if (total == 0) return
        currentCategoryIndex = (currentCategoryIndex + delta + total) % total
        renderCategory()
    }

    private fun selectCategory(index: Int) {
        if (index !in TelegramFaqContent.CATEGORIES.indices) return
        currentCategoryIndex = index
        renderCategory()
    }

    private fun renderCategory() {
        val categories = TelegramFaqContent.CATEGORIES
        if (categories.isEmpty()) return
        val category = categories[currentCategoryIndex]
        tvCategory?.text = "${currentCategoryIndex + 1}/${categories.size} • ${category.title}"
        tvContent?.text = TelegramFaqContent.formatCategoryText(category)
        resetDpadScroll()
        scrollView?.requestFocus()
        updateSoftkeysForFocus(closeFocused = false)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.repeatCount == 0) {
            val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
            when {
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_STAR) -> {
                    stepCategory(-1)
                    return true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_POUND) -> {
                    stepCategory(1)
                    return true
                }
                shortcutsEnabled && keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                    val index = keyCode - KeyEvent.KEYCODE_1
                    if (index in TelegramFaqContent.CATEGORIES.indices) {
                        selectCategory(index)
                        return true
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onBackPressed() {
        dismiss()
    }
}
