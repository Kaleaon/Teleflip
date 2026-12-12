package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactsImportPolicyTest {
    private val joe = ContactsImportPolicy.Entry("+13095550101", "Joe", "Graham")
    private val erin = ContactsImportPolicy.Entry("+13095550102", "Erin", "")

    @Test
    fun `fingerprint is stable and order-independent`() {
        assertEquals(
            ContactsImportPolicy.fingerprint(listOf(joe, erin)),
            ContactsImportPolicy.fingerprint(listOf(erin, joe)),
        )
        assertEquals(
            ContactsImportPolicy.fingerprint(listOf(joe)),
            ContactsImportPolicy.fingerprint(listOf(joe.copy())),
        )
    }

    @Test
    fun `any imported field change changes the fingerprint`() {
        val base = ContactsImportPolicy.fingerprint(listOf(joe, erin))
        assertNotEquals(base, ContactsImportPolicy.fingerprint(listOf(joe.copy(phoneNumber = "+13095550199"), erin)))
        assertNotEquals(base, ContactsImportPolicy.fingerprint(listOf(joe.copy(firstName = "Joseph"), erin)))
        assertNotEquals(base, ContactsImportPolicy.fingerprint(listOf(joe.copy(lastName = "G"), erin)))
        assertNotEquals(base, ContactsImportPolicy.fingerprint(listOf(joe)))
        assertNotEquals(base, ContactsImportPolicy.fingerprint(emptyList()))
    }

    @Test
    fun `field boundaries cannot collide`() {
        // "ab"+"c" must not fingerprint like "a"+"bc".
        val one = ContactsImportPolicy.fingerprint(listOf(ContactsImportPolicy.Entry("+1", "ab", "c")))
        val two = ContactsImportPolicy.fingerprint(listOf(ContactsImportPolicy.Entry("+1", "a", "bc")))
        assertNotEquals(one, two)
    }

    @Test
    fun `unchanged phonebook skips, changed or unstored imports`() {
        val current = ContactsImportPolicy.fingerprint(listOf(joe, erin))
        assertFalse(ContactsImportPolicy.shouldImport(current, current, force = false))
        assertTrue(ContactsImportPolicy.shouldImport("something-else", current, force = false))
        assertTrue(ContactsImportPolicy.shouldImport(null, current, force = false))
    }

    @Test
    fun `force always imports`() {
        val current = ContactsImportPolicy.fingerprint(listOf(joe))
        assertTrue(ContactsImportPolicy.shouldImport(current, current, force = true))
    }
}
