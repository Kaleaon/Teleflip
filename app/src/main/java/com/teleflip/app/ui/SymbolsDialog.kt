package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.KeypadShortcutPolicy

class SymbolsDialog(
    context: Context,
    private val onOpenEmojiPicker: (() -> Unit)? = null,
    private val onSymbolSelected: (String) -> Unit,
) : BaseDialog(context) {
    private val symbols =
        if (onOpenEmojiPicker != null) {
            PUNCTUATION_SYMBOLS
        } else {
            PUNCTUATION_SYMBOLS + LEGACY_QUICK_EMOJIS
        }

    internal var currentPage: Int = 0
        internal set

    internal val pageCount: Int
        get() = totalPages

    internal val totalPages: Int
        get() = (symbols.size + PAGE_SIZE - 1) / PAGE_SIZE

    internal val visibleSymbols: List<String>
        get() = getCurrentPageSymbols()

    private var adapter: SymbolAdapter? = null
    private var btnPrevPage: TextView? = null
    private var btnNextPage: TextView? = null
    private var tvHeader: TextView? = null
    private var rvGrid: RecyclerView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_symbols)
        setupDismissKeys()

        btnPrevPage = findViewById(R.id.btn_symbols_prev_page)
        btnNextPage = findViewById(R.id.btn_symbols_next_page)
        tvHeader = findViewById(R.id.tv_symbols_header)
        rvGrid = findViewById(R.id.rv_symbols_grid)

        btnPrevPage?.let { AccessibilitySemantics.applyButtonRole(it) }
        btnNextPage?.let { AccessibilitySemantics.applyButtonRole(it) }
        btnPrevPage?.setOnClickListener { previousPage(keepButtonFocus = true) }
        btnNextPage?.setOnClickListener { nextPage(keepButtonFocus = true) }

        adapter = SymbolAdapter()
        rvGrid?.layoutManager = GridLayoutManager(context, COLUMNS)
        rvGrid?.adapter = adapter

        val openEmojis = onOpenEmojiPicker
        setupSoftkeys(
            left = if (openEmojis != null) "Emojis" else "Page",
            center = "Select",
            right = "Back",
            onLeft = {
                if (openEmojis != null) {
                    dismiss()
                    openEmojis.invoke()
                } else {
                    nextPage()
                }
            },
            onCenter = { handleCenterAction() },
            onRight = { dismiss() },
        )

        updatePageUI()
    }

    internal fun getCurrentPageSymbols(): List<String> {
        val startIndex = currentPage * PAGE_SIZE
        val endIndex = minOf(startIndex + PAGE_SIZE, symbols.size)
        return if (startIndex < symbols.size) symbols.subList(startIndex, endIndex) else emptyList()
    }

    private fun updatePageUI(keepButtonFocus: Boolean = false) {
        val currentSymbols = getCurrentPageSymbols()
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        tvHeader?.let { header ->
            header.text =
                if (shortcutsEnabled) {
                    header.context.getString(R.string.ui_symbolsdialog_page_1, currentPage + 1, totalPages, currentSymbols.size)
                } else {
                    header.context.getString(R.string.ui_symbolsdialog_page_no_shortcuts, currentPage + 1, totalPages)
                }
        }
        adapter?.notifyDataSetChanged()
        rvGrid?.scrollToPosition(0)
        if (!keepButtonFocus) {
            rvGrid?.post {
                rvGrid?.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
    }

    private fun nextPage(keepButtonFocus: Boolean = false) {
        currentPage = (currentPage + 1) % totalPages
        updatePageUI(keepButtonFocus = keepButtonFocus)
    }

    private fun previousPage(keepButtonFocus: Boolean = false) {
        currentPage = (currentPage - 1 + totalPages) % totalPages
        updatePageUI(keepButtonFocus = keepButtonFocus)
    }

    private fun selectSymbol(symbol: String) {
        dismiss()
        onSymbolSelected(symbol)
    }

    private fun handleCenterAction() {
        val focused = currentFocus ?: window?.decorView?.findFocus()
        when (focused) {
            btnPrevPage -> previousPage(keepButtonFocus = true)
            btnNextPage -> nextPage(keepButtonFocus = true)
            else -> selectCurrentFocusedSymbol()
        }
    }

    private fun getFocusedGridPosition(): Int {
        val rv = rvGrid ?: return RecyclerView.NO_POSITION
        val focusedView = rv.findFocus() ?: return RecyclerView.NO_POSITION
        val viewHolder = rv.findContainingViewHolder(focusedView) ?: return RecyclerView.NO_POSITION
        return viewHolder.bindingAdapterPosition
    }

    private fun selectCurrentFocusedSymbol() {
        val currentSymbols = getCurrentPageSymbols()
        if (currentSymbols.isEmpty()) return

        val pos = getFocusedGridPosition()
        if (pos != RecyclerView.NO_POSITION && pos in currentSymbols.indices) {
            selectSymbol(currentSymbols[pos])
            return
        }
        selectSymbol(currentSymbols[0])
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handleDpadEdgePaging(event.keyCode, event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (handleDpadEdgePaging(keyCode, event)) {
            return true
        }
        if (handleShortcutKeyDown(keyCode, event)) {
            return true
        }
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (isBackOrRightSoftKey(keyCode)) {
            dismiss()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleDpadEdgePaging(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val isLeft = keyCode == KeyEvent.KEYCODE_DPAD_LEFT
        val isRight = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
        if ((!isLeft && !isRight) || totalPages <= 1) return false

        val pos = getFocusedGridPosition()
        val currentSymbols = getCurrentPageSymbols()
        if (pos == RecyclerView.NO_POSITION || pos !in currentSymbols.indices) return false

        val isLeftEdge = isLeft && pos % COLUMNS == 0
        val isRightEdge = isRight && (pos % COLUMNS == COLUMNS - 1 || pos == currentSymbols.lastIndex)
        if (!isLeftEdge && !isRightEdge) return false

        if (event.repeatCount == 0) {
            if (isLeftEdge) {
                previousPage(keepButtonFocus = false)
            } else {
                nextPage(keepButtonFocus = false)
            }
        }
        return true
    }

    private fun handleShortcutKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!KeypadShortcutPolicy.isEnabled(context)) return false
        return when (keyCode) {
            in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                if (event.repeatCount == 0) {
                    val index = keyCode - KeyEvent.KEYCODE_1
                    val currentSymbols = getCurrentPageSymbols()
                    if (index in currentSymbols.indices) {
                        selectSymbol(currentSymbols[index])
                    }
                }
                true
            }
            KeyEvent.KEYCODE_STAR -> {
                if (event.repeatCount == 0) {
                    previousPage()
                }
                true
            }
            KeyEvent.KEYCODE_POUND -> {
                if (event.repeatCount == 0) {
                    nextPage()
                }
                true
            }
            else -> false
        }
    }

    inner class SymbolAdapter : RecyclerView.Adapter<SymbolAdapter.SymbolViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): SymbolViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.dialog_symbol_item, parent, false)
            return SymbolViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: SymbolViewHolder,
            position: Int,
        ) {
            val currentSymbols = getCurrentPageSymbols()
            if (position !in currentSymbols.indices) return
            val symbol = currentSymbols[position]
            val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
            val symbolDescription = ContentDescriptionFormatter.getSymbolDescription(holder.itemView.context, symbol)
            holder.tvSymbol.text = symbol
            if (shortcutsEnabled) {
                val shortcutBadge = "${position + 1}."
                holder.tvShortcut?.text = shortcutBadge
                holder.tvShortcut?.visibility = View.VISIBLE
                holder.itemView.contentDescription = "$shortcutBadge $symbolDescription"
            } else {
                holder.tvShortcut?.text = ""
                holder.tvShortcut?.visibility = View.GONE
                holder.itemView.contentDescription = symbolDescription
            }
            holder.itemView.setOnClickListener {
                selectSymbol(symbol)
            }
        }

        override fun getItemCount(): Int = getCurrentPageSymbols().size

        inner class SymbolViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvShortcut: TextView? = view.findViewById(R.id.tv_symbol_shortcut)
            val tvSymbol: TextView = view.findViewById(R.id.tv_symbol_text)
            val tvShortcutBadge: TextView? get() = tvShortcut
        }
    }

    companion object {
        const val PAGE_SIZE = 9
        const val COLUMNS = 3
        private val PUNCTUATION_SYMBOLS =
            listOf(
                "?", "!", "@", "#", "$", "%", "&", "*",
                "(", ")", "-", "+", "=", "/", ":", ";",
                "\"", "'", "<", ">", ",", ".", "~", "_",
                "[", "]", "{", "}", "\\", "|", "^", "`",
            )
        private val LEGACY_QUICK_EMOJIS = listOf("😊", "😂", "👍", "❤️", "🔥", "🎉", "👏", "🙏")
    }
}
