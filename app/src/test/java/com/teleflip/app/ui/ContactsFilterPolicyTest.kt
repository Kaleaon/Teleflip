// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ContactModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsFilterPolicyTest {
    private val sampleContacts =
        listOf(
            ContactModel(
                userId = 1L,
                firstName = "Alex",
                lastName = "Rivera",
                phoneNumber = "+1 555-0142",
                username = "arivera",
                isOnline = true,
            ),
            ContactModel(
                userId = 2L,
                firstName = "Alex",
                lastName = "Chen",
                phoneNumber = "",
                username = "alexchen",
                isOnline = false,
            ),
            ContactModel(
                userId = 3L,
                firstName = "Maya",
                lastName = "Patel",
                phoneNumber = "+1 (555) 0198",
                username = "mayap",
                isOnline = false,
            ),
        )

    @Test
    fun blankQueryReturnsAllContacts() {
        assertEquals(sampleContacts, ContactsFilterPolicy.filter(sampleContacts, ""))
        assertEquals(sampleContacts, ContactsFilterPolicy.filter(sampleContacts, "   "))
    }

    @Test
    fun filtersByFirstLastFullNameUsernameAndDigits() {
        assertEquals(listOf(1L, 2L), ContactsFilterPolicy.filter(sampleContacts, "alex").map { it.userId })
        assertEquals(listOf(1L), ContactsFilterPolicy.filter(sampleContacts, "Alex Rivera").map { it.userId })
        assertEquals(listOf(2L), ContactsFilterPolicy.filter(sampleContacts, "@alexchen").map { it.userId })
        assertEquals(listOf(3L), ContactsFilterPolicy.filter(sampleContacts, "5550198").map { it.userId })
        assertEquals(listOf(1L), ContactsFilterPolicy.filter(sampleContacts, "0142").map { it.userId })
    }

    @Test
    fun formatsHeaderTitleForAllAndFilteredCounts() {
        assertEquals("Contacts (395)", ContactsFilterPolicy.formatHeaderTitle(395, 395, hasQuery = false))
        assertEquals("Contacts (1 match)", ContactsFilterPolicy.formatHeaderTitle(395, 1, hasQuery = true))
        assertEquals("Contacts (3 matches)", ContactsFilterPolicy.formatHeaderTitle(395, 3, hasQuery = true))
        assertEquals("Contacts (0 matches)", ContactsFilterPolicy.formatHeaderTitle(395, 0, hasQuery = true))
    }

    @Test
    fun formatsSubtitleAndShareability() {
        assertEquals(
            "+1 555-0142 · Online",
            ContactsFilterPolicy.formatSubtitle(sampleContacts[0], lastSeenLabel = null),
        )
        assertEquals(
            "@alexchen · Last seen 14:20",
            ContactsFilterPolicy.formatSubtitle(sampleContacts[1], lastSeenLabel = "14:20"),
        )
        assertTrue(ContactsFilterPolicy.canShareContact(sampleContacts[0]))
        assertFalse(ContactsFilterPolicy.canShareContact(sampleContacts[1]))
    }

    @Test
    fun buildsProfileQrUrlOrReturnsNullWhenBlank() {
        assertEquals("https://t.me/alex_flip", ContactsFilterPolicy.profileQrUrl("alex_flip"))
        assertEquals("https://t.me/alex_flip", ContactsFilterPolicy.profileQrUrl("@alex_flip"))
        assertNull(ContactsFilterPolicy.profileQrUrl(""))
        assertNull(ContactsFilterPolicy.profileQrUrl("   "))
        assertNull(ContactsFilterPolicy.profileQrUrl(null))
    }
}
