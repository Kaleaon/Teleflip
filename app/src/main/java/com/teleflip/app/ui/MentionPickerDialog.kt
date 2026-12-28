package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.GroupMember

/**
 * D-pad and 12-key keypad mention picker backed by `TdApi.SearchChatMembers`.
 * Matches [OptionsMenuDialog] pagination (`PAGE_SIZE = 9`, `1–9` shortcuts when
 * the list has focus, `◄/►` page switches) with a debounced filter [EditText].
 */
class MentionPickerDialog(
    context: Context,
    private val initialQuery: String = "",
    private val keypadTimeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val searchMembers: (String, (List<GroupMember>, String?) -> Unit) -> Unit,
    private val onMemberSelected: (GroupMember) -> Unit,
    private val onCancel: (() -> Unit)? = null,
) : BaseDialog(context) {
    private lateinit var tvTitle: TextView
    private lateinit var etFilter: EditText
    private lateinit var tvInputMode: TextView
    private lateinit var rvMembers: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var tvHint: TextView

    private var keypadEngine: KeypadInputEngine? = null
    private var allMembers: List<GroupMember> = emptyList()
    internal var currentPage: Int = 0
        private set
    private val pageCount: Int
        get() = ((allMembers.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)
    private val visibleMembers: List<GroupMember>
        get() = allMembers.drop(currentPage * PAGE_SIZE).take(PAGE_SIZE)

    private val handler = Handler(Looper.getMainLooper())
    private var pendingSearchRunnable: Runnable? = null
    private var searchRequestId = 0
    private var isCompleted = false

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mention_picker)

        tvTitle = findViewById(R.id.tv_mention_title)
        val livFilter = findViewById<LabeledInputView>(R.id.liv_mention_filter)
        etFilter = livFilter.editText
        tvInputMode = livFilter.modeView
        rvMembers = findViewById(R.id.rv_mention_members)
        tvEmpty = findViewById(R.id.tv_mention_empty)
        tvHint = findViewById(R.id.tv_mention_hint)

        keypadEngine =
            KeypadInputEngine(
                editText = etFilter,
                modeIndicator = tvInputMode,
                timeoutMs = keypadTimeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                },
            )

        rvMembers.layoutManager = LinearLayoutManager(context)
        rvMembers.itemAnimator = null
        rvMembers.adapter = MemberAdapter()

        if (initialQuery.isNotEmpty()) {
            etFilter.setText(initialQuery)
            etFilter.setSelection(initialQuery.length)
        }

        etFilter.addTextChangedListener(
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
                    scheduleSearch(s?.toString().orEmpty())
                }

                override fun afterTextChanged(s: Editable?) {}
            },
        )

        setupSoftkeys(
            left = "Clear",
            center = "Select",
            right = "Cancel",
            onLeft = {
                keypadEngine?.commitCurrentChar()
                etFilter.setText("")
                etFilter.requestFocus()
            },
            onCenter = { handleCenterPress() },
            onRight = { cancelAndDismiss() },
        )

        updateHeaderAndHint()
        executeSearch(initialQuery)
        etFilter.requestFocus()
    }

    private fun scheduleSearch(query: String) {
        pendingSearchRunnable?.let { handler.removeCallbacks(it) }
        val runnable = Runnable { executeSearch(query) }
        pendingSearchRunnable = runnable
        handler.postDelayed(runnable, SEARCH_DEBOUNCE_MS)
    }

    private fun executeSearch(query: String) {
        val requestId = ++searchRequestId
        if (allMembers.isEmpty()) {
            tvEmpty.setText(R.string.ui_mentionpickerdialog_searching_members)
            tvEmpty.visibility = View.VISIBLE
        }
        searchMembers(query.trim()) { members, _ ->
            if (!isShowing || requestId != searchRequestId) return@searchMembers
            allMembers = members
            currentPage = 0
            updatePage(focusFirstRow = currentFocus !== etFilter)
        }
    }

    private fun updateHeaderAndHint() {
        tvTitle.text = if (pageCount > 1) "Mention Member • ${currentPage + 1}/$pageCount" else "Mention Member"
        tvHint.text =
            if (pageCount > 1) {
                "▼: List • ◄/►: Pages • 1–9: Select • RSK: Cancel"
            } else {
                "▼: List • 1–9: Select • RSK: Cancel"
            }
    }

    private fun updatePage(focusFirstRow: Boolean) {
        updateHeaderAndHint()
        rvMembers.adapter?.notifyDataSetChanged()
        rvMembers.scrollToPosition(0)
        if (allMembers.isEmpty()) {
            tvEmpty.setText(R.string.ui_mentionpickerdialog_no_matching_members)
            tvEmpty.visibility = View.VISIBLE
        } else {
            tvEmpty.visibility = View.GONE
            if (focusFirstRow) {
                rvMembers.post {
                    rvMembers.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
        }
    }

    private fun selectMember(member: GroupMember) {
        if (isCompleted) return
        isCompleted = true
        cleanupTimers()
        dismiss()
        onMemberSelected(member)
    }

    private fun cancelAndDismiss() {
        if (isCompleted) return
        isCompleted = true
        cleanupTimers()
        onCancel?.invoke()
        dismiss()
    }

    private fun cleanupTimers() {
        pendingSearchRunnable?.let { handler.removeCallbacks(it) }
        pendingSearchRunnable = null
        keypadEngine?.commitCurrentChar()
    }

    private fun handleCenterPress() {
        val focused = currentFocus
        if (focused != null && focused !== etFilter) {
            val vh = rvMembers.findContainingViewHolder(focused)
            val pos = vh?.adapterPosition ?: RecyclerView.NO_POSITION
            if (pos in visibleMembers.indices) {
                selectMember(visibleMembers[pos])
                return
            }
        }
        if (visibleMembers.isNotEmpty()) {
            selectMember(visibleMembers.first())
        }
    }

    override fun onStop() {
        cleanupTimers()
        super.onStop()
    }

    override fun handleBackPress() {
        cancelAndDismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (softkeyManager?.handleKeyEvent(event.keyCode, event) == true) {
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            cancelAndDismiss()
            return true
        }
        if (etFilter.hasFocus() && handleFilterKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleFilterKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
            if (visibleMembers.isNotEmpty()) {
                keypadEngine?.commitCurrentChar()
                rvMembers.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                return true
            }
            return false
        }
        return keypadEngine?.handleKeyEvent(keyCode, event) == true
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (isBackOrRightSoftKey(keyCode)) {
            cancelAndDismiss()
            return true
        }
        if (etFilter.hasFocus()) {
            return super.onKeyDown(keyCode, event)
        }
        if (handleListPaginationKey(keyCode, event)) {
            return true
        }
        if (handleListShortcutKey(keyCode, event)) {
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && isFocusedAtTopRow()) {
            etFilter.requestFocus()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            etFilter.requestFocus()
            return keypadEngine?.handleKeyEvent(keyCode, event) == true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleListPaginationKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        val isNext = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_POUND)
        val isPrev = keyCode == KeyEvent.KEYCODE_DPAD_LEFT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_STAR)
        if (pageCount <= 1 || (!isNext && !isPrev)) return false
        if (event.repeatCount == 0) {
            val step = if (isNext) 1 else -1
            currentPage = (currentPage + step + pageCount) % pageCount
            updatePage(focusFirstRow = true)
        }
        return true
    }

    private fun handleListShortcutKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!KeypadShortcutPolicy.isEnabled(context) || keyCode !in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) return false
        if (event.repeatCount > 0) return true
        val index = keyCode - KeyEvent.KEYCODE_1
        if (index in visibleMembers.indices) {
            selectMember(visibleMembers[index])
            return true
        }
        return false
    }

    private fun isFocusedAtTopRow(): Boolean {
        val focused = currentFocus ?: return false
        val vh = rvMembers.findContainingViewHolder(focused) ?: return false
        return vh.adapterPosition == 0
    }

    private inner class MemberAdapter : RecyclerView.Adapter<MemberAdapter.MemberViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): MemberViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.dialog_option_item, parent, false)
            return MemberViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: MemberViewHolder,
            position: Int,
        ) {
            val member = visibleMembers[position]
            val cleanUsername = member.username.trim().removePrefix("@")
            val label =
                if (cleanUsername.isNotEmpty()) {
                    "${member.name} (@$cleanUsername)"
                } else {
                    member.name
                }
            holder.tvShortcut.text = holder.tvShortcut.context.getString(R.string.ui_mentionpickerdialog_text, position + 1)
            holder.tvLabel.text = label
            holder.itemView.contentDescription = "${position + 1}. $label"
            holder.itemView.setOnClickListener { selectMember(member) }
        }

        override fun getItemCount(): Int = visibleMembers.size

        inner class MemberViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvShortcut: TextView = view.findViewById(R.id.tv_option_shortcut)
            val tvLabel: TextView = view.findViewById(R.id.tv_option_label)
        }
    }

    companion object {
        private const val PAGE_SIZE = 9
        private const val SEARCH_DEBOUNCE_MS = 200L
    }
}
