// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ContactModel

/**
 * Pure in-memory filtering, display formatting, shareability, and profile QR
 * link rules for [ContactsDialog] and [ProfileQrDialog].
 */
object ContactsFilterPolicy {
    const val NO_PHONE_SHARE_ERROR = "This contact has no shared phone number"

    fun filter(
        contacts: List<ContactModel>,
        query: String,
    ): List<ContactModel> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return contacts
        val lower = trimmed.lowercase()
        val strippedHandle = lower.removePrefix("@")
        val queryDigits = lower.filter { it.isDigit() }
        return contacts.filter { contact ->
            matchesContact(contact, lower, strippedHandle, queryDigits)
        }
    }

    private fun matchesContact(
        contact: ContactModel,
        lowerQuery: String,
        strippedHandle: String,
        queryDigits: String,
    ): Boolean {
        val fullName = "${contact.firstName} ${contact.lastName}".trim().lowercase()
        val username = contact.username.trim().removePrefix("@").lowercase()
        val phone = contact.phoneNumber.trim().lowercase()
        val phoneDigits = phone.filter { it.isDigit() }
        return fullName.contains(lowerQuery) ||
            contact.firstName.lowercase().contains(lowerQuery) ||
            contact.lastName.lowercase().contains(lowerQuery) ||
            (strippedHandle.isNotEmpty() && username.contains(strippedHandle)) ||
            phone.contains(lowerQuery) ||
            (queryDigits.isNotEmpty() && phoneDigits.contains(queryDigits))
    }

    fun displayName(contact: ContactModel): String {
        val full = "${contact.firstName} ${contact.lastName}".trim()
        val handle = contact.username.trim().removePrefix("@")
        return when {
            full.isNotEmpty() -> full
            handle.isNotEmpty() -> "@$handle"
            contact.phoneNumber.isNotBlank() -> contact.phoneNumber.trim()
            else -> "User #${contact.userId}"
        }
    }

    fun formatHeaderTitle(
        totalCount: Int,
        matchCount: Int,
        hasQuery: Boolean,
    ): String =
        if (hasQuery) {
            val noun = if (matchCount == 1) "match" else "matches"
            "Contacts ($matchCount $noun)"
        } else {
            "Contacts ($totalCount)"
        }

    fun formatSubtitle(
        contact: ContactModel,
        lastSeenLabel: String?,
    ): String {
        val handle = contact.username.trim().removePrefix("@")
        val identifier =
            when {
                contact.phoneNumber.isNotBlank() -> contact.phoneNumber.trim()
                handle.isNotEmpty() -> "@$handle"
                else -> ""
            }
        val presence =
            when {
                contact.isOnline -> "Online"
                !lastSeenLabel.isNullOrBlank() -> "Last seen $lastSeenLabel"
                else -> ""
            }
        return listOf(identifier, presence).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    fun canShareContact(contact: ContactModel): Boolean = contact.phoneNumber.isNotBlank()

    fun profileQrUrl(username: String?): String? {
        val trimmed = username?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        val path =
            when {
                lower.startsWith("https://t.me/") -> trimmed.substring("https://t.me/".length)
                lower.startsWith("http://t.me/") -> trimmed.substring("http://t.me/".length)
                lower.startsWith("t.me/") -> trimmed.substring("t.me/".length)
                else -> trimmed.removePrefix("@")
            }.trim().trimStart('/')
        return if (path.isEmpty()) null else "https://t.me/$path"
    }
}
