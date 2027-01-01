package com.teleflip.app.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.media.QrCodeScanner
import com.teleflip.app.model.ChangePhonePolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ProfilePhotoPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.AccountSecurityFlow
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.QrLoginLinkValidator
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.formatLastSeenMillis
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicInteger

/**
 * Host seam for [ContactsProfileDialogs]: conversation opening,
 * the profile-photo picker (its activity-result launcher stays in
 * `MainActivity`), and the settings re-render after a phone-number
 * change arrive through here.
 */
interface ContactsProfileHost {
    fun openConversation(chat: ChatModel)

    /** False when the system file picker is unavailable. */
    fun launchProfilePhotoPicker(): Boolean

    fun refreshSettingsScreenIfShowing()

    fun requestQrCameraPermission() {}
}

/**
 * Contacts, own-profile and active-sessions menus: contacts list,
 * add contact, profile photo, change phone number, edit profile,
 * active sessions.
 *
 * CODE-01 slice 9 (standards gap list §5): extracted verbatim
 * from `MainActivity`. Neighbouring flows arrive through
 * [ContactsProfileHost]; toasts go through [notify]. Behaviour
 * unchanged: the same menus, the same `TelegramManager` calls.
 */
class ContactsProfileDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: ContactsProfileHost,
) {
    fun showContactsMenu() {
        commitInputEngines()
        showOutcomeMenuDialog(
            activity = activity,
            baseTitle = "👥 Contacts",
            loadingLabel = "⏳ Loading contacts...",
            staleNoun = "contacts",
            load = { onResult -> telegramManager.loadContactsOutcome(onResult) },
            successTitle = { contacts -> "👥 Contacts (${contacts.size})" },
            buildItems = { contacts, startId ->
                buildStaleContactMenuOptions(
                    is24Hour = telegramManager.is24HourClock(),
                    contacts = contacts,
                    startId = startId,
                    onAddContact = { showAddContactDialog() },
                    onSelectContact = { contact, name -> showContactActionsMenu(contact, name) },
                )
            },
            extraFailureOptions =
                listOf(
                    MenuOption(3, UiText.resource(R.string.menu_contacts_profile_dialogs_add_new_contact)) { showAddContactDialog() },
                    MenuOption(4, UiText.resource(R.string.menu_contacts_profile_dialogs_my_qr_code)) { showProfileQrDialog() },
                ),
            onSuccess = { contacts ->
                ContactsDialog(
                    context = activity,
                    allContacts = contacts,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                    is24Hour = telegramManager.is24HourClock(),
                    onAddContact = { showAddContactDialog() },
                    onMyQrCode = { showProfileQrDialog() },
                    onContactSelected = { contact, displayName ->
                        showContactActionsMenu(contact, displayName)
                    },
                ).show()
            },
        )
    }

    fun showProfileQrDialog() {
        commitInputEngines()
        ProfileQrDialog(
            context = activity,
            telegramManager = telegramManager,
            onOpenEditProfile = { showEditProfileMenu() },
        ).show()
    }

    internal fun showContactActionsMenu(
        contact: ContactModel,
        displayName: String,
    ) {
        commitInputEngines()
        val shareLabel =
            if (ContactsFilterPolicy.canShareContact(contact)) {
                "📤 Share Contact"
            } else {
                "📤 Share Contact (No phone)"
            }
        val actions =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_contacts_profile_dialogs_open_chat)) {
                    val query = contact.phoneNumber.ifBlank { contact.username.ifBlank { contact.userId.toString() } }
                    telegramManager.resolveAndCreateChat(query) { directChat, err ->
                        if (directChat != null) {
                            host.openConversation(directChat)
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(err, "Could not open chat with $displayName."),
                                true,
                            )
                        }
                    }
                },
                MenuOption(2, shareLabel) {
                    startShareContactFlow(contact, displayName)
                },
                MenuOption(3, UiText.resource(R.string.menu_contacts_profile_dialogs_edit_contact)) {
                    showEditContactDialog(contact)
                },
                MenuOption(4, UiText.resource(R.string.menu_contacts_profile_dialogs_delete_contact)) {
                    confirmDeleteContact(contact, displayName)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "👤 $displayName",
            options = actions,
            onCancel = { showContactsMenu() },
        ).show()
    }

    private fun startShareContactFlow(
        contact: ContactModel,
        displayName: String,
    ) {
        if (!ContactsFilterPolicy.canShareContact(contact)) {
            notify(ContactsFilterPolicy.NO_PHONE_SHARE_ERROR, true)
            return
        }
        ChatPickerDialog(
            context = activity,
            telegramManager = telegramManager,
            config =
                ChatPickerConfig(
                    title = "Share Contact",
                    chats = telegramManager.chats.value,
                    confirmLabel = "Share",
                    subtitle = "$displayName (${contact.phoneNumber})",
                    onChatsChosen = { selectedChats ->
                        confirmShareContact(contact, displayName, selectedChats)
                    },
                ),
            timeoutMs = telegramManager.keypadTimeoutMs,
        ).show()
    }

    private fun confirmShareContact(
        contact: ContactModel,
        displayName: String,
        targetChats: List<ChatModel>,
    ) {
        if (targetChats.isEmpty()) return
        val destinationSummary =
            if (targetChats.size == 1) {
                targetChats.first().title
            } else {
                "${targetChats.size} chats"
            }
        PromptDialog(
            activity,
            PromptSpec(
                title = "Share Contact?",
                message = "Send $displayName (${contact.phoneNumber}) to $destinationSummary?",
                positive =
                    PromptAction("Share") {
                        sendContactToChats(contact, displayName, targetChats)
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun sendContactToChats(
        contact: ContactModel,
        displayName: String,
        targetChats: List<ChatModel>,
    ) {
        val tdContact =
            TdApi.Contact(
                contact.phoneNumber,
                contact.firstName,
                contact.lastName,
                "",
                contact.userId,
            )
        val remaining = AtomicInteger(targetChats.size)
        val succeeded = AtomicInteger(0)
        val firstError = java.util.concurrent.atomic.AtomicReference<String?>(null)
        targetChats.forEach { chat ->
            telegramManager.features.sendContact(chat.id, tdContact) { result ->
                if (result.isSuccess) {
                    succeeded.incrementAndGet()
                } else {
                    firstError.compareAndSet(null, result.exceptionOrNull()?.message)
                }
                if (remaining.decrementAndGet() == 0) {
                    reportShareContactResult(
                        activity = activity,
                        notify = notify,
                        displayName = displayName,
                        targetChats = targetChats,
                        succeededCount = succeeded.get(),
                        firstError = firstError.get(),
                    )
                }
            }
        }
    }

    private fun showEditContactDialog(contact: com.teleflip.app.model.ContactModel) {
        commitInputEngines()
        AddContactDialog(
            context = activity,
            timeoutMs = telegramManager.keypadTimeoutMs,
            mode = ContactDialogMode.EDIT_CONTACT,
            initialFirstName = contact.firstName,
            initialLastName = contact.lastName,
            initialPhoneNumber = contact.phoneNumber,
        ) { first, last, phone ->
            telegramManager.saveContact(
                userId = contact.userId,
                firstName = first,
                lastName = last,
                phoneNumber = phone,
            ) { success, err ->
                if (success) {
                    val updatedName = "$first $last".trim()
                    notify("Contact updated: $updatedName", false)
                    showContactsMenu()
                } else {
                    notify(UserErrorFormatter.formatCallbackError(err, "Could not update contact."), true)
                }
            }
        }.show()
    }

    private fun confirmDeleteContact(
        contact: com.teleflip.app.model.ContactModel,
        displayName: String,
    ) {
        commitInputEngines()
        PromptDialog(
            activity,
            PromptSpec(
                title = "Delete Contact?",
                message = "Remove $displayName from your Telegram contacts?",
                positive =
                    PromptAction("Delete") {
                        telegramManager.removeContact(contact.userId) { success, err ->
                            if (success) {
                                notify("Contact deleted: $displayName", false)
                                showContactsMenu()
                            } else {
                                notify(UserErrorFormatter.formatCallbackError(err, "Could not delete contact."), true)
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
                destructive = true,
            ),
        ).show()
    }

    private fun showAddContactDialog() {
        commitInputEngines()
        AddContactDialog(activity, telegramManager.keypadTimeoutMs) { first, last, phone ->
            telegramManager.addContact(phone, first, last) { success, err ->
                if (success) {
                    notify("Contact added: $first", false)
                    telegramManager.resolveAndCreateChat(phone) { directChat, err ->
                        if (directChat != null) {
                            host.openConversation(directChat)
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(err, "Could not open chat with $first."),
                                true,
                            )
                        }
                    }
                } else {
                    notify(UserErrorFormatter.formatCallbackError(err, "Could not add contact."), true)
                }
            }
        }.show()
    }

    /** C12: set/change or remove the account's own profile photo. */
    fun showProfilePhotoMenu() {
        commitInputEngines()
        val photoId = telegramManager.currentUser.value?.profilePhotoId ?: 0L
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, ProfilePhotoPolicy.pickLabel(photoId)) {
                if (!host.launchProfilePhotoPicker()) {
                    notify(
                        "System file picker unavailable on this device",
                        true,
                    )
                }
            },
        )
        if (ProfilePhotoPolicy.canRemove(photoId)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_contacts_profile_dialogs_remove_profile_photo)) {
                    PromptDialog(
                        activity,
                        PromptSpec(
                            title = "Remove profile photo?",
                            message = ProfilePhotoPolicy.removeConfirmMessage(),
                            positive =
                                PromptAction("Remove") {
                                    telegramManager.deleteProfilePhoto { ok, err ->
                                        if (ok) {
                                            notify("Profile photo removed", false)
                                        } else {
                                            notify(
                                                UserErrorFormatter.formatCallbackError(
                                                    err,
                                                    "Could not remove the profile photo",
                                                ),
                                                true,
                                            )
                                        }
                                    }
                                },
                            negative = PromptAction("Cancel"),
                            destructive = true,
                        ),
                    ).show()
                },
            )
        }
        OptionsMenuDialog(activity, "🖼️ Profile Photo", options).show()
    }

    /**
     * D1: move the account to a new phone number. Warning
     * first, then the new number on the numeric keypad, a
     * plain-words confirm, the code Telegram sends to the NEW
     * number, and a retry/resend path on a wrong code. Back
     * cancels at every step; the full number is never shown.
     */
    fun showChangePhoneFlow() {
        commitInputEngines()
        if (telegramManager.authState.value !is AuthState.Ready) {
            notify("Log in first, then change the number.", true)
            return
        }
        val current = telegramManager.currentUser.value?.phoneNumber.orEmpty()
        val warning =
            if (current.isBlank()) {
                "This moves your Telegram account to a new phone number."
            } else {
                "This account now uses the number ending " +
                    "${ChangePhonePolicy.maskedLabel(current)}. " +
                    "Changing it moves the account to the new number."
            }
        PromptDialog(
            activity,
            PromptSpec(
                title = "📞 Change Phone Number",
                message =
                    "$warning\n\nYou will need the new phone nearby: " +
                        "Telegram sends it a code to enter here.",
                positive = PromptAction("Continue") { promptNewPhoneNumber(current) },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun promptNewPhoneNumber(current: String) {
        KeypadTextDialog(
            activity,
            "New number with country code (US starts with 1)",
            numeric = true,
            submitLabel = "Next",
            autofillPurpose = AutofillPurpose.PHONE,
        ) { typed ->
            val error = ChangePhonePolicy.newNumberError(typed, current)
            if (error != null) {
                notify(error, true)
                promptNewPhoneNumber(current)
            } else {
                confirmChangePhone(ChangePhonePolicy.normalize(typed))
            }
        }.show()
    }

    private fun confirmChangePhone(newNumber: String) {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Send the code?",
                message = ChangePhonePolicy.confirmMessage(newNumber),
                positive =
                    PromptAction("Send Code") {
                        notify("Asking Telegram to send the code...", false)
                        telegramManager.startChangePhoneNumber(newNumber) { ok, err ->
                            if (ok) {
                                promptChangePhoneCode(newNumber)
                            } else {
                                notify(
                                    UserErrorFormatter.formatCallbackError(
                                        err,
                                        "Telegram could not send a code.",
                                    ),
                                    true,
                                )
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun promptChangePhoneCode(newNumber: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        KeypadTextDialog(
            activity,
            "Code sent to number ending ${ChangePhonePolicy.maskedLabel(newNumber)}",
            numeric = true,
            submitLabel = "Finish",
            autofillPurpose = AutofillPurpose.SMS_OTP,
        ) { typed ->
            val error = ChangePhonePolicy.codeError(typed)
            if (error != null) {
                notify(error, true)
                promptChangePhoneCode(newNumber)
            } else {
                telegramManager.checkChangePhoneNumberCode(typed.trim()) { ok, err ->
                    if (ok) {
                        notify(ChangePhonePolicy.successMessage(newNumber), false)
                        host.refreshSettingsScreenIfShowing()
                    } else {
                        showChangePhoneCodeRetry(newNumber, err)
                    }
                }
            }
        }.showIfKeyNotShowing("change-phone-code")
    }

    private fun showChangePhoneCodeRetry(
        newNumber: String,
        error: String?,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_contacts_profile_dialogs_try_the_code_again)) {
                    promptChangePhoneCode(newNumber)
                },
                MenuOption(2, UiText.resource(R.string.menu_contacts_profile_dialogs_send_a_new_code)) {
                    telegramManager.resendChangePhoneNumberCode { ok, err ->
                        if (ok) {
                            notify("A new code is on its way to the new number.", false)
                            promptChangePhoneCode(newNumber)
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(
                                    err,
                                    "Telegram could not send a new code.",
                                ),
                                true,
                            )
                        }
                    }
                },
                MenuOption(3, UiText.resource(R.string.menu_contacts_profile_dialogs_stop_for_now)) {},
            )
        OptionsMenuDialog(
            activity,
            UserErrorFormatter.formatCallbackError(error, "That code did not work."),
            options,
        ).showSingleInstance("change-phone-retry")
    }

    fun showEditProfileMenu() {
        commitInputEngines()
        EditProfileDialog(
            context = activity,
            telegramManager = telegramManager,
            timeoutMs = telegramManager.keypadTimeoutMs,
        ).show()
    }

    private val connectedWebsitesDialogs: ConnectedWebsitesDialogs by lazy {
        ConnectedWebsitesDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            commitInputEngines = commitInputEngines,
        )
    }

    fun showConnectedWebsitesMenu() {
        connectedWebsitesDialogs.showConnectedWebsitesMenu()
    }

    fun showActiveSessionsMenu() {
        commitInputEngines()
        showOutcomeMenuDialog(
            activity = activity,
            baseTitle = "📱 Active Sessions",
            loadingLabel = "⏳ Loading active sessions...",
            staleNoun = "sessions",
            load = { onResult -> telegramManager.loadActiveSessionsWithTtlOutcome(onResult) },
            successTitle = { result -> "📱 Active Sessions (${result.sessions.size})" },
            buildItems = { result, startId ->
                buildActiveSessionMenuOptions(
                    result = result,
                    startId = startId,
                    onLinkDesktop = { startLinkDesktopDeviceFlow() },
                    onSelectTtl = { ttlDays -> showInactiveSessionTtlMenu(ttlDays) },
                    onTerminateAllOther = { terminateAllOtherSessions() },
                    onSelectSession = { session ->
                        if (session.isCurrent) {
                            notify("Current device session cannot be removed", false)
                        } else {
                            confirmTerminateSession(
                                activity = activity,
                                telegramManager = telegramManager,
                                notify = notify,
                                session = session,
                                onTerminated = { showActiveSessionsMenu() },
                            )
                        }
                    },
                )
            },
        )
    }

    private fun terminateAllOtherSessions() {
        telegramManager.terminateAllOtherSessions { ok, err ->
            if (ok) {
                notify("All other sessions terminated", false)
                showActiveSessionsMenu()
            } else {
                notify(
                    UserErrorFormatter.formatCallbackError(
                        err,
                        "Could not terminate other sessions.",
                    ),
                    true,
                )
            }
        }
    }

    private fun showInactiveSessionTtlMenu(currentTtlDays: Int) {
        commitInputEngines()
        val options =
            QrLoginLinkValidator.TTL_PRESETS.mapIndexed { idx, (days, label) ->
                val prefix = if (days == currentTtlDays) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_contacts_profile_dialogs_option_3, prefix, label)) {
                    telegramManager.setInactiveSessionTtl(days) { ok, err ->
                        if (activity.isFinishing || activity.isDestroyed) return@setInactiveSessionTtl
                        if (ok) {
                            notify("Auto-terminate set to $label", false)
                            showActiveSessionsMenu()
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(err, "Failed to update timeout"),
                                true,
                            )
                        }
                    }
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "⏳ Auto-Terminate Inactive",
            options = options,
            onCancel = { showActiveSessionsMenu() },
        ).show()
    }

    fun startLinkDesktopDeviceFlow() {
        commitInputEngines()
        if (!QrCodeScanner.hasCameraHardware(activity)) {
            showManualQrLinkDialog()
            return
        }
        if (!QrCodeScanner.hasPermission(activity)) {
            host.requestQrCameraPermission()
            return
        }
        openQrScannerDialog(activity, telegramManager, ::showManualQrLinkDialog, ::showActiveSessionsMenu, notify)
    }

    fun onQrCameraPermissionResult(granted: Boolean) {
        if (granted && QrCodeScanner.hasCameraHardware(activity)) {
            openQrScannerDialog(activity, telegramManager, ::showManualQrLinkDialog, ::showActiveSessionsMenu, notify)
        } else {
            notify("Camera permission denied — paste a tg://login link instead", false)
            showManualQrLinkDialog()
        }
    }

    fun showManualQrLinkDialog() {
        commitInputEngines()
        val initialLink = readClipboardQrLoginLink(activity)
        KeypadTextDialog(
            context = activity,
            title = "Link Desktop Device",
            initial = initialLink,
            timeoutMs = telegramManager.keypadTimeoutMs,
            submitLabel = "Link",
            hint = "tg://login?token=...",
            initialMode = InputMode.LOWER,
        ) { entered ->
            val normalized = QrLoginLinkValidator.normalize(entered)
            if (normalized == null) {
                notify("Invalid login link. Expected a tg://login?token=... link.", true)
            } else {
                confirmQrLoginLink(telegramManager, normalized, notify, ::showActiveSessionsMenu)
            }
        }.show()
    }
}

private fun confirmQrLoginLink(
    telegramManager: TelegramManager,
    link: String,
    notify: (String, Boolean) -> Unit,
    onLinked: () -> Unit,
) {
    telegramManager.confirmQrCodeAuthentication(link) { session, err ->
        if (session != null) {
            val summary = QrLoginLinkValidator.formatLinkedDeviceSummary(session)
            notify("Linked $summary", false)
            onLinked()
        } else {
            notify(UserErrorFormatter.formatCallbackError(err, "Failed to link device"), true)
        }
    }
}

private fun buildActiveSessionMenuOptions(
    result: AccountSecurityFlow.ActiveSessionsResult,
    startId: Int,
    onLinkDesktop: () -> Unit,
    onSelectTtl: (Int) -> Unit,
    onTerminateAllOther: () -> Unit,
    onSelectSession: (com.teleflip.app.model.SessionModel) -> Unit,
): List<MenuOption> {
    val sessions = result.sessions
    val ttlDays = result.inactiveSessionTtlDays
    val ttlLabel = QrLoginLinkValidator.formatTtlDays(ttlDays)
    val options = mutableListOf<MenuOption>()
    options.add(MenuOption(startId, UiText.resource(R.string.menu_contacts_profile_dialogs_link_desktop_device)) { onLinkDesktop() })
    options.add(
        MenuOption(startId + 1, UiText.resource(R.string.menu_contacts_profile_dialogs_auto_terminate_inactive, ttlLabel)) {
            onSelectTtl(ttlDays)
        },
    )
    options.add(
        MenuOption(
            id = startId + 2,
            title = UiText.resource(R.string.menu_contacts_profile_dialogs_terminate_all_other_sessions),
            isDestructive = true,
            requiresConfirmation = true,
            confirmTitle = "Terminate All Other Sessions?",
            confirmMessage = "This logs out every other device signed into your account. Only this device will stay logged in.",
            confirmLabel = "Terminate All",
        ) {
            onTerminateAllOther()
        },
    )
    if (sessions.isEmpty()) {
        options.add(AsyncOptionsMenuController.nonInteractiveRow(startId + 3, "✓ No active sessions found"))
    } else {
        sessions.forEachIndexed { idx, session ->
            val currentBadge = if (session.isCurrent) " [This Device]" else ""
            val info = "${session.deviceModel} • ${session.platform} • ${session.ip}$currentBadge"
            options.add(
                MenuOption(startId + 3 + idx, UiText.resource(R.string.menu_contacts_profile_dialogs_option_2, info)) {
                    onSelectSession(session)
                },
            )
        }
    }
    return options
}

private fun openQrScannerDialog(
    activity: Context,
    telegramManager: TelegramManager,
    onManualFallback: () -> Unit,
    onLinked: () -> Unit,
    notify: (String, Boolean) -> Unit,
) {
    QrScannerDialog(
        context = activity,
        onQrDecoded = { link -> confirmQrLoginLink(telegramManager, link, notify, onLinked) },
        onPasteLink = onManualFallback,
        onCameraUnavailable = onManualFallback,
        onStatus = notify,
    ).show()
}

private fun reportShareContactResult(
    activity: AppCompatActivity,
    notify: (String, Boolean) -> Unit,
    displayName: String,
    targetChats: List<ChatModel>,
    succeededCount: Int,
    firstError: String?,
) {
    activity.runOnUiThread {
        when {
            succeededCount == targetChats.size && targetChats.size == 1 ->
                notify("Shared $displayName to ${targetChats.first().title}", false)
            succeededCount == targetChats.size ->
                notify("Shared $displayName to $succeededCount chats", false)
            succeededCount > 0 ->
                notify("Shared $displayName to $succeededCount of ${targetChats.size} chats", true)
            else ->
                notify(firstError ?: "Could not share contact", true)
        }
    }
}

private fun confirmTerminateSession(
    activity: AppCompatActivity,
    telegramManager: TelegramManager,
    notify: (String, Boolean) -> Unit,
    session: com.teleflip.app.model.SessionModel,
    onTerminated: () -> Unit,
) {
    PromptDialog(
        activity,
        PromptSpec(
            title = "Stop Session?",
            message =
                "${session.deviceModel} (${session.platform})\n" +
                    "${session.appName} ${session.appVersion}\n" +
                    "IP: ${session.ip}\n" +
                    "Last active: ${session.activeDate}",
            positive =
                PromptAction("Stop Session") {
                    telegramManager.terminateSession(session.id) { ok, err ->
                        if (ok) {
                            notify("Session terminated", false)
                            onTerminated()
                        } else {
                            notify(
                                UserErrorFormatter.formatCallbackError(
                                    err,
                                    "Could not terminate session.",
                                ),
                                true,
                            )
                        }
                    }
                },
            negative = PromptAction("Cancel"),
            destructive = true,
        ),
    ).show()
}

private fun buildStaleContactMenuOptions(
    is24Hour: Boolean,
    contacts: List<ContactModel>,
    startId: Int,
    onAddContact: () -> Unit,
    onSelectContact: (ContactModel, String) -> Unit,
): List<MenuOption> {
    val options = mutableListOf<MenuOption>()
    options.add(
        MenuOption(startId, UiText.resource(R.string.menu_contacts_profile_dialogs_add_new_contact)) {
            onAddContact()
        },
    )
    contacts.forEachIndexed { idx, contact ->
        val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { contact.phoneNumber }
        val statusIcon = if (contact.isOnline) "🟢" else "👤"
        val phoneSnippet = if (contact.phoneNumber.isNotBlank()) " (${contact.phoneNumber})" else ""
        val lastSeenSuffix =
            if (!contact.isOnline && contact.lastSeenMillis != null) {
                " — Last seen ${formatLastSeenMillis(contact.lastSeenMillis, is24Hour = is24Hour)}"
            } else {
                ""
            }
        options.add(
            MenuOption(
                startId + 1 + idx,
                UiText.resource(
                    R.string.menu_contacts_profile_dialogs_option,
                    statusIcon,
                    name,
                    phoneSnippet,
                    lastSeenSuffix,
                ),
            ) {
                onSelectContact(contact, name)
            },
        )
    }
    return options
}

private fun readClipboardQrLoginLink(context: Context): String {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    val clip = clipboard.primaryClip ?: return ""
    if (clip.itemCount <= 0) return ""
    val candidate = clip.getItemAt(0)?.coerceToText(context)?.toString()
    return QrLoginLinkValidator.normalize(candidate).orEmpty()
}
