// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatFolderRules
import com.teleflip.app.telegram.TelegramManager

/**
 * Dedicated keypad-first Chat Folders Manager dialog extending [BaseDialog].
 *
 * Supports creating, renaming, editing category/exclusion rules and individual
 * chat inclusions/exclusions, reordering, and deleting custom folders using
 * only the 5-way D-pad, softkeys, and physical multi-tap keypad.
 */
@Suppress("TooManyFunctions")
class ChatFoldersDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val startInCreateMode: Boolean = false,
    private val initialIncludedChatId: Long? = null,
    private val onFoldersChanged: (() -> Unit)? = null,
    private val onRequestDeleteFolder: ((Int, String) -> Unit)? = null,
    private val isFolderHidden: (Int) -> Boolean = { false },
) : BaseDialog(context) {
    private enum class Mode {
        LIST,
        EDITOR,
        CHAT_PICKER,
    }

    private var mode: Mode = Mode.LIST
    private var editingFolderId: Int = 0
    private var editingPinnedIds: List<Long> = emptyList()
    private var editingColorId: Int = -1
    private var editingIconName: String = ""
    private var editingIsShareable: Boolean = false
    private var editingRules: ChatFolderRules = ChatFolderRules()
    private val editingIncludedIds = linkedSetOf<Long>()
    private val editingExcludedIds = linkedSetOf<Long>()
    private var pickingIncludedChats: Boolean = true
    private var isSaving: Boolean = false

    private var titleEngine: KeypadInputEngine? = null
    private var etTitle: EditText? = null
    private var tvTitle: TextView? = null
    private var tvInputMode: TextView? = null
    private var tvError: TextView? = null
    private var scrollView: ScrollView? = null

    private var listSection: View? = null
    private var editorSection: View? = null
    private var pickerSection: View? = null
    private var foldersContainer: LinearLayout? = null
    private var pickerContainer: LinearLayout? = null
    private var tvEmpty: TextView? = null
    private var tvPickerHeading: TextView? = null

    private var btnNewFolder: Button? = null
    private var btnClose: Button? = null
    private var btnRuleContacts: Button? = null
    private var btnRuleNonContacts: Button? = null
    private var btnRuleGroups: Button? = null
    private var btnRuleChannels: Button? = null
    private var btnRuleBots: Button? = null
    private var btnRuleExclMuted: Button? = null
    private var btnRuleExclRead: Button? = null
    private var btnRuleExclArchived: Button? = null
    private var btnIncludedChats: Button? = null
    private var btnExcludedChats: Button? = null
    private var btnSave: Button? = null
    private var btnDelete: Button? = null
    private var btnCancel: Button? = null
    private var btnPickerDone: Button? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_chat_folders)
        bindViews()
        setupTitleInput()
        bindListListeners()
        bindEditorListeners()
        bindPickerListeners()

        if (startInCreateMode) {
            openEditor(null)
        } else {
            showListMode()
        }
    }

    private fun bindViews() {
        tvTitle = findViewById(R.id.tv_folders_dialog_title)
        tvInputMode = findViewById(R.id.tv_folder_input_mode)
        tvError = findViewById(R.id.tv_folder_error)
        scrollView = findViewById(R.id.scroll_chat_folders)
        listSection = findViewById(R.id.layout_folders_list_section)
        editorSection = findViewById(R.id.layout_folder_editor_section)
        pickerSection = findViewById(R.id.layout_folder_chat_picker_section)
        foldersContainer = findViewById(R.id.layout_folders_container)
        pickerContainer = findViewById(R.id.layout_chat_picker_container)
        tvEmpty = findViewById(R.id.tv_folders_empty)
        tvPickerHeading = findViewById(R.id.tv_chat_picker_heading)

        btnNewFolder = findViewById(R.id.btn_folder_new)
        btnClose = findViewById(R.id.btn_folders_close)
        etTitle = findViewById<LabeledInputView>(R.id.liv_folder_title)?.editText
        btnRuleContacts = findViewById(R.id.btn_rule_contacts)
        btnRuleNonContacts = findViewById(R.id.btn_rule_non_contacts)
        btnRuleGroups = findViewById(R.id.btn_rule_groups)
        btnRuleChannels = findViewById(R.id.btn_rule_channels)
        btnRuleBots = findViewById(R.id.btn_rule_bots)
        btnRuleExclMuted = findViewById(R.id.btn_rule_exclude_muted)
        btnRuleExclRead = findViewById(R.id.btn_rule_exclude_read)
        btnRuleExclArchived = findViewById(R.id.btn_rule_exclude_archived)
        btnIncludedChats = findViewById(R.id.btn_folder_included_chats)
        btnExcludedChats = findViewById(R.id.btn_folder_excluded_chats)
        btnSave = findViewById(R.id.btn_folder_save)
        btnDelete = findViewById(R.id.btn_folder_delete)
        btnCancel = findViewById(R.id.btn_folder_cancel)
        btnPickerDone = findViewById(R.id.btn_chat_picker_done)
    }

    private fun setupTitleInput() {
        val field = etTitle ?: return
        field.filters = arrayOf(InputFilter.LengthFilter(ChatFolderPolicy.MAX_FOLDER_TITLE_LENGTH))
        titleEngine =
            KeypadInputEngine(
                editText = field,
                modeIndicator = tvInputMode,
                timeoutMs = timeoutMs,
                onSymbolRequested = {
                    SymbolsDialog(context) { sym -> titleEngine?.insertSymbol(sym) }.show()
                },
            )
    }

    private fun bindListListeners() {
        btnNewFolder?.setOnClickListener { openEditor(null) }
        btnClose?.setOnClickListener { dismiss() }
    }

    private fun bindEditorListeners() {
        btnRuleContacts?.setOnClickListener {
            editingRules = editingRules.copy(includeContacts = !editingRules.includeContacts)
            updateEditorLabels()
        }
        btnRuleNonContacts?.setOnClickListener {
            editingRules = editingRules.copy(includeNonContacts = !editingRules.includeNonContacts)
            updateEditorLabels()
        }
        btnRuleGroups?.setOnClickListener {
            editingRules = editingRules.copy(includeGroups = !editingRules.includeGroups)
            updateEditorLabels()
        }
        btnRuleChannels?.setOnClickListener {
            editingRules = editingRules.copy(includeChannels = !editingRules.includeChannels)
            updateEditorLabels()
        }
        btnRuleBots?.setOnClickListener {
            editingRules = editingRules.copy(includeBots = !editingRules.includeBots)
            updateEditorLabels()
        }
        btnRuleExclMuted?.setOnClickListener {
            editingRules = editingRules.copy(excludeMuted = !editingRules.excludeMuted)
            updateEditorLabels()
        }
        btnRuleExclRead?.setOnClickListener {
            editingRules = editingRules.copy(excludeRead = !editingRules.excludeRead)
            updateEditorLabels()
        }
        btnRuleExclArchived?.setOnClickListener {
            editingRules = editingRules.copy(excludeArchived = !editingRules.excludeArchived)
            updateEditorLabels()
        }
        btnIncludedChats?.setOnClickListener { openChatPicker(included = true) }
        btnExcludedChats?.setOnClickListener { openChatPicker(included = false) }
        btnSave?.setOnClickListener { saveCurrentFolder() }
        btnDelete?.setOnClickListener { deleteEditingFolder() }
        btnCancel?.setOnClickListener { handleBackNavigation() }
    }

    private fun bindPickerListeners() {
        btnPickerDone?.setOnClickListener { returnFromChatPicker() }
    }

    internal fun commitTitleInput() {
        titleEngine?.commitCurrentChar()
    }

    private fun showListMode() {
        commitTitleInput()
        clearDialogError()
        mode = Mode.LIST
        tvTitle?.text = "📁 Chat Folders"
        tvInputMode?.visibility = View.GONE
        listSection?.visibility = View.VISIBLE
        editorSection?.visibility = View.GONE
        pickerSection?.visibility = View.GONE
        renderFolderList()
        updateSoftkeys()
        scrollView?.scrollTo(0, 0)
        btnNewFolder?.post { btnNewFolder?.requestFocus() }
    }

    private fun renderFolderList(focusTarget: ListFocusTarget? = null) {
        val container = foldersContainer ?: return
        container.removeAllViews()
        val folders = telegramManager.chatFolders.value.filterNot { isFolderHidden(it.id) }
        tvEmpty?.visibility = if (folders.isEmpty()) View.VISIBLE else View.GONE

        val rows =
            folders.mapIndexed { index, folder ->
                buildFolderRow(folder, index, folders.size).also { row ->
                    container.addView(row.card)
                }
            }
        if (focusTarget != null) {
            resolveListFocusTarget(rows, focusTarget, btnNewFolder)?.requestFocus()
        }
    }

    private fun buildFolderRow(
        folder: ChatFolderModel,
        index: Int,
        totalCount: Int,
    ): FolderRowViews {
        val density = context.resources.displayMetrics.density
        val pad = (6 * density).toInt()
        val card =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = (8 * density).toInt() }
            }

        val summary = ChatFolderPolicy.summarizeRules(folder)
        val editBtn =
            Button(context).apply {
                text = "📁 ${folder.title}\n$summary"
                textSize = 14f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(pad, pad, pad, pad)
                setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                setBackgroundResource(R.drawable.bg_item_selector)
                isFocusable = true
                isFocusableInTouchMode = true
                contentDescription = "Edit folder ${folder.title}"
                setOnClickListener { openEditor(folder) }
            }
        card.addView(editBtn)

        val actionsRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams =
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = (2 * density).toInt() }
            }

        val upBtn =
            buildActionButton(context, "▲ Up", enabled = index > 0, desc = "Move ${folder.title} up") {
                moveFolder(index, index - 1)
            }
        val downBtn =
            buildActionButton(context, "▼ Down", enabled = index < totalCount - 1, desc = "Move ${folder.title} down") {
                moveFolder(index, index + 1)
            }
        actionsRow.addView(upBtn)
        actionsRow.addView(downBtn)
        actionsRow.addView(
            buildActionButton(
                context,
                "✕ Delete",
                enabled = true,
                isDestructive = true,
                desc = "Delete folder ${folder.title}",
            ) {
                deleteFolderFromList(folder, index)
            },
        )
        card.addView(actionsRow)
        return FolderRowViews(folder.id, card, editBtn, upBtn, downBtn)
    }

    private fun moveFolder(
        fromIndex: Int,
        toIndex: Int,
    ) {
        val current = telegramManager.chatFolders.value
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        val direction = if (toIndex < fromIndex) ReorderDirection.UP else ReorderDirection.DOWN
        val reordered = current.toMutableList()
        val moved = reordered.removeAt(fromIndex)
        reordered.add(toIndex, moved)
        telegramManager.reorderChatFolders(reordered.map { it.id }) { ok, err ->
            if (!ok) {
                showDialogError(err ?: "Could not reorder folders")
            } else {
                clearDialogError()
                renderFolderList(ListFocusTarget.Reordered(moved.id, direction))
                onFoldersChanged?.invoke()
                StatusMessageDispatcher.showStatus(context, "Moved '${moved.title}'", isError = false)
            }
        }
    }

    private fun deleteFolderFromList(
        folder: ChatFolderModel,
        deletedIndex: Int,
    ) {
        confirmDeleteFolder(folder.id, folder.title, deletedIndex)
    }

    private fun confirmDeleteFolder(
        folderId: Int,
        folderTitle: String,
        deletedIndex: Int? = null,
    ) {
        val cleanTitle = folderTitle.trim().ifBlank { "folder" }
        val spec = ChatDeletionPolicy.buildDeleteFolderSpec(cleanTitle)
        DestructiveActionDialog(
            context = context,
            spec = spec,
            onConfirm = {
                val undoRequest = onRequestDeleteFolder
                if (undoRequest != null) {
                    dismiss()
                    undoRequest(folderId, cleanTitle)
                } else {
                    isSaving = true
                    telegramManager.deleteChatFolder(folderId) { ok, err ->
                        isSaving = false
                        if (!ok) {
                            showDialogError(err ?: "Could not delete folder")
                        } else {
                            clearDialogError()
                            onFoldersChanged?.invoke()
                            StatusMessageDispatcher.showStatus(
                                context,
                                "Deleted folder '$cleanTitle' (chats kept)",
                                isError = false,
                            )
                            if (mode == Mode.EDITOR) {
                                showListMode()
                            } else {
                                renderFolderList(ListFocusTarget.DeletedAt(deletedIndex ?: 0))
                            }
                        }
                    }
                }
            },
        ).show()
    }

    private fun openEditor(folder: ChatFolderModel?) {
        clearDialogError()
        mode = Mode.EDITOR
        editingFolderId = folder?.id ?: 0
        editingPinnedIds = folder?.pinnedChatIds.orEmpty()
        editingColorId = folder?.colorId ?: -1
        editingIconName = folder?.iconName.orEmpty()
        editingIsShareable = folder?.isShareable ?: false
        editingRules = folder?.rules ?: ChatFolderRules()
        editingIncludedIds.clear()
        if (folder != null) {
            editingIncludedIds.addAll(folder.includedChatIds)
        } else if (initialIncludedChatId != null) {
            editingIncludedIds.add(initialIncludedChatId)
        }
        editingExcludedIds.clear()
        if (folder != null) {
            editingExcludedIds.addAll(folder.excludedChatIds)
        }

        tvTitle?.text = if (editingFolderId > 0) "✏ Edit Folder" else "➕ New Folder"
        tvInputMode?.visibility = View.VISIBLE
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.VISIBLE
        pickerSection?.visibility = View.GONE
        btnDelete?.visibility = if (editingFolderId > 0) View.VISIBLE else View.GONE

        etTitle?.setText(folder?.title.orEmpty())
        etTitle?.setSelection(etTitle?.text?.length ?: 0)
        updateEditorLabels()
        updateSoftkeys()
        scrollView?.scrollTo(0, 0)
        etTitle?.post { etTitle?.requestFocus() }
    }

    private fun updateEditorLabels() {
        btnRuleContacts?.text = toggleLabel(editingRules.includeContacts, "Contacts")
        btnRuleNonContacts?.text = toggleLabel(editingRules.includeNonContacts, "Non-Contacts")
        btnRuleGroups?.text = toggleLabel(editingRules.includeGroups, "Groups")
        btnRuleChannels?.text = toggleLabel(editingRules.includeChannels, "Channels")
        btnRuleBots?.text = toggleLabel(editingRules.includeBots, "Bots")
        btnRuleExclMuted?.text = toggleLabel(editingRules.excludeMuted, "Exclude Muted Chats")
        btnRuleExclRead?.text = toggleLabel(editingRules.excludeRead, "Exclude Read Chats")
        btnRuleExclArchived?.text = toggleLabel(editingRules.excludeArchived, "Exclude Archived Chats")
        btnIncludedChats?.text = "➕ Included Chats (${editingIncludedIds.size})"
        btnExcludedChats?.text = "🚫 Excluded Chats (${editingExcludedIds.size})"
    }

    private fun toggleLabel(
        checked: Boolean,
        label: String,
    ): String = if (checked) "☑ $label" else "☐ $label"

    private fun openChatPicker(included: Boolean) {
        commitTitleInput()
        clearDialogError()
        pickingIncludedChats = included
        mode = Mode.CHAT_PICKER
        tvTitle?.text = if (included) "➕ Included Chats" else "🚫 Excluded Chats"
        tvInputMode?.visibility = View.GONE
        tvPickerHeading?.text =
            if (included) {
                "Toggle chats to always include:"
            } else {
                "Toggle chats to always exclude:"
            }
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.GONE
        pickerSection?.visibility = View.VISIBLE
        renderChatPicker()
        updateSoftkeys()
        scrollView?.scrollTo(0, 0)
        val first = pickerContainer?.getChildAt(0) ?: btnPickerDone
        first?.post { first.requestFocus() }
    }

    private fun renderChatPicker() {
        val container = pickerContainer ?: return
        container.removeAllViews()
        val chats = telegramManager.chats.value
        val density = context.resources.displayMetrics.density
        if (chats.isEmpty()) {
            container.addView(
                TextView(context).apply {
                    text = "No chats loaded yet."
                    setTextColor(resolveThemeColor(R.attr.tfTextSecondary))
                    textSize = 13f
                },
            )
            return
        }
        val targetSet = if (pickingIncludedChats) editingIncludedIds else editingExcludedIds
        val oppositeSet = if (pickingIncludedChats) editingExcludedIds else editingIncludedIds
        chats.forEach { chat ->
            val btn =
                Button(context).apply {
                    text = toggleLabel(chat.id in targetSet, chat.title)
                    textSize = 14f
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                    setBackgroundResource(R.drawable.bg_item_selector)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    layoutParams =
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            (38 * density).toInt(),
                        ).apply { bottomMargin = (4 * density).toInt() }
                    setOnClickListener {
                        if (chat.id in targetSet) {
                            targetSet.remove(chat.id)
                        } else {
                            targetSet.add(chat.id)
                            oppositeSet.remove(chat.id)
                        }
                        text = toggleLabel(chat.id in targetSet, chat.title)
                    }
                }
            container.addView(btn)
        }
    }

    private fun returnFromChatPicker() {
        mode = Mode.EDITOR
        tvTitle?.text = if (editingFolderId > 0) "✏ Edit Folder" else "➕ New Folder"
        tvInputMode?.visibility = View.VISIBLE
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.VISIBLE
        pickerSection?.visibility = View.GONE
        updateEditorLabels()
        updateSoftkeys()
        val targetBtn = if (pickingIncludedChats) btnIncludedChats else btnExcludedChats
        targetBtn?.post { targetBtn.requestFocus() }
    }

    private fun saveCurrentFolder() {
        if (isSaving) return
        commitTitleInput()
        val cleanTitle = etTitle?.text?.toString()?.trim().orEmpty()
        val candidate =
            ChatFolderModel(
                id = editingFolderId,
                title = cleanTitle,
                includedChatIds = editingIncludedIds.toSet(),
                excludedChatIds = editingExcludedIds.toSet(),
                pinnedChatIds = editingPinnedIds.filterNot { it in editingExcludedIds },
                rules = editingRules,
                colorId = editingColorId,
                iconName = editingIconName,
                isShareable = editingIsShareable,
            )
        val validationError = ChatFolderPolicy.validateForSave(candidate)
        if (validationError != null) {
            val target = if (cleanTitle.isEmpty()) etTitle else btnRuleContacts
            showDialogError(validationError, target)
            return
        }
        clearDialogError()
        isSaving = true
        if (editingFolderId > 0) {
            telegramManager.editChatFolder(candidate) { ok, err ->
                isSaving = false
                if (!ok) {
                    showDialogError(err ?: "Could not save folder")
                } else {
                    onFoldersChanged?.invoke()
                    StatusMessageDispatcher.showStatus(context, "Saved folder '${candidate.title}'", isError = false)
                    if (startInCreateMode) dismiss() else showListMode()
                }
            }
        } else {
            telegramManager.createChatFolder(candidate) { created, err ->
                isSaving = false
                if (created == null) {
                    showDialogError(err ?: "Could not create folder")
                } else {
                    onFoldersChanged?.invoke()
                    StatusMessageDispatcher.showStatus(context, "Created folder '${created.title}'", isError = false)
                    if (startInCreateMode) dismiss() else showListMode()
                }
            }
        }
    }

    private fun deleteEditingFolder() {
        if (editingFolderId <= 0 || isSaving) return
        commitTitleInput()
        val folderId = editingFolderId
        val title = etTitle?.text?.toString()?.trim().orEmpty().ifBlank { "folder" }
        confirmDeleteFolder(folderId, title)
    }

    private fun handleBackNavigation() {
        commitTitleInput()
        when (mode) {
            Mode.CHAT_PICKER -> returnFromChatPicker()
            Mode.EDITOR -> if (startInCreateMode) dismiss() else showListMode()
            Mode.LIST -> dismiss()
        }
    }

    private fun updateSoftkeys() {
        when (mode) {
            Mode.LIST ->
                setupSoftkeys(
                    left = "New",
                    center = "Select",
                    right = "Close",
                    onLeft = { openEditor(null) },
                    onCenter = { currentFocus?.performClick() },
                    onRight = { dismiss() },
                )
            Mode.EDITOR ->
                setupSoftkeys(
                    left = "Save",
                    center = "Select",
                    right = "Back",
                    onLeft = { saveCurrentFolder() },
                    onCenter = {
                        if (currentFocus === etTitle) {
                            commitTitleInput()
                            btnRuleContacts?.requestFocus()
                        } else {
                            currentFocus?.performClick()
                        }
                    },
                    onRight = { handleBackNavigation() },
                )
            Mode.CHAT_PICKER ->
                setupSoftkeys(
                    left = "Done",
                    center = "Toggle",
                    right = "Back",
                    onLeft = { returnFromChatPicker() },
                    onCenter = { currentFocus?.performClick() },
                    onRight = { returnFromChatPicker() },
                )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        handleBackNavigation()
    }

    override fun dismiss() {
        commitTitleInput()
        super.dismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (mode == Mode.EDITOR && etTitle?.hasFocus() == true) {
            if (isBackOrRightSoftKey(code) || isSoftLeftKey(code)) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (isSoftLeftKey(code)) saveCurrentFolder() else handleBackNavigation()
                }
                return true
            }
            if (titleEngine?.handleKeyEvent(code, event) == true) {
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun resolveThemeColor(attrRes: Int): Int = resolveThemeColor(context, attrRes)
}

private fun resolveThemeColor(
    context: Context,
    attrRes: Int,
): Int {
    val typedValue = android.util.TypedValue()
    context.theme.resolveAttribute(attrRes, typedValue, true)
    return typedValue.data
}

private fun buildActionButton(
    context: Context,
    label: String,
    enabled: Boolean,
    isDestructive: Boolean = false,
    desc: String,
    onClick: () -> Unit,
): Button {
    val density = context.resources.displayMetrics.density
    val colorAttr =
        when {
            !enabled -> R.attr.tfTextSecondary
            isDestructive -> R.attr.tfTextError
            else -> R.attr.tfTextPrimary
        }
    return Button(context).apply {
        text = label
        textSize = 12f
        isEnabled = enabled
        setTextColor(resolveThemeColor(context, colorAttr))
        setBackgroundResource(R.drawable.bg_item_selector)
        isFocusable = enabled
        isFocusableInTouchMode = enabled
        contentDescription = desc
        layoutParams =
            LinearLayout.LayoutParams(0, (34 * density).toInt(), 1f).apply {
                marginEnd = (4 * density).toInt()
            }
        setOnClickListener { onClick() }
    }
}

private enum class ReorderDirection {
    UP,
    DOWN,
}

private sealed class ListFocusTarget {
    data class Reordered(
        val folderId: Int,
        val direction: ReorderDirection,
    ) : ListFocusTarget()

    data class DeletedAt(
        val index: Int,
    ) : ListFocusTarget()
}

private data class FolderRowViews(
    val folderId: Int,
    val card: View,
    val editBtn: Button,
    val upBtn: Button,
    val downBtn: Button,
)

private fun resolveListFocusTarget(
    rows: List<FolderRowViews>,
    focusTarget: ListFocusTarget,
    emptyFallback: View?,
): View? =
    when (focusTarget) {
        is ListFocusTarget.Reordered -> {
            val movedRow = rows.firstOrNull { it.folderId == focusTarget.folderId }
            if (movedRow != null) {
                resolveReorderFocusTarget(movedRow, focusTarget.direction)
            } else {
                rows.firstOrNull()?.editBtn ?: emptyFallback
            }
        }
        is ListFocusTarget.DeletedAt -> {
            if (rows.isEmpty()) {
                emptyFallback
            } else {
                rows[focusTarget.index.coerceIn(0, rows.lastIndex)].editBtn
            }
        }
    }

private fun resolveReorderFocusTarget(
    row: FolderRowViews,
    direction: ReorderDirection,
): View {
    val primary = if (direction == ReorderDirection.UP) row.upBtn else row.downBtn
    val opposite = if (direction == ReorderDirection.UP) row.downBtn else row.upBtn
    return when {
        primary.isEnabled -> primary
        opposite.isEnabled -> opposite
        else -> row.editBtn
    }
}
