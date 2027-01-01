package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.UiText

@Suppress("LongParameterList")
data class MenuOption(
    val id: Int,
    val title: String,
    val isDestructive: Boolean = false,
    val subtitle: String = "",
    val centerSoftkeyLabel: String? = null,
    val titleText: UiText? = null,
    val subtitleText: UiText? = null,
    val centerSoftkeyText: UiText? = null,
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
        titleText = null,
        subtitleText = null,
        centerSoftkeyText = null,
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

    constructor(
        id: Int,
        title: UiText,
        isDestructive: Boolean = false,
        subtitle: String = "",
        centerSoftkeyLabel: String? = null,
        isInteractive: Boolean = true,
        dismissOnSelect: Boolean? = null,
        trailingLabel: String = "",
        trailingActive: Boolean = false,
        singleLineTitle: Boolean = false,
        requiresConfirmation: Boolean = false,
        confirmTitle: String? = null,
        confirmMessage: String? = null,
        confirmLabel: String? = null,
        action: () -> Unit,
    ) : this(
        id = id,
        title = "",
        isDestructive = isDestructive,
        subtitle = subtitle,
        centerSoftkeyLabel = centerSoftkeyLabel,
        titleText = title,
        subtitleText = null,
        centerSoftkeyText = null,
        isInteractive = isInteractive,
        dismissOnSelect = dismissOnSelect,
        trailingLabel = trailingLabel,
        trailingActive = trailingActive,
        singleLineTitle = singleLineTitle,
        requiresConfirmation = requiresConfirmation,
        confirmTitle = confirmTitle,
        confirmMessage = confirmMessage,
        confirmLabel = confirmLabel,
        action = action,
    )

    constructor(
        id: Int,
        title: UiText,
        action: () -> Unit,
    ) : this(
        id = id,
        title = title,
        isDestructive = false,
        subtitle = "",
        centerSoftkeyLabel = null,
        action = action,
    )

    constructor(
        id: Int,
        @StringRes titleRes: Int,
        isDestructive: Boolean = false,
        action: () -> Unit,
    ) : this(
        id = id,
        title = UiText.resource(titleRes),
        isDestructive = isDestructive,
        action = action,
    )

    fun resolveTitle(context: Context): String = titleText?.resolve(context) ?: title

    fun resolveSubtitle(context: Context): String = subtitleText?.resolve(context) ?: subtitle

    fun resolveCenterSoftkeyLabel(context: Context): String? = centerSoftkeyText?.resolve(context) ?: centerSoftkeyLabel
}

class OptionsMenuDialog(
    context: Context,
    private var title: String,
    options: List<MenuOption>,
    initialPage: Int = 0,
    private val onCancel: (() -> Unit)? = null,
    private val dismissOnSelect: Boolean = true,
    private val centerSoftkeyLabel: String =
        context.getString(if (dismissOnSelect) R.string.softkey_select else R.string.softkey_toggle),
    private var leftLabel: String = "",
    private var onLeft: (() -> Unit)? = null,
) : BaseDialog(context) {
    private var options: List<MenuOption> = resolveOptions(options)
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

    fun setLeftSoftkey(
        label: String,
        action: (() -> Unit)?,
    ) {
        leftLabel = label
        onLeft = action
        if (isShowing) {
            applySoftkeys()
        }
    }

    private fun resolveOptions(raw: List<MenuOption>): List<MenuOption> =
        raw.map { opt ->
            if (opt.titleText == null && opt.subtitleText == null && opt.centerSoftkeyText == null) {
                opt
            } else {
                opt.copy(
                    title = opt.resolveTitle(context),
                    subtitle = opt.resolveSubtitle(context),
                    centerSoftkeyLabel = opt.resolveCenterSoftkeyLabel(context),
                )
            }
        }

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
        focusPosition: Int? = null,
    ) {
        val rv = recyclerView
        val savedPosition =
            focusPosition ?: if (preserveFocus && rv != null) {
                val focused = currentFocus ?: window?.decorView?.findFocus()
                val vh = focused?.let { rv.findContainingViewHolder(it) }
                vh?.adapterPosition?.takeIf { it >= 0 }
            } else {
                null
            }
        if (newTitle != null) {
            title = newTitle
        }
        options = resolveOptions(newOptions)
        currentPage = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        if (isShowing) {
            applySoftkeys()
            updatePage(
                focusPosition = savedPosition,
                resetHeaderScroll = !preserveFocus,
                preserveScrollIfVisible = preserveFocus,
            )
        }
    }

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    private fun updatePage(
        focusPosition: Int? = null,
        resetHeaderScroll: Boolean = true,
        preserveScrollIfVisible: Boolean = false,
    ) {
        findViewById<TextView>(R.id.tv_menu_title)?.text =
            if (pageCount > 1) {
                context.getString(R.string.options_menu_title_paged, title, currentPage + 1, pageCount)
            } else {
                title
            }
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
            scrollAndFocusOption(rv, targetPos, preserveScrollIfVisible = preserveScrollIfVisible)
        }
    }

    private fun buildMenuHintText(): String {
        val hasInteractive = visibleOptions.any { it.isInteractive }
        if (!hasInteractive && leftLabel.isBlank() && pageCount <= 1) {
            return context.getString(R.string.options_menu_hint_cancel)
        }
        val actionHint =
            hintActionLabel ?: context.getString(if (dismissOnSelect) R.string.softkey_select else R.string.softkey_toggle)
        val leftHint =
            if (leftLabel.isNotBlank()) {
                context.getString(R.string.options_menu_hint_left, leftLabel)
            } else {
                ""
            }
        val pageHint = if (pageCount > 1) context.getString(R.string.options_menu_hint_pages) else ""
        val backLabel = context.getString(R.string.softkey_back)
        return context.getString(R.string.options_menu_hint_format, pageHint, actionHint, leftHint, backLabel)
    }

    private fun defaultFocusPosition(): Int = visibleOptions.indexOfFirst { it.isInteractive }.takeIf { it >= 0 } ?: 0

    private fun resolveCenterSoftkeyLabel(option: MenuOption?): String =
        when {
            option == null -> centerSoftkeyLabel
            !option.isInteractive -> ""
            else -> option.resolveCenterSoftkeyLabel(context) ?: centerSoftkeyLabel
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
        applySoftkeys(focusIndex = initialFocusOnPage)
    }

    private fun applySoftkeys(focusIndex: Int? = null) {
        val rv = recyclerView
        val centerOption =
            if (focusIndex != null) {
                visibleOptions.getOrNull(focusIndex)
            } else {
                getFocusedOption()
            }
        setupSoftkeys(
            left = leftLabel,
            center = resolveCenterSoftkeyLabel(centerOption),
            right = context.getString(R.string.softkey_back),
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
                // Dismiss first (slice 1014): onCancel often re-shows
                // the parent menu, which the stack guard must admit.
                dismiss()
                onCancel?.invoke()
            },
        )
    }

    override fun handleBackPress() {
        dismiss()
        onCancel?.invoke()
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
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(context)
        if (handlePaginationKeyDown(keyCode, event, shortcutsEnabled)) {
            return true
        }
        if (shortcutsEnabled && handleDigitSelectionKeyDown(keyCode, event)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handlePaginationKeyDown(
        keyCode: Int,
        event: KeyEvent,
        shortcutsEnabled: Boolean,
    ): Boolean {
        val isNextPageKey = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_POUND)
        val isPrevPageKey = keyCode == KeyEvent.KEYCODE_DPAD_LEFT || (shortcutsEnabled && keyCode == KeyEvent.KEYCODE_STAR)
        if (pageCount <= 1 || (!isNextPageKey && !isPrevPageKey)) return false
        if (event.repeatCount == 0) {
            val step = if (isNextPageKey) 1 else -1
            currentPage = (currentPage + step + pageCount) % pageCount
            updatePage()
        }
        return true
    }

    private fun handleDigitSelectionKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode !in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) return false
        if (event.repeatCount > 0) return true
        val index = keyCode - KeyEvent.KEYCODE_1
        if (index !in visibleOptions.indices) return false
        triggerOption(visibleOptions[index], index)
        return true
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
        scrollAndFocusOption(rv, optionIndex, preserveScrollIfVisible = true)
    }

    private fun scrollAndFocusOption(
        rv: RecyclerView,
        targetPos: Int,
        preserveScrollIfVisible: Boolean = false,
    ) {
        if (visibleOptions.isEmpty()) return
        val clampedPos = targetPos.coerceIn(0, visibleOptions.lastIndex)
        val layoutManager = rv.layoutManager as? LinearLayoutManager
        val isAlreadyCompletelyVisible =
            preserveScrollIfVisible &&
                layoutManager != null &&
                run {
                    val firstVisible = layoutManager.findFirstCompletelyVisibleItemPosition()
                    val lastVisible = layoutManager.findLastCompletelyVisibleItemPosition()
                    firstVisible != RecyclerView.NO_POSITION && clampedPos in firstVisible..lastVisible
                }
        if (!isAlreadyCompletelyVisible) {
            rv.scrollToPosition(clampedPos)
        }
        val focused = rv.findViewHolderForAdapterPosition(clampedPos)?.itemView?.requestFocus() == true
        if (!focused) {
            rv.post {
                if (isShowing) {
                    rv.findViewHolderForAdapterPosition(clampedPos)?.itemView?.requestFocus()
                }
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
        private const val DISABLED_OPTION_ALPHA = 0.5f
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
            val resolvedTitle = opt.resolveTitle(context)
            val resolvedSubtitle = opt.resolveSubtitle(context)
            if (opt.isInteractive) {
                holder.tvShortcut.text = context.getString(R.string.options_menu_shortcut_format, position + 1)
                holder.tvShortcut.visibility = View.VISIBLE
            } else {
                holder.tvShortcut.text = ""
                holder.tvShortcut.visibility = View.GONE
            }
            holder.tvLabel.text = resolvedTitle
            holder.tvLabel.setTextColor(resolveOptionTextColor(opt.isDestructive, opt.isInteractive))
            holder.itemView.alpha = if (opt.isInteractive) 1f else DISABLED_OPTION_ALPHA
            if (opt.singleLineTitle) {
                holder.tvLabel.maxLines = 1
                holder.tvLabel.ellipsize = TextUtils.TruncateAt.END
            } else {
                holder.tvLabel.maxLines = Int.MAX_VALUE
                holder.tvLabel.ellipsize = null
            }
            if (resolvedSubtitle.isNotBlank()) {
                holder.tvSubtitle?.text = resolvedSubtitle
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
                    if (opt.isInteractive) {
                        add(context.getString(R.string.options_menu_item_cd, position + 1, resolvedTitle))
                    } else {
                        add(resolvedTitle)
                    }
                    if (resolvedSubtitle.isNotBlank()) add(resolvedSubtitle)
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

        private fun resolveOptionTextColor(
            isDestructive: Boolean,
            isInteractive: Boolean,
        ): Int =
            ThemeApplier.resolveColor(
                context,
                when {
                    isDestructive -> R.attr.tfTextError
                    !isInteractive -> R.attr.tfTextSecondary
                    else -> R.attr.tfTextPrimary
                },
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
