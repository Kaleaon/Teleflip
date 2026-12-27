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
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatFolderInviteLinksLabel
import com.teleflip.app.model.ChatFolderInvitePolicy
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatFolderRules
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi

/**
 * Dedicated keypad-first Chat Folders Manager dialog extending [BaseDialog].
 *
 * Supports creating, renaming, editing category/exclusion rules and individual
 * chat inclusions/exclusions, reordering, and deleting custom folders using
 * only the 5-way D-pad, softkeys, and physical multi-tap keypad.
 */
@Suppress("TooManyFunctions", "LargeClass")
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
        SHARE_LINKS,
    }

    private enum class PickerPurpose {
        INCLUDED_CHATS,
        EXCLUDED_CHATS,
        INVITE_LINK_CHATS,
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
    private var pickerPurpose: PickerPurpose = PickerPurpose.INCLUDED_CHATS
    private var isSaving: Boolean = false
    private val shareInviteLinks = mutableListOf<TdApi.ChatFolderInviteLink>()
    private val eligibleShareChatIds = mutableListOf<Long>()
    private val editingLinkChatIds = linkedSetOf<Long>()
    private var editingInviteLinkUrl: String? = null
    private var editingInviteLinkName: String = ""

    private var titleEngine: KeypadInputEngine? = null
    private var etTitle: EditText? = null
    private var tvTitle: TextView? = null
    private var tvInputMode: TextView? = null
    private var tvError: TextView? = null
    private var scrollView: ScrollView? = null

    private var listSection: View? = null
    private var editorSection: View? = null
    private var pickerSection: View? = null
    private var shareLinksSection: View? = null
    private var foldersContainer: LinearLayout? = null
    private var pickerContainer: LinearLayout? = null
    private var shareLinksContainer: LinearLayout? = null
    private var tvEmpty: TextView? = null
    private var tvPickerHeading: TextView? = null
    private var tvShareLinksEmpty: TextView? = null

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
    private var btnShareLinks: Button? = null
    private var btnDelete: Button? = null
    private var btnCancel: Button? = null
    private var btnPickerDone: Button? = null
    private var btnCreateInviteLink: Button? = null
    private var btnShareLinksBack: Button? = null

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
        bindShareLinksListeners()
        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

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
        shareLinksSection = findViewById(R.id.layout_folder_share_links_section)
        foldersContainer = findViewById(R.id.layout_folders_container)
        pickerContainer = findViewById(R.id.layout_chat_picker_container)
        shareLinksContainer = findViewById(R.id.layout_share_links_container)
        tvEmpty = findViewById(R.id.tv_folders_empty)
        tvPickerHeading = findViewById(R.id.tv_chat_picker_heading)
        tvShareLinksEmpty = findViewById(R.id.tv_share_links_empty)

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
        btnShareLinks = findViewById(R.id.btn_folder_share_links)
        btnDelete = findViewById(R.id.btn_folder_delete)
        btnCancel = findViewById(R.id.btn_folder_cancel)
        btnPickerDone = findViewById(R.id.btn_chat_picker_done)
        btnCreateInviteLink = findViewById(R.id.btn_share_link_create)
        btnShareLinksBack = findViewById(R.id.btn_share_links_back)
    }

    private fun setupTitleInput() {
        val field = etTitle ?: return
        field.filters = arrayOf(InputFilter.LengthFilter(ChatFolderPolicy.MAX_FOLDER_TITLE_LENGTH))
        field.setOnFocusChangeListener { _, _ ->
            if (mode == Mode.EDITOR) {
                updateSoftkeys()
            }
        }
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
        btnIncludedChats?.setOnClickListener { openChatPicker(PickerPurpose.INCLUDED_CHATS) }
        btnExcludedChats?.setOnClickListener { openChatPicker(PickerPurpose.EXCLUDED_CHATS) }
        btnSave?.setOnClickListener { saveCurrentFolder() }
        btnShareLinks?.setOnClickListener { openShareLinksMode() }
        btnDelete?.setOnClickListener { deleteEditingFolder() }
        btnCancel?.setOnClickListener { handleBackNavigation() }
    }

    private fun bindPickerListeners() {
        btnPickerDone?.setOnClickListener { confirmChatPicker() }
        btnPickerDone?.setOnFocusChangeListener { _, _ ->
            if (mode == Mode.CHAT_PICKER) {
                updateSoftkeys()
            }
        }
    }

    private fun bindShareLinksListeners() {
        btnCreateInviteLink?.setOnClickListener { startInviteLinkChatSelection(existingLink = null) }
        btnShareLinksBack?.setOnClickListener { returnFromShareLinks() }
    }

    internal fun commitTitleInput() {
        titleEngine?.commitCurrentChar()
    }

    private fun showListMode() {
        commitTitleInput()
        clearShareLinksState()
        clearDialogError()
        mode = Mode.LIST
        tvTitle?.setText(R.string.ui_chatfoldersdialog_chat_folders)
        tvInputMode?.visibility = View.GONE
        listSection?.visibility = View.VISIBLE
        editorSection?.visibility = View.GONE
        pickerSection?.visibility = View.GONE
        shareLinksSection?.visibility = View.GONE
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

        val summary = ChatFolderPolicy.summarizeRules(folder).resolve(context)
        val editBtn =
            Button(context).apply {
                text = context.getString(R.string.ui_chatfoldersdialog_n, folder.title, summary)
                textSize = 14f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(pad, pad, pad, pad)
                setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                setBackgroundResource(R.drawable.bg_item_selector)
                isFocusable = true
                isFocusableInTouchMode = true
                val inviteSpoken = ChatFolderInviteLinksLabel.contentDescription(folder.hasMyInviteLinks)?.resolve(context)
                contentDescription =
                    if (inviteSpoken == null) {
                        "Edit folder ${folder.title}"
                    } else {
                        "Edit folder ${folder.title}, $inviteSpoken"
                    }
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
        shareLinksSection?.visibility = View.GONE
        btnShareLinks?.visibility = if (editingFolderId > 0) View.VISIBLE else View.GONE
        btnDelete?.visibility = if (editingFolderId > 0) View.VISIBLE else View.GONE

        etTitle?.setText(folder?.title.orEmpty())
        etTitle?.setSelection(etTitle?.text?.length ?: 0)
        updateEditorLabels()
        updateSoftkeys()
        scrollView?.scrollTo(0, 0)
        etTitle?.post { etTitle?.requestFocus() }
    }

    private fun updateEditorLabels() {
        updateRuleToggle(btnRuleContacts, editingRules.includeContacts, "Contacts")
        updateRuleToggle(btnRuleNonContacts, editingRules.includeNonContacts, "Non-Contacts")
        updateRuleToggle(btnRuleGroups, editingRules.includeGroups, "Groups")
        updateRuleToggle(btnRuleChannels, editingRules.includeChannels, "Channels")
        updateRuleToggle(btnRuleBots, editingRules.includeBots, "Bots")
        updateRuleToggle(btnRuleExclMuted, editingRules.excludeMuted, "Exclude Muted Chats")
        updateRuleToggle(btnRuleExclRead, editingRules.excludeRead, "Exclude Read Chats")
        updateRuleToggle(btnRuleExclArchived, editingRules.excludeArchived, "Exclude Archived Chats")
        btnIncludedChats?.let { it.text = it.context.getString(R.string.ui_chatfoldersdialog_included_chats, editingIncludedIds.size) }
        btnExcludedChats?.let { it.text = it.context.getString(R.string.ui_chatfoldersdialog_excluded_chats, editingExcludedIds.size) }
    }

    private fun updateRuleToggle(
        button: Button?,
        checked: Boolean,
        label: String,
    ) {
        button ?: return
        button.text = toggleLabel(checked, label)
        AccessibilitySemantics.applyToggle(
            view = button,
            checked = checked,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = label,
        )
    }

    private fun toggleLabel(
        checked: Boolean,
        label: String,
    ): String = if (checked) "☑ $label" else "☐ $label"

    private fun openChatPicker(purpose: PickerPurpose) {
        commitTitleInput()
        clearDialogError()
        pickerPurpose = purpose
        mode = Mode.CHAT_PICKER
        tvTitle?.text =
            when (purpose) {
                PickerPurpose.INCLUDED_CHATS -> "➕ Included Chats"
                PickerPurpose.EXCLUDED_CHATS -> "🚫 Excluded Chats"
                PickerPurpose.INVITE_LINK_CHATS ->
                    if (editingInviteLinkUrl == null) "🔗 Select Chats to Share" else "✏ Edit Link Chats"
            }
        tvInputMode?.visibility = View.GONE
        tvPickerHeading?.text =
            when (purpose) {
                PickerPurpose.INCLUDED_CHATS -> "Toggle chats to always include:"
                PickerPurpose.EXCLUDED_CHATS -> "Toggle chats to always exclude:"
                PickerPurpose.INVITE_LINK_CHATS -> "Toggle eligible chats to include in this invite link:"
            }
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.GONE
        shareLinksSection?.visibility = View.GONE
        pickerSection?.visibility = View.VISIBLE
        renderChatPicker()
        updateSoftkeys()
        scrollView?.scrollTo(0, 0)
        val first = findFirstFocusable(pickerContainer) ?: btnPickerDone
        first?.post { first.requestFocus() }
    }

    private fun renderChatPicker() {
        val container = pickerContainer ?: return
        container.removeAllViews()
        if (pickerPurpose == PickerPurpose.INVITE_LINK_CHATS) {
            renderInviteLinkChatPicker(container)
            return
        }
        val chats = telegramManager.chats.value
        if (chats.isEmpty()) {
            container.addView(
                TextView(context).apply {
                    setText(R.string.ui_chatfoldersdialog_no_chats_loaded_yet)
                    setTextColor(resolveThemeColor(R.attr.tfTextSecondary))
                    textSize = 13f
                },
            )
            return
        }
        val pickingIncluded = pickerPurpose == PickerPurpose.INCLUDED_CHATS
        val targetSet = if (pickingIncluded) editingIncludedIds else editingExcludedIds
        val oppositeSet = if (pickingIncluded) editingExcludedIds else editingIncludedIds
        chats.forEach { chat ->
            val btn =
                Button(context).apply {
                    updateRuleToggle(this, chat.id in targetSet, chat.title)
                    textSize = 14f
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                    setBackgroundResource(R.drawable.bg_item_selector)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    layoutParams = ScalableControls.fullWidthRowLayoutParams(context, bottomMarginDp = 4)
                    ScalableControls.configureScalableButton(
                        button = this,
                        minHeightDp = ScalableControls.COMPACT_38_MIN_HEIGHT_DP,
                    )
                    setOnFocusChangeListener { _, hasFocus ->
                        if (hasFocus && mode == Mode.CHAT_PICKER) {
                            updateSoftkeys()
                        }
                    }
                    setOnClickListener {
                        if (chat.id in targetSet) {
                            targetSet.remove(chat.id)
                        } else {
                            targetSet.add(chat.id)
                            oppositeSet.remove(chat.id)
                        }
                        updateRuleToggle(this, chat.id in targetSet, chat.title)
                    }
                }
            container.addView(btn)
        }
    }

    private fun renderInviteLinkChatPicker(container: LinearLayout) {
        val titleById = telegramManager.chats.value.associate { it.id to it.title }
        eligibleShareChatIds.forEach { chatId ->
            val chatTitle = titleById[chatId]?.ifBlank { null } ?: "Chat #$chatId"
            val btn =
                Button(context).apply {
                    updateRuleToggle(this, chatId in editingLinkChatIds, chatTitle)
                    textSize = 14f
                    gravity = Gravity.START or Gravity.CENTER_VERTICAL
                    setTextColor(resolveThemeColor(R.attr.tfTextPrimary))
                    setBackgroundResource(R.drawable.bg_item_selector)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    layoutParams = ScalableControls.fullWidthRowLayoutParams(context, bottomMarginDp = 4)
                    ScalableControls.configureScalableButton(
                        button = this,
                        minHeightDp = ScalableControls.COMPACT_38_MIN_HEIGHT_DP,
                    )
                    setOnFocusChangeListener { _, hasFocus ->
                        if (hasFocus && mode == Mode.CHAT_PICKER) {
                            updateSoftkeys()
                        }
                    }
                    setOnClickListener {
                        if (!editingLinkChatIds.add(chatId)) {
                            editingLinkChatIds.remove(chatId)
                        }
                        updateRuleToggle(this, chatId in editingLinkChatIds, chatTitle)
                    }
                }
            container.addView(btn)
        }
    }

    private fun confirmChatPicker() {
        if (pickerPurpose == PickerPurpose.INVITE_LINK_CHATS) {
            if (editingLinkChatIds.isEmpty()) {
                showDialogError("Select at least one chat to include in the invite link")
                return
            }
            promptInviteLinkNameAndSave()
            return
        }
        returnFromChatPicker()
    }

    private fun returnFromChatPicker() {
        if (pickerPurpose == PickerPurpose.INVITE_LINK_CHATS) {
            editingLinkChatIds.clear()
            editingInviteLinkUrl = null
            editingInviteLinkName = ""
            showShareLinksSection()
            return
        }
        mode = Mode.EDITOR
        tvTitle?.text = if (editingFolderId > 0) "✏ Edit Folder" else "➕ New Folder"
        tvInputMode?.visibility = View.VISIBLE
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.VISIBLE
        pickerSection?.visibility = View.GONE
        shareLinksSection?.visibility = View.GONE
        updateEditorLabels()
        updateSoftkeys()
        val targetBtn = if (pickerPurpose == PickerPurpose.INCLUDED_CHATS) btnIncludedChats else btnExcludedChats
        targetBtn?.post { targetBtn.requestFocus() }
    }

    private fun openShareLinksMode() {
        if (editingFolderId <= 0 || isSaving) return
        commitTitleInput()
        val snapshot = buildEditingFolderSnapshot()
        val eligibilityIssue = ChatFolderInvitePolicy.checkShareabilityIssue(snapshot)
        if (eligibilityIssue != null) {
            showDialogError(eligibilityIssue, btnShareLinks)
            return
        }
        clearDialogError()
        showShareLinksSection()
        loadShareInviteLinks()
    }

    private fun showShareLinksSection() {
        val folderTitle = currentEditingFolderTitle()
        mode = Mode.SHARE_LINKS
        tvTitle?.let { it.text = it.context.getString(R.string.ui_chatfoldersdialog_share_links, folderTitle) }
        tvInputMode?.visibility = View.GONE
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.GONE
        pickerSection?.visibility = View.GONE
        shareLinksSection?.visibility = View.VISIBLE
        renderShareLinks()
        updateSoftkeys()
        scrollView?.scrollTo(0, 0)
        btnCreateInviteLink?.post { btnCreateInviteLink?.requestFocus() }
    }

    private fun loadShareInviteLinks(focusFirstLinkWhenLoaded: Boolean = false) {
        val focusWasInLinks = isFocusInside(shareLinksContainer)
        tvShareLinksEmpty?.setText(R.string.ui_chatfoldersdialog_loading_invite_links)
        tvShareLinksEmpty?.visibility = View.VISIBLE
        shareLinksContainer?.removeAllViews()
        ensureShareLinksFocus(preferFirstLinkAction = false)
        telegramManager.getChatFolderInviteLinks(editingFolderId) { result ->
            if (!isShowing || mode != Mode.SHARE_LINKS) return@getChatFolderInviteLinks
            result.fold(
                onSuccess = { links ->
                    clearDialogError()
                    shareInviteLinks.clear()
                    shareInviteLinks.addAll(links)
                    renderShareLinks(preferFirstLinkAction = focusFirstLinkWhenLoaded || focusWasInLinks)
                },
                onFailure = { error ->
                    shareInviteLinks.clear()
                    renderShareLinks()
                    showDialogError(ChatFolderInvitePolicy.formatError(error.message), btnCreateInviteLink)
                },
            )
        }
    }

    private fun renderShareLinks(preferFirstLinkAction: Boolean = false) {
        val container = shareLinksContainer ?: return
        container.removeAllViews()
        if (shareInviteLinks.isEmpty()) {
            tvShareLinksEmpty?.setText(R.string.ui_chatfoldersdialog_no_invite_links_yet_create_one_to_share_)
            tvShareLinksEmpty?.visibility = View.VISIBLE
            ensureShareLinksFocus(preferFirstLinkAction = false)
            return
        }
        tvShareLinksEmpty?.visibility = View.GONE
        shareInviteLinks.forEach { link ->
            val card =
                buildShareLinkCard(
                    context = context,
                    link = link,
                    onCopy = { copyFolderInviteLinkToClipboard(context, link.inviteLink.orEmpty()) },
                    onEdit = { startInviteLinkChatSelection(existingLink = link) },
                    onRevoke = { confirmRevokeInviteLink(link) },
                )
            container.addView(card)
        }
        ensureShareLinksFocus(preferFirstLinkAction = preferFirstLinkAction)
    }

    private fun ensureShareLinksFocus(preferFirstLinkAction: Boolean) {
        if (mode != Mode.SHARE_LINKS) return
        val firstLinkAction = findFirstFocusable(shareLinksContainer)
        if (preferFirstLinkAction) {
            (firstLinkAction ?: btnCreateInviteLink)?.requestFocus()
            return
        }
        if (!hasValidShareLinksFocus()) {
            (firstLinkAction ?: btnCreateInviteLink)?.requestFocus()
        }
    }

    private fun hasValidShareLinksFocus(): Boolean {
        val focused = currentFocus ?: return false
        val section = shareLinksSection ?: return false
        return focused.isAttachedToWindow && focused.isShown && isDescendantOf(focused, section)
    }

    private fun isFocusInside(container: View?): Boolean {
        val focused = currentFocus ?: return false
        val target = container ?: return false
        return isDescendantOf(focused, target)
    }

    private fun isDescendantOf(
        view: View,
        ancestor: View,
    ): Boolean {
        var current: View? = view
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent as? View
        }
        return false
    }

    private fun findFirstFocusable(view: View?): View? {
        if (view == null || view.visibility != View.VISIBLE) return null
        if (view.isFocusable && view.isEnabled) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findFirstFocusable(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun startInviteLinkChatSelection(existingLink: TdApi.ChatFolderInviteLink?) {
        if (editingFolderId <= 0 || isSaving) return
        clearDialogError()
        isSaving = true
        telegramManager.getChatsForChatFolderInviteLink(editingFolderId) { result ->
            isSaving = false
            if (!isShowing) return@getChatsForChatFolderInviteLink
            result.fold(
                onSuccess = { chatIds ->
                    if (chatIds.isEmpty()) {
                        showDialogError(ChatFolderInvitePolicy.noShareableChatsMessage(), btnCreateInviteLink)
                        return@fold
                    }
                    eligibleShareChatIds.clear()
                    eligibleShareChatIds.addAll(chatIds)
                    editingInviteLinkUrl = existingLink?.inviteLink
                    editingInviteLinkName = existingLink?.name.orEmpty()
                    editingLinkChatIds.clear()
                    val initialSelected =
                        if (existingLink != null) {
                            existingLink.chatIds?.filter { it in chatIds }.orEmpty()
                        } else {
                            chatIds
                        }
                    editingLinkChatIds.addAll(initialSelected.ifEmpty { chatIds })
                    openChatPicker(PickerPurpose.INVITE_LINK_CHATS)
                },
                onFailure = { error ->
                    showDialogError(ChatFolderInvitePolicy.formatError(error.message), btnCreateInviteLink)
                },
            )
        }
    }

    private fun promptInviteLinkNameAndSave() {
        val existingUrl = editingInviteLinkUrl
        val isEdit = existingUrl != null
        val selectedChatIds = editingLinkChatIds.toLongArray()
        KeypadTextDialog(
            context = context,
            title = if (isEdit) "Edit Invite Link Label (optional)" else "Invite Link Label (optional)",
            initial = editingInviteLinkName,
            timeoutMs = timeoutMs,
            submitLabel = if (isEdit) "Save" else "Create",
            hint = "e.g. Team Onboarding",
            onSubmit = { rawLabel ->
                submitInviteLinkChange(existingUrl, rawLabel.trim(), selectedChatIds)
            },
        ).show()
    }

    private fun submitInviteLinkChange(
        existingUrl: String?,
        label: String,
        chatIds: LongArray,
    ) {
        isSaving = true
        val handleResult: (Result<TdApi.ChatFolderInviteLink>) -> Unit = { result ->
            isSaving = false
            if (isShowing) {
                result.fold(
                    onSuccess = {
                        editingLinkChatIds.clear()
                        editingInviteLinkUrl = null
                        editingInviteLinkName = ""
                        val statusMsg = if (existingUrl == null) "Created invite link" else "Updated invite link"
                        StatusMessageDispatcher.showStatus(context, statusMsg, isError = false)
                        showShareLinksSection()
                        loadShareInviteLinks()
                    },
                    onFailure = { error ->
                        showDialogError(ChatFolderInvitePolicy.formatError(error.message))
                    },
                )
            }
        }
        if (existingUrl == null) {
            telegramManager.createChatFolderInviteLink(editingFolderId, label, chatIds, handleResult)
        } else {
            telegramManager.editChatFolderInviteLink(editingFolderId, existingUrl, label, chatIds, handleResult)
        }
    }

    private fun confirmRevokeInviteLink(link: TdApi.ChatFolderInviteLink) {
        val linkUrl = link.inviteLink.orEmpty()
        if (linkUrl.isBlank() || isSaving) return
        val label = link.name?.trim().orEmpty().ifBlank { ChatFolderInvitePolicy.displayUrl(linkUrl) }
        val spec = buildRevokeFolderInviteLinkSpec(label)
        DestructiveActionDialog(
            context = context,
            spec = spec,
            onConfirm = {
                isSaving = true
                telegramManager.deleteChatFolderInviteLink(editingFolderId, linkUrl) { result ->
                    isSaving = false
                    if (!isShowing) return@deleteChatFolderInviteLink
                    result.fold(
                        onSuccess = {
                            clearDialogError()
                            StatusMessageDispatcher.showStatus(context, "Revoked invite link", isError = false)
                            loadShareInviteLinks(focusFirstLinkWhenLoaded = true)
                        },
                        onFailure = { error ->
                            showDialogError(ChatFolderInvitePolicy.formatError(error.message))
                        },
                    )
                }
            },
        ).show()
    }

    private fun returnFromShareLinks() {
        clearShareLinksState()
        clearDialogError()
        mode = Mode.EDITOR
        tvTitle?.setText(R.string.ui_chatfoldersdialog_edit_folder)
        tvInputMode?.visibility = View.VISIBLE
        listSection?.visibility = View.GONE
        editorSection?.visibility = View.VISIBLE
        pickerSection?.visibility = View.GONE
        shareLinksSection?.visibility = View.GONE
        updateSoftkeys()
        btnShareLinks?.post { btnShareLinks?.requestFocus() }
    }

    private fun clearShareLinksState() {
        shareInviteLinks.clear()
        eligibleShareChatIds.clear()
        editingLinkChatIds.clear()
        editingInviteLinkUrl = null
        editingInviteLinkName = ""
        shareLinksContainer?.removeAllViews()
    }

    private fun currentEditingFolderTitle(): String = etTitle?.text?.toString()?.trim().orEmpty().ifBlank { "Folder" }

    private fun buildEditingFolderSnapshot(): ChatFolderModel =
        ChatFolderModel(
            id = editingFolderId,
            title = etTitle?.text?.toString()?.trim().orEmpty(),
            includedChatIds = editingIncludedIds.toSet(),
            excludedChatIds = editingExcludedIds.toSet(),
            pinnedChatIds = editingPinnedIds.filterNot { it in editingExcludedIds },
            rules = editingRules,
            colorId = editingColorId,
            iconName = editingIconName,
            isShareable = editingIsShareable,
        )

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
            Mode.SHARE_LINKS -> returnFromShareLinks()
            Mode.EDITOR -> if (startInCreateMode) dismiss() else showListMode()
            Mode.LIST -> dismiss()
        }
    }

    private fun updateSoftkeys() {
        when (mode) {
            Mode.LIST ->
                applySoftkeyProfile(
                    DialogSoftkeyProfile.Navigation(
                        leftLabel = "New",
                        centerLabel = "Select",
                        onLeft = { openEditor(null) },
                        onCenter = { currentFocus?.performClick() },
                        onBack = { dismiss() },
                    ),
                )
            Mode.EDITOR -> {
                val isTitleFocused = currentFocus === etTitle || etTitle?.hasFocus() == true
                applySoftkeyProfile(
                    DialogSoftkeyProfile.EditableForm(
                        isInputFocused = isTitleFocused,
                        onClear = {
                            commitTitleInput()
                            etTitle?.setText("")
                        },
                        onSubmit = { saveCurrentFolder() },
                        onSelect = { currentFocus?.performClick() },
                        onCancel = { handleBackNavigation() },
                    ),
                )
            }
            Mode.CHAT_PICKER -> {
                val centerLabel = if (btnPickerDone?.hasFocus() == true || currentFocus === btnPickerDone) "Done" else "Toggle"
                applySoftkeyProfile(
                    DialogSoftkeyProfile.Navigation(
                        leftLabel = "Done",
                        centerLabel = centerLabel,
                        onLeft = { confirmChatPicker() },
                        onCenter = { currentFocus?.performClick() },
                        onBack = { returnFromChatPicker() },
                    ),
                )
            }
            Mode.SHARE_LINKS ->
                applySoftkeyProfile(
                    DialogSoftkeyProfile.Navigation(
                        leftLabel = "New",
                        centerLabel = "Select",
                        onLeft = { startInviteLinkChatSelection(existingLink = null) },
                        onCenter = { currentFocus?.performClick() },
                        onBack = { returnFromShareLinks() },
                    ),
                )
        }
    }

    override fun handleBackPress() {
        handleBackNavigation()
    }

    override fun dismiss() {
        commitTitleInput()
        clearShareLinksState()
        super.dismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (mode == Mode.EDITOR && etTitle?.hasFocus() == true && titleEngine?.handleKeyEvent(code, event) == true) {
            return true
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

internal fun buildActionButton(
    context: Context,
    label: String,
    enabled: Boolean,
    isDestructive: Boolean = false,
    desc: String,
    onClick: () -> Unit,
): Button {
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
        layoutParams = ScalableControls.weightedRowLayoutParams(context, weight = 1f, marginEndDp = 4)
        ScalableControls.configureScalableButton(
            button = this,
            minHeightDp = ScalableControls.COMPACT_34_MIN_HEIGHT_DP,
        )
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
