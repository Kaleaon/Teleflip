package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R

@Suppress("LongParameterList")
data class MenuOption(
    val id: Int,
    val title: String,
    val isDestructive: Boolean = false,
    val subtitle: String = "",
    val centerSoftkeyLabel: String? = null,
    val isInteractive: Boolean = true,
    val dismissOnSelect: Boolean? = null,
    val trailingLabel: String = "",
    val trailingActive: Boolean = false,
    val singleLineTitle: Boolean = false,
    val requiresConfirmation: Boolean = false,
    val confirmTitle: String? = null,
    val confirmMessage: String? = null,
    val confirmLabel: String? = null,
    val action: () -> Unit,
) {
    constructor(
        id: Int,
        title: String,
        action: () -> Unit,
    ) : this(
        id = id,
        title = title,
        isDestructive = false,
        subtitle = "",
        centerSoftkeyLabel = null,
        isInteractive = true,
        dismissOnSelect = null,
        trailingLabel = "",
        trailingActive = false,
        singleLineTitle = false,
        requiresConfirmation = false,
        confirmTitle = null,
        confirmMessage = null,
        confirmLabel = null,
        action = action,
    )
}

class OptionsMenuDialog(
    context: Context,
    private var title: String,
    options: List<MenuOption>,
    initialPage: Int = 0,
    private val onCancel: (() -> Unit)? = null,
    private val dismissOnSelect: Boolean = true,
    private val centerSoftkeyLabel: String = if (dismissOnSelect) "Select" else "Toggle",
    private val leftLabel: String = "",
    private val onLeft: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var options: List<MenuOption> = options
    var subtitleBanner: String? = null
    var secondaryHint: String? = null
    var hintActionLabel: String? = null
    var initialFocusIndex: Int = 0
    private var recyclerView: RecyclerView? = null
    private var headerScrollView: MaxHeightScrollView? = null
    private var headerScrollController: DialogDpadScrollController? = null
    internal var currentPage: Int = initialPage.coerceIn(0, ((options.size - 1).coerceAtLeast(0) / 9))
        private set
    private val pageCount get() = ((options.size + PAGE_SIZE - 1) / PAGE_SIZE).coerceAtLeast(1)
    private val visibleOptions get() = options.drop(currentPage * PAGE_SIZE).take(PAGE_SIZE)

    fun getFocusedOption(): MenuOption? {
        val rv = recyclerView ?: return visibleOptions.firstOrNull()
        val focused = currentFocus ?: window?.decorView?.findFocus()
        val vh = focused?.let { rv.findContainingViewHolder(it) }
        val pos = vh?.adapterPosition ?: 0
        return visibleOptions.getOrNull(pos) ?: visibleOptions.firstOrNull()
    }

    fun updateOptions(
        newOptions: List<MenuOption>,
        newTitle: String? = null,
        preserveFocus: Boolean = false,
    ) {
        val rv = recyclerView
        val savedPosition =
            if (preserveFocus && rv != null) {
                val focused = currentFocus ?: window?.decorView?.findFocus()
                val vh = focused?.let { rv.findContainingViewHolder(it) }
                vh?.adapterPosition?.takeIf { it >= 0 }
            } else {
                null
            }
        if (newTitle != null) {
            title = newTitle
        }
        options = newOptions
        currentPage = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (isShowing) {
            updatePage(focusPosition = savedPosition, resetHeaderScroll = !preserveFocus)
        }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun updatePage(
        focusPosition: Int? = null,
        resetHeaderScroll: Boolean = true,
    ) {
        findViewById<TextView>(R.id.tv_menu_title)?.text = if (pageCount > 1) "$title • ${currentPage + 1}/$pageCount" else title
        if (resetHeaderScroll) {
            headerScrollController?.resetScroll()
        }
        findViewById<TextView>(R.id.tv_menu_hint)?.text = buildMenuHintText()
        val bannerText = subtitleBanner?.trim().orEmpty()
        findViewById<View>(R.id.layout_menu_banner)?.visibility = if (bannerText.isNotEmpty()) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.tv_menu_banner)?.text = bannerText
        val subHintText = secondaryHint?.trim().orEmpty()
        findViewById<TextView>(R.id.tv_menu_subhint)?.apply {
            text = subHintText
            visibility = if (subHintText.isNotEmpty()) View.VISIBLE else View.GONE
        }
        findViewById<RecyclerView>(R.id.rv_menu_options)?.let { rv ->
            rv.adapter?.notifyDataSetChanged()
            val targetPos = (focusPosition ?: defaultFocusPosition()).coerceIn(0, (visibleOptions.size - 1).coerceAtLeast(0))
            updateCenterSoftkeyForOption(visibleOptions.getOrNull(targetPos))
            if (focusPosition == null) {
                rv.scrollToPosition(0)
            }
            rv.post { rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus() }
        }
    }

    private fun buildMenuHintText(): String {
        val hasInteractive = visibleOptions.any { it.isInteractive }
        if (!hasInteractive && leftLabel.isBlank() && pageCount <= 1) {
            return "RSK: Cancel and return"
        }
        val actionHint = hintActionLabel ?: if (dismissOnSelect) "Select" else "Toggle"
        val leftHint = if (leftLabel.isNotBlank()) " • LSK: $leftLabel" else ""
        val pageHint = if (pageCount > 1) "◄/►: Pages • " else ""
        return "${pageHint}1–9: $actionHint$leftHint • RSK: Back"
    }

    private fun defaultFocusPosition(): Int = visibleOptions.indexOfFirst { it.isInteractive }.takeIf { it >= 0 } ?: 0

    private fun resolveCenterSoftkeyLabel(option: MenuOption?): String =
        when {
            option == null -> centerSoftkeyLabel
            !option.isInteractive -> ""
            else -> option.centerSoftkeyLabel ?: centerSoftkeyLabel
        }

    private fun updateCenterSoftkeyForOption(option: MenuOption?) {
        softkeyManager?.updateCenterLabel(resolveCenterSoftkeyLabel(option))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_options_menu)

        findViewById<TextView>(R.id.tv_menu_title)?.text = title
        headerScrollView = findViewById(R.id.scroll_menu_title)
        headerScrollController = headerScrollView?.let { DialogDpadScrollController(it) }
        applyHeaderMaxHeight(context.resources.displayMetrics.heightPixels)
        findViewById<View>(R.id.options_menu_root)?.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
            applyHeaderMaxHeight(bottom - top)
        }

        val rv = findViewById<RecyclerView>(R.id.rv_menu_options)
        recyclerView = rv
        rv?.layoutManager = LinearLayoutManager(context)
        rv?.adapter = MenuAdapter()

        val clampedInitialIndex = initialFocusIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        if (initialFocusIndex > 0) {
            currentPage = (clampedInitialIndex / PAGE_SIZE).coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        }
        val initialFocusOnPage =
            if (initialFocusIndex > 0) {
                (clampedInitialIndex % PAGE_SIZE).coerceIn(0, (visibleOptions.size - 1).coerceAtLeast(0))
            } else {
                defaultFocusPosition()
            }

        updatePage(focusPosition = initialFocusOnPage)
        setupSoftkeys(
            left = leftLabel,
            center = resolveCenterSoftkeyLabel(visibleOptions.getOrNull(initialFocusOnPage)),
            right = "Back",
            onLeft = onLeft,
            onCenter = {
                val focused = currentFocus ?: window?.decorView?.findFocus()
                val vh = focused?.let { rv?.findContainingViewHolder(it) }
                if (vh != null) {
                    val pos = vh.adapterPosition
                    if (pos in visibleOptions.indices) {
                        triggerOption(visibleOptions[pos], pos)
                    }
                }
            },
            onRight = {
                onCancel?.invoke()
                dismiss()
            },
        )
        // Focus the initial option (or first interactive option by default)
        rv?.post {
            rv.findViewHolderForAdapterPosition(initialFocusOnPage)?.itemView?.requestFocus()
        }
    }

    override fun handleBackPress() {
        onCancel?.invoke()
        dismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handleHeaderScrollKeyDown(event.keyCode)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (handleHeaderScrollKeyDown(keyCode)) {
            return true
        }
        if (pageCount > 1 && (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_POUND || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_STAR)) {
            if (event.repeatCount == 0) {
                val step = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_POUND) 1 else -1
                currentPage = (currentPage + step + pageCount) % pageCount
                updatePage()
            }
            return true
        }
        // Direct number selection (1-9)
        if (keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
            val index = keyCode - KeyEvent.KEYCODE_1
            if (event.repeatCount > 0) return true
            if (index in visibleOptions.indices) {
                triggerOption(visibleOptions[index], index)
                return true
            }
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun triggerOption(
        option: MenuOption,
        optionIndex: Int,
    ) {
        if (!option.isInteractive) return
        val shouldDismiss = option.dismissOnSelect ?: dismissOnSelect
        if (!option.requiresConfirmation) {
            if (shouldDismiss) dismiss()
            option.action.invoke()
            return
        }
        showDestructiveConfirmation(
            context = context,
            title = option.confirmTitle ?: "${option.title}?",
            message = option.confirmMessage ?: "Are you sure you want to continue?",
            confirmLabel = option.confirmLabel ?: "Confirm",
            onConfirm = {
                if (shouldDismiss) dismiss()
                option.action.invoke()
            },
            onCancel = {
                restoreOptionFocus(optionIndex)
            },
        )
    }

    private fun restoreOptionFocus(optionIndex: Int) {
        if (!isShowing) return
        val rv = recyclerView ?: return
        val targetPos = optionIndex.coerceIn(0, (visibleOptions.size - 1).coerceAtLeast(0))
        rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
        rv.post {
            if (isShowing) {
                rv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
            }
        }
    }

    private fun applyHeaderMaxHeight(containerHeightPx: Int) {
        if (containerHeightPx <= 0) return
        headerScrollView?.maxHeightPx = ((containerHeightPx * HEADER_MAX_HEIGHT_PERCENT) / 100).coerceAtLeast(1)
    }

    private fun handleHeaderScrollKeyDown(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> handleDpadUp()
            KeyEvent.KEYCODE_DPAD_DOWN -> handleDpadDown()
            else -> false
        }

    private fun handleDpadUp(): Boolean {
        val controller = headerScrollController ?: return false
        if (controller.isFocused()) {
            return controller.handleDpadUpWhenFocused()
        }
        if (isFirstOptionFocused()) {
            if (controller.canScroll()) {
                controller.focus()
            }
            return true
        }
        return false
    }

    private fun handleDpadDown(): Boolean {
        val controller = headerScrollController ?: return false
        if (!controller.isFocused()) return false
        return controller.handleDpadDownWhenFocused {
            focusFirstOption()
            true
        }
    }

    private fun isFirstOptionFocused(): Boolean {
        val rv = recyclerView ?: return false
        val focused = currentFocus ?: window?.decorView?.findFocus() ?: return false
        val vh = rv.findContainingViewHolder(focused) ?: return false
        return vh.adapterPosition == 0
    }

    private fun focusFirstOption(): Boolean {
        val rv = recyclerView ?: return false
        val firstItem = rv.findViewHolderForAdapterPosition(0)?.itemView ?: return false
        return firstItem.requestFocus()
    }

    companion object {
        private const val PAGE_SIZE = 9
        private const val HEADER_MAX_HEIGHT_PERCENT = 45
    }

    inner class MenuAdapter : RecyclerView.Adapter<MenuAdapter.OptionViewHolder>() {
        override fun onCreateViewHolder(
            parent: ViewGroup,
            viewType: Int,
        ): OptionViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.dialog_option_item, parent, false)
            return OptionViewHolder(view)
        }

        override fun onBindViewHolder(
            holder: OptionViewHolder,
            position: Int,
        ) {
            val opt = visibleOptions[position]
            if (opt.isInteractive) {
                holder.tvShortcut.text = "${position + 1}."
                holder.tvShortcut.visibility = View.VISIBLE
            } else {
                holder.tvShortcut.text = ""
                holder.tvShortcut.visibility = View.GONE
            }
            holder.tvLabel.text = opt.title
            holder.tvLabel.setTextColor(resolveOptionTextColor(opt.isDestructive))
            val descriptionPrefix = if (opt.isInteractive) "${position + 1}. " else ""
            if (opt.singleLineTitle) {
                holder.tvLabel.maxLines = 1
                holder.tvLabel.ellipsize = TextUtils.TruncateAt.END
            } else {
                holder.tvLabel.maxLines = Int.MAX_VALUE
                holder.tvLabel.ellipsize = null
            }
            if (opt.subtitle.isNotBlank()) {
                holder.tvSubtitle?.text = opt.subtitle
                holder.tvSubtitle?.visibility = View.VISIBLE
            } else {
                holder.tvSubtitle?.text = ""
                holder.tvSubtitle?.visibility = View.GONE
            }
            if (opt.trailingLabel.isNotBlank()) {
                holder.tvTrailing?.text = opt.trailingLabel
                holder.tvTrailing?.setTextColor(
                    ThemeApplier.resolveColor(
                        context,
                        if (opt.trailingActive) R.attr.tfFocus else R.attr.tfTextSecondary,
                    ),
                )
                holder.tvTrailing?.visibility = View.VISIBLE
            } else {
                holder.tvTrailing?.text = ""
                holder.tvTrailing?.visibility = View.GONE
            }
            holder.itemView.contentDescription =
                buildList {
                    add("$descriptionPrefix${opt.title}")
                    if (opt.subtitle.isNotBlank()) add(opt.subtitle)
                    if (opt.trailingLabel.isNotBlank()) add(opt.trailingLabel)
                }.joinToString(", ")
            holder.itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val focusedOpt = visibleOptions.getOrNull(holder.adapterPosition) ?: opt
                    updateCenterSoftkeyForOption(focusedOpt)
                }
            }
            if (holder.itemView.isFocused) {
                updateCenterSoftkeyForOption(opt)
            }
            holder.itemView.setOnClickListener {
                val pos = holder.adapterPosition.takeIf { it in visibleOptions.indices } ?: position
                triggerOption(visibleOptions[pos], pos)
            }
        }

        private fun resolveOptionTextColor(isDestructive: Boolean): Int =
            ThemeApplier.resolveColor(
                context,
                if (isDestructive) R.attr.tfTextError else R.attr.tfTextPrimary,
            )

        override fun getItemCount(): Int = visibleOptions.size

        inner class OptionViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvShortcut: TextView = view.findViewById(R.id.tv_option_shortcut)
            val tvLabel: TextView = view.findViewById(R.id.tv_option_label)
            val tvSubtitle: TextView? = view.findViewById(R.id.tv_option_subtitle)
            val tvTrailing: TextView? = view.findViewById(R.id.tv_option_trailing)
        }
    }
}
