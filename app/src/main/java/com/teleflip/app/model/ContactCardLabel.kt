package com.teleflip.app.model

import com.teleflip.app.R

object ContactCardLabel {
    fun format(
        firstName: String,
        lastName: String,
        phoneNumber: String,
        hasVcard: Boolean,
    ): UiText {
        val name =
            listOf(firstName, lastName)
                .filter { it.isNotBlank() }
                .joinToString(" ")
        val lines =
            mutableListOf<UiText>(
                if (name.isBlank()) {
                    UiText.resource(R.string.label_contact_card_empty)
                } else {
                    UiText.resource(R.string.label_contact_card_named, name)
                },
            )
        if (phoneNumber.isNotBlank()) lines.add(UiText.of(phoneNumber))
        if (hasVcard) lines.add(UiText.resource(R.string.label_contact_card_vcard))
        return UiText.joined(lines, UiText.resource(R.string.label_newline_separator))
    }
}
