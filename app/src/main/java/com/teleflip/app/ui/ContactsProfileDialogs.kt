package com.teleflip.app.ui

import android.text.format.DateFormat
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChangePhonePolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ProfilePhotoPolicy
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.formatLastSeenMillis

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
        telegramManager.loadContacts { contacts ->
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "➕ Add New Contact") {
                    showAddContactDialog()
                },
            )
            contacts.forEachIndexed { idx, contact ->
                val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { contact.phoneNumber }
                val statusIcon = if (contact.isOnline) "🟢" else "👤"
                val phoneSnippet = if (contact.phoneNumber.isNotBlank()) " (${contact.phoneNumber})" else ""
                val lastSeenSuffix =
                    if (!contact.isOnline && contact.lastSeenMillis != null) {
                        " — Last seen ${formatLastSeenMillis(contact.lastSeenMillis, is24Hour = DateFormat.is24HourFormat(activity))}"
                    } else {
                        ""
                    }
                options.add(
                    MenuOption(idx + 2, "$statusIcon $name$phoneSnippet$lastSeenSuffix") {
                        showContactActionsMenu(contact, name)
                    },
                )
            }
            OptionsMenuDialog(activity, "👥 Contacts (${contacts.size})", options).show()
        }
    }

    private fun showContactActionsMenu(
        contact: com.teleflip.app.model.ContactModel,
        displayName: String,
    ) {
        commitInputEngines()
        val actions =
            listOf(
                MenuOption(1, "💬 Open Chat") {
                    val query = contact.phoneNumber.ifBlank { contact.username.ifBlank { contact.userId.toString() } }
                    telegramManager.resolveAndCreateChat(query) { directChat, _ ->
                        if (directChat != null) host.openConversation(directChat)
                    }
                },
                MenuOption(2, "✏️ Edit Contact") {
                    showEditContactDialog(contact)
                },
                MenuOption(3, "🗑️ Delete Contact") {
                    confirmDeleteContact(contact, displayName)
                },
            )
        OptionsMenuDialog(activity, "👤 $displayName", actions).show()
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
                    notify("Error updating contact: ${err ?: "Unknown"}", true)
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
                                notify("Error deleting contact: ${err ?: "Unknown"}", true)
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
                    telegramManager.resolveAndCreateChat(phone) { directChat, _ ->
                        if (directChat != null) host.openConversation(directChat)
                    }
                } else {
                    notify("Error adding contact: ${err ?: "Unknown"}", true)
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
                MenuOption(options.size + 1, "🗑️ Remove Profile Photo") {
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
                                                err ?: "Could not remove the profile photo",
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
                                notify(err ?: "Telegram could not send a code.", true)
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun promptChangePhoneCode(newNumber: String) {
        KeypadTextDialog(
            activity,
            "Code sent to number ending ${ChangePhonePolicy.maskedLabel(newNumber)}",
            numeric = true,
            submitLabel = "Finish",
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
        }.show()
    }

    private fun showChangePhoneCodeRetry(
        newNumber: String,
        error: String?,
    ) {
        val options =
            listOf(
                MenuOption(1, "⌨️ Try the Code Again") {
                    promptChangePhoneCode(newNumber)
                },
                MenuOption(2, "✉️ Send a New Code") {
                    telegramManager.resendChangePhoneNumberCode { ok, err ->
                        if (ok) {
                            notify("A new code is on its way to the new number.", false)
                            promptChangePhoneCode(newNumber)
                        } else {
                            notify(err ?: "Telegram could not send a new code.", true)
                        }
                    }
                },
                MenuOption(3, "✖️ Stop for Now") {},
            )
        OptionsMenuDialog(
            activity,
            error ?: "That code did not work.",
            options,
        ).show()
    }

    fun showEditProfileMenu() {
        commitInputEngines()
        EditProfileDialog(
            context = activity,
            telegramManager = telegramManager,
            timeoutMs = telegramManager.keypadTimeoutMs,
        ).show()
    }

    fun showActiveSessionsMenu() {
        commitInputEngines()
        telegramManager.loadActiveSessions { sessions ->
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(1, "🚫 Terminate All Other Sessions") {
                    telegramManager.terminateAllOtherSessions { ok, err ->
                        if (ok) {
                            notify("All other sessions terminated", false)
                            showActiveSessionsMenu()
                        } else {
                            notify("Error: ${err ?: "Failed"}", true)
                        }
                    }
                },
            )
            sessions.forEachIndexed { idx, session ->
                val currentBadge = if (session.isCurrent) " [This Device]" else ""
                val info = "${session.deviceModel} • ${session.platform} • ${session.ip}$currentBadge"
                options.add(
                    MenuOption(idx + 2, "📱 $info") {
                        if (session.isCurrent) {
                            notify("Current device session cannot be removed", false)
                        } else {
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
                                                    showActiveSessionsMenu()
                                                } else {
                                                    notify("Error: ${err ?: "Failed"}", true)
                                                }
                                            }
                                        },
                                    negative = PromptAction("Cancel"),
                                    destructive = true,
                                ),
                            ).show()
                        }
                    },
                )
            }
            OptionsMenuDialog(activity, "📱 Active Sessions (${sessions.size})", options).show()
        }
    }
}
