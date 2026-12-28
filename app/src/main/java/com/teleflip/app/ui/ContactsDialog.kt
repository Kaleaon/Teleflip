// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.ContactModel

/**
 * Searchable keypad-friendly Contacts dialog built on [BaseDialog].
 * Filters already-loaded [ContactModel] entries in memory without extra
 * TDLib network calls, and keeps Add Contact and My QR Code always reachable.
 */
class ContactsDialog(
    context: Context,
    private val allContacts: List<ContactModel>,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val is24Hour: Boolean = DateFormat.is24HourFormat(context),
    private val onAddContact: () -> Unit,
    private val onMyQrCode: () -> Unit,
    private val onContactSelected: (ContactModel, String) -> Unit,
) : BaseDialog(context) {
    private lateinit var tvTitle: TextView
    private lateinit var tvInputMode: TextView
    internal lateinit var etSearch: EditText
    internal lateinit var btnAddContact: Button
    internal lateinit var btnMyQrCode: Button
    internal lateinit var rvContacts: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: ContactsDialogAdapter

    internal var keypadEngine: KeypadInputEngine? = null
    private var currentQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_contacts)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        bindViews()
        setupKeypadAndSearch()
        setupQuickActions()
        setupSoftkeys(
            left = "Clear",
            center = "Select",
            right = "Back",
            onLeft = { handleClearPress() },
            onCenter = { handleCenterPress() },
            onRight = { dismissCleanly() },
        )

        applyFilter("")
        etSearch.requestFocus()
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tv_contacts_title)
        tvInputMode = findViewById(R.id.tv_contacts_input_mode)
        etSearch = findViewById(R.id.et_contacts_search)
        btnAddContact = findViewById(R.id.btn_contacts_add)
        btnMyQrCode = findViewById(R.id.btn_contacts_my_qr)
        rvContacts = findViewById(R.id.rv_contacts_list)
        tvEmpty = findViewById(R.id.tv_contacts_empty)

        rvContacts.layoutManager = LinearLayoutManager(context)
        rvContacts.itemAnimator = null
        adapter =
            ContactsDialogAdapter(is24Hour = is24Hour) { contact, displayName ->
                commitAllKeypadEngines()
                dismiss()
                onContactSelected(contact, displayName)
            }
        rvContacts.adapter = adapter
    }

    private fun setupKeypadAndSearch() {
        val engine =
            KeypadInputEngine(
                editText = etSearch,
                modeIndicator = tvInputMode,
                timeoutMs = timeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                },
            )
        keypadEngine = engine
        registerKeypadInput(etSearch, engine)

        etSearch.doOnTextChanged { text, _, _, _ ->
            val updated = text?.toString().orEmpty()
            if (updated != currentQuery) {
                currentQuery = updated
                applyFilter(updated)
            }
        }
    }

    private fun setupQuickActions() {
        btnAddContact.setOnClickListener {
            commitAllKeypadEngines()
            dismiss()
            onAddContact()
        }
        btnMyQrCode.setOnClickListener {
            commitAllKeypadEngines()
            dismiss()
            onMyQrCode()
        }
    }

    private fun applyFilter(query: String) {
        val filtered = ContactsFilterPolicy.filter(allContacts, query)
        adapter.submitList(filtered)
        val hasQuery = query.trim().isNotEmpty()
        tvTitle.text = ContactsFilterPolicy.formatHeaderTitle(allContacts.size, filtered.size, hasQuery)
        if (filtered.isEmpty()) {
            tvEmpty.text =
                if (allContacts.isEmpty()) {
                    "No Telegram contacts yet"
                } else {
                    "No matching contacts for \"${query.trim()}\""
                }
            tvEmpty.visibility = View.VISIBLE
            rvContacts.visibility = View.GONE
        } else {
            tvEmpty.visibility = View.GONE
            rvContacts.visibility = View.VISIBLE
        }
    }

    internal fun handleClearPress() {
        keypadEngine?.commitCurrentChar()
        if (etSearch.text?.isNotEmpty() == true) {
            etSearch.setText("")
        }
        etSearch.requestFocus()
    }

    internal fun dismissCleanly() {
        commitAllKeypadEngines()
        dismiss()
    }

    internal fun handleCenterPress(): Boolean {
        val focused = focusedView()
        return when {
            focused == btnAddContact || focused == btnMyQrCode -> {
                focused.performClick()
                true
            }
            focused == etSearch -> {
                keypadEngine?.commitCurrentChar()
                if (adapter.itemCount > 0) {
                    focusContactAt(0)
                    true
                } else {
                    btnAddContact.requestFocus()
                    true
                }
            }
            else -> activateFocusedContact(focused)
        }
    }

    private fun activateFocusedContact(focused: View?): Boolean {
        val vh = focused?.let { rvContacts.findContainingViewHolder(it) }
        val pos = vh?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
        return openContactAt(pos)
    }

    internal fun openContactAt(index: Int): Boolean {
        val contact = adapter.itemAt(index) ?: return false
        val displayName = ContactsFilterPolicy.displayName(contact)
        commitAllKeypadEngines()
        dismiss()
        onContactSelected(contact, displayName)
        return true
    }

    private fun focusContactAt(position: Int) {
        if (position !in 0 until adapter.itemCount) return
        val existing = rvContacts.findViewHolderForAdapterPosition(position)
        rvContacts.scrollToPosition(position)
        if (existing != null) {
            existing.itemView.requestFocus()
        } else {
            rvContacts.post {
                rvContacts.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    private fun focusedView(): View? = currentFocus ?: window?.decorView?.findFocus()

    private fun isFocusInsideList(): Boolean {
        val focused = focusedView() ?: return false
        return rvContacts.findContainingItemView(focused) != null
    }

    override fun resolveKeypadEngine(event: KeyEvent): KeypadInputEngine? {
        val engine = keypadEngine
        val isShortcut = event.keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        return when {
            engine == null -> null
            etSearch.hasFocus() -> engine
            !shortcutsEnabled -> null
            isShortcut && isFocusInsideList() -> null
            !isKeypadInputKey(event.keyCode) -> null
            else -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    etSearch.requestFocus()
                }
                engine
            }
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        when {
            isBackOrRightSoftKey(keyCode) -> {
                dismissCleanly()
                true
            }
            isSoftLeftKey(keyCode) -> {
                handleClearPress()
                true
            }
            etSearch.hasFocus() -> handleSearchFocusedKey(keyCode, event)
            else -> handleNonSearchFocusedKey(keyCode, event)
        }

    private fun handleSearchFocusedKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        when {
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                keypadEngine?.commitCurrentChar()
                btnAddContact.requestFocus()
                true
            }
            isCenterKey(keyCode) -> handleCenterPress()
            else -> super.onKeyDown(keyCode, event)
        }

    private fun handleNonSearchFocusedKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val handled =
            when {
                keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 &&
                    isFocusInsideList() &&
                    KeypadShortcutPolicy.isEnabled(context) ->
                    openContactAt(keyCode - KeyEvent.KEYCODE_1)
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ->
                    handleHorizontalDpad()
                keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> handleDpadDown()
                keyCode == KeyEvent.KEYCODE_DPAD_UP -> handleDpadUp()
                isCenterKey(keyCode) -> handleCenterPress()
                else -> false
            }
        return handled || super.onKeyDown(keyCode, event)
    }

    private fun handleHorizontalDpad(): Boolean {
        val focused = focusedView()
        return when (focused) {
            btnAddContact -> {
                btnMyQrCode.requestFocus()
                true
            }
            btnMyQrCode -> {
                btnAddContact.requestFocus()
                true
            }
            else -> false
        }
    }

    private fun handleDpadDown(): Boolean {
        val focused = focusedView()
        if (focused == btnAddContact || focused == btnMyQrCode) {
            if (adapter.itemCount > 0) {
                focusContactAt(0)
            }
            return true
        }
        val vh = focused?.let { rvContacts.findContainingViewHolder(it) }
        val pos = vh?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
        if (pos in 0 until (adapter.itemCount - 1)) {
            focusContactAt(pos + 1)
        }
        return true
    }

    private fun handleDpadUp(): Boolean {
        val focused = focusedView()
        if (focused == btnAddContact || focused == btnMyQrCode) {
            etSearch.requestFocus()
            return true
        }
        val vh = focused?.let { rvContacts.findContainingViewHolder(it) }
        val pos = vh?.bindingAdapterPosition ?: RecyclerView.NO_POSITION
        if (pos > 0) {
            focusContactAt(pos - 1)
        } else {
            btnAddContact.requestFocus()
        }
        return true
    }

    internal fun visibleContactsForTesting(): List<ContactModel> = adapter.currentItems()

    internal fun headerTitleForTesting(): String = tvTitle.text.toString()
}
