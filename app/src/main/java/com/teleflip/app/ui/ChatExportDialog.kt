package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.storage.ChatExportOptions
import com.teleflip.app.storage.StorageLocationType
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatExportDialog(
    context: Context,
    private val chatId: Long,
    private val chatTitle: String,
    private val onStartExport: (ChatExportOptions) -> Unit,
) : BaseDialog(context) {
    private val dialogJob = SupervisorJob()
    private val dialogScope =
        CoroutineScope(
            Dispatchers.Main + dialogJob +
                CoroutineFailureHandler.handler("ChatExportDialog"),
        )

    private var includeText = true
    private var includePhotos = true
    private var includeGifs = true
    private var includeVideos = true
    private var includeVoice = true
    private var includeDocuments = true
    private var storageType = StorageLocationType.INTERNAL
    private var isSdAvailable = false
    private var userToggledStorage = false

    private var btnText: Button? = null
    private var btnPhotos: Button? = null
    private var btnGifs: Button? = null
    private var btnVideos: Button? = null
    private var btnVoice: Button? = null
    private var btnDocuments: Button? = null
    private var btnStorage: Button? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_chat_export)
        setupDismissKeys()

        findViewById<TextView>(R.id.tv_export_chat_name)?.text = "Chat: $chatTitle"

        btnText = findViewById(R.id.btn_toggle_text)
        btnPhotos = findViewById(R.id.btn_toggle_photos)
        btnGifs = findViewById(R.id.btn_toggle_gifs)
        btnVideos = findViewById(R.id.btn_toggle_videos)
        btnVoice = findViewById(R.id.btn_toggle_voice)
        btnDocuments = findViewById(R.id.btn_toggle_documents)
        btnStorage = findViewById(R.id.btn_toggle_storage)

        updateButtonLabels()
        loadStorageAvailabilityAsync()

        btnText?.setOnClickListener { toggleText() }
        btnPhotos?.setOnClickListener { togglePhotos() }
        btnGifs?.setOnClickListener { toggleGifs() }
        btnVideos?.setOnClickListener { toggleVideos() }
        btnVoice?.setOnClickListener { toggleVoice() }
        btnDocuments?.setOnClickListener { toggleDocuments() }
        btnStorage?.setOnClickListener { toggleStorage() }

        findViewById<Button>(R.id.btn_start_export)?.setOnClickListener {
            startExport()
        }

        findViewById<Button>(R.id.btn_cancel_export)?.setOnClickListener {
            dismiss()
        }

        setupSoftkeys(
            left = "Start",
            center = "Toggle",
            right = "Cancel",
            onLeft = { startExport() },
            onCenter = {
                val focused = currentFocus
                if (focused != null && focused.isEnabled) {
                    focused.performClick()
                }
            },
            onRight = { dismiss() },
        )

        btnText?.requestFocus()
        btnText?.post {
            btnText?.requestFocus()
        }
    }

    private fun toggleText() {
        includeText = !includeText
        updateButtonLabels()
    }

    private fun togglePhotos() {
        includePhotos = !includePhotos
        updateButtonLabels()
    }

    private fun toggleGifs() {
        includeGifs = !includeGifs
        updateButtonLabels()
    }

    private fun toggleVideos() {
        includeVideos = !includeVideos
        updateButtonLabels()
    }

    private fun toggleVoice() {
        includeVoice = !includeVoice
        updateButtonLabels()
    }

    private fun toggleDocuments() {
        includeDocuments = !includeDocuments
        updateButtonLabels()
    }

    private fun loadStorageAvailabilityAsync() {
        dialogScope.launch {
            val (sdAvailable, defaultType) =
                withContext(Dispatchers.IO) {
                    val available = StorageManager.isSdCardAvailable(context)
                    val selected = StorageManager.getSelectedStorageType(context)
                    available to selected
                }
            isSdAvailable = sdAvailable
            if (!userToggledStorage) {
                storageType =
                    if (sdAvailable && defaultType == StorageLocationType.SD_CARD) {
                        StorageLocationType.SD_CARD
                    } else if (sdAvailable) {
                        StorageLocationType.SD_CARD
                    } else {
                        StorageLocationType.INTERNAL
                    }
            } else if (!sdAvailable) {
                storageType = StorageLocationType.INTERNAL
            }
            updateButtonLabels()
        }
    }

    override fun onStop() {
        dialogJob.cancelChildren()
        super.onStop()
    }

    private fun toggleStorage() {
        userToggledStorage = true
        storageType =
            if (isSdAvailable) {
                if (storageType == StorageLocationType.SD_CARD) {
                    StorageLocationType.INTERNAL
                } else {
                    StorageLocationType.SD_CARD
                }
            } else {
                StorageLocationType.INTERNAL
            }
        updateButtonLabels()
    }

    private fun updateFilterToggle(
        button: Button?,
        shortcut: Int,
        checked: Boolean,
        label: String,
    ) {
        button ?: return
        button.text = if (checked) "[$shortcut] ☑ $label" else "[$shortcut] ☐ $label"
        AccessibilitySemantics.applyToggle(
            view = button,
            checked = checked,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = label,
        )
    }

    private fun updateButtonLabels() {
        updateFilterToggle(btnText, 1, includeText, "Text Messages (HTML, TXT)")
        updateFilterToggle(btnPhotos, 2, includePhotos, "Photos & Images")
        updateFilterToggle(btnGifs, 3, includeGifs, "GIFs & Animations")
        updateFilterToggle(btnVideos, 4, includeVideos, "Videos")
        updateFilterToggle(btnVoice, 5, includeVoice, "Voice Notes & Audio")
        updateFilterToggle(btnDocuments, 6, includeDocuments, "Documents & Files")

        btnStorage?.text =
            when {
                storageType == StorageLocationType.SD_CARD && isSdAvailable -> "[7] 💾 Destination: MicroSD Card"
                isSdAvailable -> "[7] 📱 Destination: Internal Storage"
                else -> "[7] 📱 Destination: Internal (No SD Card)"
            }
    }

    private fun startExport() {
        dismiss()
        val options =
            ChatExportOptions(
                includeText = includeText,
                includePhotos = includePhotos,
                includeGifs = includeGifs,
                includeVideos = includeVideos,
                includeVoice = includeVoice,
                includeDocuments = includeDocuments,
                targetStorageType = storageType,
            )
        onStartExport(options)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            startExport()
            return true
        }
        if (SoftkeyUtils.isCenterKey(keyCode)) {
            val focused = currentFocus
            if (focused != null && focused.isEnabled) {
                focused.performClick()
                return true
            }
        }
        if (SoftkeyUtils.isSoftRightKey(keyCode)) {
            dismiss()
            return true
        }

        if (KeypadShortcutPolicy.isEnabled(context)) {
            when (keyCode) {
                KeyEvent.KEYCODE_1 -> {
                    toggleText()
                    return true
                }
                KeyEvent.KEYCODE_2 -> {
                    togglePhotos()
                    return true
                }
                KeyEvent.KEYCODE_3 -> {
                    toggleGifs()
                    return true
                }
                KeyEvent.KEYCODE_4 -> {
                    toggleVideos()
                    return true
                }
                KeyEvent.KEYCODE_5 -> {
                    toggleVoice()
                    return true
                }
                KeyEvent.KEYCODE_6 -> {
                    toggleDocuments()
                    return true
                }
                KeyEvent.KEYCODE_7 -> {
                    toggleStorage()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
