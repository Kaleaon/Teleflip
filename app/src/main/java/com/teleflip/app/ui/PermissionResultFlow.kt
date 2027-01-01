package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.teleflip.app.Screen
import com.teleflip.app.media.VideoNoteRecorder
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/** Permission request codes, owned by MainActivity's companion. */
class PermissionResultCodes(
    val callAudio: Int,
    val videoNote: Int,
    val audio: Int,
    val location: Int,
    val phone: Int,
    val storage: Int,
    val notification: Int,
    val qrScanner: Int = 0,
)

/** Live MainActivity state the permission-result flow reads. */
class PermissionResultState(
    val telegramManager: () -> TelegramManager,
    val activeChat: () -> ChatModel?,
    val currentScreen: () -> Screen,
)

/** MainActivity actions the permission-result flow calls back into. */
class PermissionResultActions(
    val takePendingCallPermission: () -> (() -> Unit)?,
    val showToast: (String, Boolean) -> Unit,
    val startVoiceRecording: (ChatModel) -> Unit,
    val startVideoNote: (ChatModel) -> Unit,
    val sendLocation: (ChatModel) -> Unit,
    val showLoginScreen: (AuthState) -> Unit,
    val onQrCameraPermissionResult: (Boolean) -> Unit = {},
    val onGroupVoiceChatPermissionResult: (Boolean) -> Boolean = { false },
)

/**
 * Runtime-permission result handling for calls, voice/video notes,
 * location, storage, notifications, and phone/contacts. Extracted
 * from `MainActivity` (CODE-01 slice 59, split per permission so
 * the baselined cyclomatic complexity does not move with it); the
 * override there keeps the `super` call and delegates here, and
 * live state plus actions arrive as providers so constructing
 * this holder forces nothing early.
 */
class PermissionResultFlow(
    private val activity: AppCompatActivity,
    private val codes: PermissionResultCodes,
    private val state: PermissionResultState,
    private val actions: PermissionResultActions,
) {
    fun onRequestPermissionsResult(
        requestCode: Int,
        grantResults: IntArray,
        permissions: Array<out String> = emptyArray(),
    ) {
        handleCallAudioResult(requestCode, grantResults, permissions)
        handleRecordingResults(requestCode, grantResults)
        handleLocationResult(requestCode, grantResults)
        handleStorageResult(requestCode, grantResults)
        handleNotificationResult(requestCode, grantResults)
        handlePhoneResult(requestCode, grantResults)
        handleQrScannerResult(requestCode, grantResults)
    }

    private fun handleCallAudioResult(
        requestCode: Int,
        grantResults: IntArray,
        permissions: Array<out String>,
    ) {
        if (requestCode != codes.callAudio) return
        val action = actions.takePendingCallPermission()
        val micIndex = permissions.indexOf(Manifest.permission.RECORD_AUDIO)
        val micGranted =
            when {
                micIndex >= 0 -> grantResults.getOrNull(micIndex) == PackageManager.PERMISSION_GRANTED
                permissions.isEmpty() -> grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
                else -> ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            }
        val btGranted =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                permissions.indexOf(Manifest.permission.BLUETOOTH_CONNECT).let { idx ->
                    idx >= 0 && grantResults.getOrNull(idx) == PackageManager.PERMISSION_GRANTED
                }
        if (btGranted) {
            state.telegramManager().refreshCallAudioRoutes()
            state.telegramManager().groupCalls.refreshAudioRoutes()
        }
        if (actions.onGroupVoiceChatPermissionResult(micGranted)) {
            return
        }
        if (micGranted) {
            action?.invoke()
        } else if (action != null) {
            actions.showToast("Microphone permission is required for calls", true)
        }
    }

    private fun handleRecordingResults(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode == codes.audio && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            state.activeChat()?.let { actions.startVoiceRecording(it) }
        }
        if (requestCode == codes.videoNote) {
            if (VideoNoteRecorder.hasPermissions(activity)) {
                state.activeChat()?.let { actions.startVideoNote(it) }
            } else {
                actions.showToast("Camera and microphone permission are needed for video notes", true)
            }
        }
    }

    private fun handleLocationResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode == codes.location && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            state.activeChat()?.let { actions.sendLocation(it) }
        }
    }

    private fun handleStorageResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode != codes.storage) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            actions.showToast("Downloads will save to the public Downloads folder", false)
        } else {
            actions.showToast("Storage permission denied — downloads stay in the app folder", true)
        }
    }

    private fun handleNotificationResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode == codes.notification && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            actions.showToast("Notifications are off — allow them in Settings to get message alerts", true)
        }
    }

    private fun handlePhoneResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (requestCode != codes.phone || grantResults.isEmpty()) return
        val telegramManager = state.telegramManager()
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED &&
            telegramManager.authState.value is AuthState.Ready &&
            telegramManager.syncContactsEnabled
        ) {
            telegramManager.syncContacts(force = true)
        }
        if (state.currentScreen() == Screen.LOGIN) {
            if (grantResults.none { it == PackageManager.PERMISSION_GRANTED }) {
                actions.showToast("Phone permission denied — enter your number manually", true)
            }
            actions.showLoginScreen(telegramManager.authState.value)
        }
    }

    private fun handleQrScannerResult(
        requestCode: Int,
        grantResults: IntArray,
    ) {
        if (codes.qrScanner == 0 || requestCode != codes.qrScanner) return
        val granted =
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        actions.onQrCameraPermissionResult(granted)
    }
}
