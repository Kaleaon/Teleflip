package com.teleflip.app.model

/**
 * Display text for a shared contact card
 * (`TdApi.MessageContact`). Extraction kept only
 * the name and phone number, so a contact that
 * also carries a vCard (`TdApi.Contact.vcard`,
 * slice 592) read exactly like one without.
 * Presence only: the vCard contents are never
 * stored or shown. Display only; rendering it
 * never marks anything read.
 */
object ContactCardLabel {
    /** Contact-row text: name, phone, vCard marker. */
    fun format(
        firstName: String,
        lastName: String,
        phoneNumber: String,
        hasVcard: Boolean,
    ): String {
        val name =
            listOf(firstName, lastName)
                .filter { it.isNotBlank() }
                .joinToString(" ")
        val lines =
            mutableListOf(
                if (name.isBlank()) "Contact:" else "Contact: $name",
            )
        if (phoneNumber.isNotBlank()) lines.add(phoneNumber)
        if (hasVcard) lines.add("[vCard attached]")
        return lines.joinToString("\n")
    }
}
