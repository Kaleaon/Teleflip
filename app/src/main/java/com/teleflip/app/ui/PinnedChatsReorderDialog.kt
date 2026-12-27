// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Keypad-first dialog extending [BaseDialog] for reordering pinned chats
 * in Main, Archive, or Folder lists using D-pad Up and Down controls.
 *
 * Displays live speed-dial shortcut badges (`1` to `9`) on the first nine
 * rows so users see each keypad slot while reordering, and persists each
 * move via [TelegramManager.setPinnedChats].
 */
class PinnedChatsReorderDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val chatListTarget: ChatListTarget,
    private val onReordered: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var tvSubtitle: TextView? = null
    private var tvError: TextView? = null
    private var tvEmpty: TextView? = null
    private var tvStatus: TextView? = null
    private var statusDivider: View? = null
    private var container: LinearLayout? = null

    private var pinnedChats: List<ChatModel> = emptyList()
    private var isSaving: Boolean = false

    override fun getErrorTextView(): TextView? = tvError

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_pinned_chats_reorder)

        tvSubtitle = findViewById(R.id.tv_pinned_reorder_subtitle)
        tvError = findViewById(R.id.tv_pinned_reorder_error)
        tvEmpty = findViewById(R.id.tv_pinned_reorder_empty)
        tvStatus = findViewById(R.id.tv_pinned_reorder_status)
        statusDivider = findViewById(R.id.divider_pinned_reorder_status)
        container = findViewById(R.id.layout_pinned_chats_container)

        tvSubtitle?.text =
            PinnedChatsReorderPolicy.subtitleForTarget(
                target = chatListTarget,
                chatFolders = telegramManager.chatFolders.value,
            )

        setupSoftkeys(
            left = "",
            center = "Select",
            right = "Back",
            onCenter = { currentFocus?.performClick() },
            onRight = { dismiss() },
        )

        pinnedChats =
            PinnedChatsReorderPolicy.resolvePinnedChats(
                target = chatListTarget,
                allChats = telegramManager.chats.value,
                chatFolders = telegramManager.chatFolders.value,
                folderChatIds = telegramManager.folderChatIds.value,
            )
        renderPinnedChats(focusTarget = null)
    }

    private fun renderPinnedChats(focusTarget: PinnedReorderFocusTarget?) {
        val listContainer = container ?: return
        listContainer.removeAllViews()
        tvEmpty?.visibility = if (pinnedChats.isEmpty()) View.VISIBLE else View.GONE

        val rows =
            pinnedChats.mapIndexed { index, chat ->
                buildPinnedChatRow(chat, index, pinnedChats.size).also { row ->
                    listContainer.addView(row.card)
                }
            }

        val targetView = resolvePinnedFocusTarget(rows, focusTarget)
        targetView?.post { targetView.requestFocus() }
    }

    private fun buildPinnedRowHeader(
        chat: ChatModel,
        index: Int,
        density: Float,
    ): Pair<LinearLayout, TextView> {
        val headerRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = (6 * density).toInt() }
            }

        val badgeView =
            TextView(context).apply {
                if (index < PinnedChatsReorderPolicy.SPEED_DIAL_SLOT_COUNT) {
                    text = context.getString(R.string.ui_number_format, index + 1)
                    visibility = View.VISIBLE
                } else {
                    text = ""
                    visibility = View.GONE
                }
                textSize = 13f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                setBackgroundResource(R.drawable.bg_speed_dial_badge)
                layoutParams = ScalableControls.wrapContentRowLayoutParams(context, marginEndDp = 8)
                ScalableControls.configureScalableBadge(
                    badge = this,
                    minSizeDp = ScalableControls.MIN_TARGET_DP,
                )
            }
        headerRow.addView(badgeView)

        val titleView =
            TextView(context).apply {
                text = chat.title
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                layoutParams =
                    LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
            }
        headerRow.addView(titleView)
        return headerRow to badgeView
    }

    private fun buildPinnedChatRow(
        chat: ChatModel,
        index: Int,
        totalCount: Int,
    ): PinnedRowViews {
        val density = context.resources.displayMetrics.density
        val pad = (8 * density).toInt()
        val card =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(R.drawable.bg_pinned_card_selector)
                layoutParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = (8 * density).toInt() }
            }

        val (headerRow, badgeView) = buildPinnedRowHeader(chat, index, density)
        card.addView(headerRow)

        val actionsRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
            }

        val upBtn =
            buildReorderButton(
                label = "▲ Up",
                enabled = index > 0,
                desc = "Move ${chat.title} up",
                addEndMargin = true,
            ) {
                moveChat(index, index - 1)
            }
        val downBtn =
            buildReorderButton(
                label = "▼ Down",
                enabled = index < totalCount - 1,
                desc = "Move ${chat.title} down",
                addEndMargin = false,
            ) {
                moveChat(index, index + 1)
            }

        val updateFocusHighlight = {
            val rowFocused = upBtn.hasFocus() || downBtn.hasFocus()
            card.isSelected = rowFocused
            badgeView.isSelected = rowFocused
            badgeView.setTextColor(
                resolveThemeColor(if (rowFocused) R.attr.tfBackground else R.attr.tfTextPrimary),
            )
        }
        upBtn.onFocusChangeListener = View.OnFocusChangeListener { _, _ -> updateFocusHighlight() }
        downBtn.onFocusChangeListener = View.OnFocusChangeListener { _, _ -> updateFocusHighlight() }

        actionsRow.addView(upBtn)
        actionsRow.addView(downBtn)
        card.addView(actionsRow)
        return PinnedRowViews(chat.id, card, badgeView, upBtn, downBtn)
    }

    private fun buildReorderButton(
        label: String,
        enabled: Boolean,
        desc: String,
        addEndMargin: Boolean,
        onClick: () -> Unit,
    ): Button {
        val colorAttr = if (enabled) R.attr.tfTextPrimary else R.attr.tfTextSecondary
        return Button(context).apply {
            text = label
            textSize = 12f
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.5f
            setTextColor(resolveThemeColor(colorAttr))
            setBackgroundResource(R.drawable.bg_item_selector)
            isFocusable = enabled
            isFocusableInTouchMode = enabled
            contentDescription = desc
            layoutParams =
                ScalableControls.weightedRowLayoutParams(
                    context = context,
                    weight = 1f,
                    marginEndDp = if (addEndMargin) 6 else 0,
                )
            ScalableControls.configureScalableButton(
                button = this,
                minHeightDp = ScalableControls.COMPACT_34_MIN_HEIGHT_DP,
            )
            setOnClickListener { onClick() }
        }
    }

    private fun moveChat(
        fromIndex: Int,
        toIndex: Int,
    ) {
        if (isSaving) return
        if (fromIndex !in pinnedChats.indices || toIndex !in pinnedChats.indices) return
        val direction = if (toIndex < fromIndex) PinnedReorderDirection.UP else PinnedReorderDirection.DOWN
        val reordered = pinnedChats.toMutableList()
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)

        isSaving = true
        telegramManager.setPinnedChats(chatListTarget, reordered.map { it.id }) { ok, err ->
            isSaving = false
            if (!isShowing) return@setPinnedChats
            if (!ok) {
                showDialogError(err ?: "Could not reorder pinned chats")
                renderPinnedChats(PinnedReorderFocusTarget(moved.id, direction))
            } else {
                clearDialogError()
                pinnedChats = reordered
                val statusMsg = PinnedChatsReorderPolicy.movedStatusMessage(moved.title, toIndex)
                tvStatus?.text = statusMsg
                tvStatus?.visibility = View.VISIBLE
                statusDivider?.visibility = View.VISIBLE
                tvStatus?.announceForAccessibility(statusMsg)
                renderPinnedChats(PinnedReorderFocusTarget(moved.id, direction))
                onReordered?.invoke()
            }
        }
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        context.theme.resolveAttribute(attrRes, typedValue, true)
        return typedValue.data
    }
}

private enum class PinnedReorderDirection {
    UP,
    DOWN,
}

private data class PinnedReorderFocusTarget(
    val chatId: Long,
    val direction: PinnedReorderDirection,
)

private data class PinnedRowViews(
    val chatId: Long,
    val card: View,
    val badgeView: TextView,
    val upBtn: Button,
    val downBtn: Button,
)

private fun resolvePinnedFocusTarget(
    rows: List<PinnedRowViews>,
    focusTarget: PinnedReorderFocusTarget?,
): View? {
    if (rows.isEmpty()) return null
    if (focusTarget != null) {
        val movedRow = rows.firstOrNull { it.chatId == focusTarget.chatId }
        if (movedRow != null) {
            val primary = if (focusTarget.direction == PinnedReorderDirection.UP) movedRow.upBtn else movedRow.downBtn
            val opposite = if (focusTarget.direction == PinnedReorderDirection.UP) movedRow.downBtn else movedRow.upBtn
            return when {
                primary.isEnabled -> primary
                opposite.isEnabled -> opposite
                else -> null
            }
        }
    }
    return rows.firstNotNullOfOrNull { row ->
        when {
            row.upBtn.isEnabled -> row.upBtn
            row.downBtn.isEnabled -> row.downBtn
            else -> null
        }
    }
}
