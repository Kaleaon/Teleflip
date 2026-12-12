package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine

class CountrySelectDialog(
    context: Context,
    private val countries: List<CountryEntry>,
    private val selectedCountry: CountryEntry? = null,
    private val keypadTimeoutMs: Long = 500L,
    private val onCountrySelected: (CountryEntry) -> Unit,
) : BaseDialog(context) {
    private lateinit var etSearch: EditText
    private lateinit var tvInputMode: TextView
    private lateinit var rvCountries: RecyclerView
    private lateinit var tvEmpty: TextView

    private var keypadEngine: KeypadInputEngine? = null
    private var adapter: CountryAdapter? = null
    private var filteredCountries: List<CountryEntry> = countries

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_country_select)

        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )

        val livSearch = findViewById<LabeledInputView>(R.id.liv_country_search)
        etSearch = livSearch.editText
        tvInputMode = livSearch.modeView
        rvCountries = findViewById(R.id.rv_country_list)
        tvEmpty = findViewById(R.id.tv_country_empty)

        keypadEngine =
            KeypadInputEngine(
                editText = etSearch,
                modeIndicator = tvInputMode,
                timeoutMs = keypadTimeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                },
            )

        rvCountries.layoutManager = LinearLayoutManager(context)
        rvCountries.itemAnimator = null
        adapter =
            CountryAdapter { entry ->
                selectCountry(entry)
            }
        rvCountries.adapter = adapter

        setupSoftkeys(
            left = "Clear",
            center = "Select",
            right = "Back",
            onLeft = {
                keypadEngine?.commitCurrentChar()
                etSearch.setText("")
                etSearch.requestFocus()
            },
            onCenter = {
                handleCenterPress()
            },
            onRight = {
                keypadEngine?.commitCurrentChar()
                dismiss()
            },
        )

        etSearch.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    applyFilter(s?.toString().orEmpty())
                }

                override fun afterTextChanged(s: Editable?) {}
            },
        )

        applyFilter("")
        val initialPos =
            selectedCountry?.let { sel ->
                filteredCountries.indexOfFirst { it.isoCode == sel.isoCode && it.callingCode == sel.callingCode }
            } ?: -1
        if (initialPos > 0) {
            rvCountries.scrollToPosition(initialPos)
        }
        etSearch.requestFocus()
    }

    private fun applyFilter(query: String) {
        filteredCountries = CountryCatalog.search(countries, query)
        adapter?.submitList(filteredCountries)
        tvEmpty.visibility = if (filteredCountries.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun selectCountry(entry: CountryEntry) {
        keypadEngine?.commitCurrentChar()
        dismiss()
        onCountrySelected(entry)
    }

    private fun handleCenterPress(): Boolean {
        val focused = currentFocus
        if (focused != null && focused !== etSearch) {
            val itemView = rvCountries.findContainingItemView(focused)
            if (itemView != null) {
                val pos = rvCountries.getChildAdapterPosition(itemView)
                if (pos in filteredCountries.indices) {
                    selectCountry(filteredCountries[pos])
                    return true
                }
            }
        }
        if (filteredCountries.isNotEmpty()) {
            keypadEngine?.commitCurrentChar()
            focusResultAt(0)
            return true
        }
        return false
    }

    private fun focusResultAt(position: Int) {
        if (position !in filteredCountries.indices) return
        val existing = rvCountries.findViewHolderForAdapterPosition(position)
        if (existing != null) {
            rvCountries.scrollToPosition(position)
            existing.itemView.requestFocus()
        } else {
            rvCountries.scrollToPosition(position)
            rvCountries.post {
                rvCountries.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    override fun onStop() {
        keypadEngine?.commitCurrentChar()
        super.onStop()
    }

    override fun onBackPressed() {
        keypadEngine?.commitCurrentChar()
        dismiss()
    }

    override fun dismiss() {
        keypadEngine?.commitCurrentChar()
        super.dismiss()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (isBackOrRightSoftKey(keyCode)) {
            keypadEngine?.commitCurrentChar()
            dismiss()
            return true
        }
        if (isSoftLeftKey(keyCode)) {
            keypadEngine?.commitCurrentChar()
            etSearch.setText("")
            etSearch.requestFocus()
            return true
        }

        val isKeypadKey =
            (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                keyCode == KeyEvent.KEYCODE_STAR ||
                keyCode == KeyEvent.KEYCODE_POUND ||
                keyCode == KeyEvent.KEYCODE_DEL

        return if (etSearch.hasFocus()) {
            handleSearchFocusedKey(keyCode, event, isKeypadKey)
        } else {
            handleListFocusedKey(keyCode, event, isKeypadKey)
        }
    }

    private fun handleSearchFocusedKey(
        keyCode: Int,
        event: KeyEvent,
        isKeypadKey: Boolean,
    ): Boolean {
        if (isKeypadKey && keypadEngine?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if ((keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) &&
            keypadEngine?.hasPendingInput == true
        ) {
            keypadEngine?.handleKeyEvent(keyCode, event)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && filteredCountries.isNotEmpty()) {
            keypadEngine?.commitCurrentChar()
            focusResultAt(0)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleListFocusedKey(
        keyCode: Int,
        event: KeyEvent,
        isKeypadKey: Boolean,
    ): Boolean {
        if (isKeypadKey) {
            etSearch.requestFocus()
            if (keypadEngine?.handleKeyEvent(keyCode, event) == true) {
                return true
            }
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return moveListFocus(delta = 1)
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return moveListFocus(delta = -1)
        }
        if (isCenterKey(keyCode) && handleCenterPress()) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun moveListFocus(delta: Int): Boolean {
        val focused = currentFocus
        val vh = focused?.let { rvCountries.findContainingViewHolder(it) }
        val total = filteredCountries.size
        if (vh != null) {
            val pos = vh.bindingAdapterPosition
            if (delta < 0 && pos <= 0) {
                etSearch.requestFocus()
                return true
            }
            val nextPos = pos + delta
            if (nextPos in 0 until total) {
                focusResultAt(nextPos)
            }
            return true
        }
        if (delta < 0) {
            etSearch.requestFocus()
        } else if (total > 0) {
            focusResultAt(0)
        }
        return true
    }

    private class CountryAdapter(
        private val onClick: (CountryEntry) -> Unit,
    ) : RecyclerView.Adapter<CountryAdapter.CountryViewHolder>() {
        private var items: List<CountryEntry> = emptyList()

        fun submitList(newItems: List<CountryEntry>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): CountryViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_country, parent, false)
            return CountryViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: CountryViewHolder,
            position: Int,
        ) {
            val entry = items[position]
            holder.tvName.text = entry.name
            holder.tvCode.text = entry.formattedCallingCode
            holder.itemView.contentDescription = "${entry.name}, ${entry.formattedCallingCode}"
            holder.itemView.setOnClickListener { onClick(entry) }
        }

        override fun getItemCount(): Int = items.size

        class CountryViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val tvName: TextView = itemView.findViewById(R.id.tv_country_name)
            val tvCode: TextView = itemView.findViewById(R.id.tv_country_code)
        }
    }
}
