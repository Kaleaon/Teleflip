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
        findViewById<TextView>(R.id.tv_menu_hint)?.text = "◄/►/▲/▼: Bot controls • Center: Select • RSK: Back"
        val rv = findViewById<RecyclerView>(R.id.rv_menu_options)
        recycler = rv
        rv?.layoutManager = GridLayoutManager(context, BotControlsGrid.spanCount(rowSizes))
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

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val direction =
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> BotControlsGrid.Direction.LEFT
                KeyEvent.KEYCODE_DPAD_RIGHT -> BotControlsGrid.Direction.RIGHT
                KeyEvent.KEYCODE_DPAD_UP -> BotControlsGrid.Direction.UP
                KeyEvent.KEYCODE_DPAD_DOWN -> BotControlsGrid.Direction.DOWN
                else -> null
            }
        if (direction != null) {
            val current = focusedPosition() ?: 0
            focusPosition(BotControlsGrid.move(rowSizes, current, direction))
            return true
        }
        if (keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
            if (event.repeatCount > 0) return true
            val index = keyCode - KeyEvent.KEYCODE_1
            if (index in options.indices) {
                select(index)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun focusedPosition(): Int? {
        val focused = currentFocus ?: return null
        val holder = recycler?.findContainingViewHolder(focused) ?: return null
        return holder.adapterPosition.takeIf { it in options.indices }
    }

    private fun focusPosition(position: Int) {
        if (position !in options.indices) return
        recycler?.scrollToPosition(position)
        recycler?.post {
            recycler?.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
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
