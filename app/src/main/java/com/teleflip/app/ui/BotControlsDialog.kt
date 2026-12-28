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
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.BotControlsGrid

/**
 * Bot controls surface (Joe, Dec 15 2026): a pop-up bot's
 * keyboard shown in the rows the bot sent, walked with the
 * whole D-pad — Left/Right along a row, Up/Down between rows
 * (see [BotControlsGrid]) — instead of one flattened list
 * where Left/Right only paged. Center/1–9 select, RSK backs
 * out. Reuses the options-menu layout and item rows.
 */
class BotControlsDialog(
    context: Context,
    private val title: String,
    rows: List<List<MenuOption>>,
) : BaseDialog(context) {
    private val options: List<MenuOption> = rows.flatten()
    private val rowSizes: List<Int> = BotControlsGrid.normalizedRowSizes(rows.map { it.size })
    private var recycler: RecyclerView? = null

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_options_menu)
        findViewById<TextView>(R.id.tv_menu_title)?.text = title
        findViewById<TextView>(R.id.tv_menu_hint)?.setText(R.string.ui_botcontrolsdialog_bot_controls_center_select_rsk_back)
        val rv = findViewById<RecyclerView>(R.id.rv_menu_options)
        recycler = rv
        val gridLayoutManager = GridLayoutManager(context, BotControlsGrid.spanCount(rowSizes))
        gridLayoutManager.spanSizeLookup =
            object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = BotControlsGrid.spanSize(rowSizes, position)
            }
        rv?.layoutManager = gridLayoutManager
        rv?.adapter = ControlsAdapter()
        setupSoftkeys(
            left = "",
            center = "Select",
            right = "Back",
            onCenter = { focusedPosition()?.let { select(it) } },
            onRight = { dismiss() },
        )
        rv?.post { focusPosition(0) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handleDpadKeyDown(event.keyCode)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (handleDpadKeyDown(keyCode)) {
            return true
        }
        if (KeypadShortcutPolicy.isEnabled(context) && keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
            if (event.repeatCount > 0) return true
            val index = keyCode - KeyEvent.KEYCODE_1
            if (index in options.indices) {
                select(index)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleDpadKeyDown(keyCode: Int): Boolean {
        val direction =
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> BotControlsGrid.Direction.LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> BotControlsGrid.Direction.RIGHT
                KeyEvent.KEYCODE_DPAD_UP -> BotControlsGrid.Direction.UP
                KeyEvent.KEYCODE_DPAD_DOWN -> BotControlsGrid.Direction.DOWN
                else -> return false
            }
        val current = focusedPosition() ?: 0
        focusPosition(BotControlsGrid.move(rowSizes, current, direction))
        return true
    }

    private fun focusedPosition(): Int? {
        val focused = currentFocus ?: return null
        val holder = recycler?.findContainingViewHolder(focused) ?: return null
        return holder.adapterPosition.takeIf { it in options.indices }
    }

    private fun focusPosition(position: Int) {
        if (position !in options.indices) return
        val rv = recycler ?: return
        rv.scrollToPosition(position)
        val holder = rv.findViewHolderForAdapterPosition(position)
        if (holder != null) {
            holder.itemView.requestFocus()
        } else {
            rv.post {
                rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    private fun select(position: Int) {
        if (position !in options.indices) return
        dismiss()
        options[position].action.invoke()
    }

    inner class ControlsAdapter : RecyclerView.Adapter<ControlsAdapter.ControlViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): ControlViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.dialog_option_item, parent, false)
            return ControlViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: ControlViewHolder,
            position: Int,
        ) {
            val option = options[position]
            holder.tvShortcut.text = if (position < 9) "${position + 1}." else ""
            holder.tvLabel.text = option.title
            holder.itemView.contentDescription = option.title
            holder.itemView.setOnClickListener { select(position) }
        }

        override fun getItemCount(): Int = options.size

        inner class ControlViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvShortcut: TextView = view.findViewById(R.id.tv_option_shortcut)
            val tvLabel: TextView = view.findViewById(R.id.tv_option_label)
        }
    }
}
