// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Displays a `https://t.me/<username>` QR code with a high-contrast white quiet zone
 * for either an explicit [targetProfile] (with a Copy Link softkey) or the signed-in
 * user (observing [TelegramManager.currentUser] with an Edit Profile softkey).
 */
class ProfileQrDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val targetProfile: Target? = null,
    private val onCopyLink: ((String) -> Unit)? = null,
    private val onOpenEditProfile: () -> Unit = {},
) : BaseDialog(context) {
    data class Target(
        val displayName: String,
        val shareUrl: String,
    )

    internal lateinit var scrollView: ScrollView
    private lateinit var tvTitle: TextView
    private lateinit var tvHint: TextView
    private lateinit var layoutReady: View
    private lateinit var layoutEmpty: View
    internal lateinit var ivQrCode: ImageView
    private lateinit var tvName: TextView
    private lateinit var tvLink: TextView
    internal lateinit var btnEditProfile: Button

    private var dialogScope: CoroutineScope = newDialogScope()
    private var qrGenerationJob: Job? = null
    private var lastRenderedUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_profile_qr)
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        scrollView = findViewById(R.id.scroll_profile_qr)
        tvTitle = findViewById(R.id.tv_profile_qr_title)
        tvHint = findViewById(R.id.tv_profile_qr_hint)
        layoutReady = findViewById(R.id.layout_profile_qr_ready)
        layoutEmpty = findViewById(R.id.layout_profile_qr_empty)
        ivQrCode = findViewById(R.id.iv_profile_qr)
        tvName = findViewById(R.id.tv_profile_qr_name)
        tvLink = findViewById(R.id.tv_profile_qr_link)
        btnEditProfile = findViewById(R.id.btn_profile_qr_edit_profile)

        registerDpadScroll(
            scrollView = scrollView,
            requestInitialFocus = false,
            entryFocusView = { btnEditProfile.takeIf { layoutEmpty.visibility == View.VISIBLE } },
        )

        btnEditProfile.setOnClickListener { openEditProfile() }

        val target = targetProfile
        if (target != null) {
            renderTargetProfile(target)
        } else {
            renderProfile(telegramManager.currentUser.value)
            if (telegramManager.currentUser.value == null) {
                telegramManager.loadCurrentUser()
            }
            dialogScope.launch {
                telegramManager.currentUser.collectLatest { profile ->
                    renderProfile(profile)
                }
            }
        }
    }

    private fun renderTargetProfile(target: Target) {
        tvTitle.setText(R.string.ui_profile_qr_title)
        tvHint.setText(R.string.ui_profile_qr_instruction)
        val url = ContactsFilterPolicy.profileQrUrl(target.shareUrl) ?: target.shareUrl.trim()
        layoutEmpty.visibility = View.GONE
        layoutReady.visibility = View.VISIBLE
        tvName.text = target.displayName.trim().ifBlank { url }
        tvLink.text = url
        setupSoftkeys(
            left = context.getString(R.string.ui_profile_qr_copy_link),
            center = "",
            right = "Back",
            onLeft = { copyShareLink(url) },
            onCenter = null,
            onRight = { dismiss() },
        )
        if (url.isNotEmpty() && url != lastRenderedUrl) {
            lastRenderedUrl = url
            generateQrBitmap(url)
        }
        scrollView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        resetDpadScroll()
        scrollView.requestFocus()
    }

    private fun copyShareLink(url: String) {
        if (url.isBlank()) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Share Link", url))
        onCopyLink?.invoke(url)
    }

    private fun renderProfile(profile: UserProfileModel?) {
        val url = ContactsFilterPolicy.profileQrUrl(profile?.username)
        if (url != null) {
            layoutEmpty.visibility = View.GONE
            layoutReady.visibility = View.VISIBLE
            val displayName =
                "${profile?.firstName.orEmpty()} ${profile?.lastName.orEmpty()}"
                    .trim()
                    .ifBlank { "@${profile?.username.orEmpty().trim().removePrefix("@")}" }
            tvName.text = displayName
            tvLink.text = url
            setupSoftkeys(
                left = "Edit Profile",
                center = "",
                right = "Back",
                onLeft = { openEditProfile() },
                onCenter = null,
                onRight = { dismiss() },
            )
            if (url != lastRenderedUrl) {
                lastRenderedUrl = url
                generateQrBitmap(url)
            }
            scrollView.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            resetDpadScroll()
            scrollView.requestFocus()
        } else {
            qrGenerationJob?.cancel()
            clearQrImage()
            layoutReady.visibility = View.GONE
            layoutEmpty.visibility = View.VISIBLE
            setupSoftkeys(
                left = "",
                center = "Edit Profile",
                right = "Back",
                onLeft = null,
                onCenter = { openEditProfile() },
                onRight = { dismiss() },
            )
            scrollView.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            resetDpadScroll()
            btnEditProfile.requestFocus()
        }
    }

    private fun generateQrBitmap(url: String) {
        qrGenerationJob?.cancel()
        qrGenerationJob =
            dialogScope.launch {
                val bitmap = QrCodeGenerator.generateQrCodeBitmapAsync(url)
                if (isShowing && bitmap != null && lastRenderedUrl == url) {
                    ivQrCode.setImageBitmap(bitmap)
                }
            }
    }

    private fun openEditProfile() {
        dismiss()
        onOpenEditProfile()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        when {
            isBackOrRightSoftKey(keyCode) -> {
                dismiss()
                true
            }
            isCenterKey(keyCode) && layoutEmpty.visibility == View.VISIBLE -> {
                openEditProfile()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }

    override fun onStop() {
        qrGenerationJob?.cancel()
        dialogScope.cancel()
        dialogScope = newDialogScope()
        clearQrImage()
        super.onStop()
    }

    override fun dismiss() {
        qrGenerationJob?.cancel()
        dialogScope.cancel()
        clearQrImage()
        super.dismiss()
    }

    private fun clearQrImage() {
        if (::ivQrCode.isInitialized) {
            ivQrCode.setImageDrawable(null)
        }
        lastRenderedUrl = null
    }

    private fun newDialogScope(): CoroutineScope =
        CoroutineScope(
            Dispatchers.Main + SupervisorJob() +
                CoroutineFailureHandler.handler("ProfileQrDialog"),
        )
}
