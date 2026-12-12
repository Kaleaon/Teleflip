package com.teleflip.app.model

import java.security.MessageDigest

/**
 * Skip re-importing an unchanged phonebook (bug-report triage
 * Dec 12 2026, heap family #145/#146, slice 2): contact sync ran
 * on every authorization Ready and re-sent the whole phonebook —
 * 395 contacts on Joe's Schok — through TDLib `ImportContacts`,
 * minutes into the same connect window where 1.1.6 kept OOM-dying
 * at the 48 MiB cap. The import result for an unchanged phonebook
 * is already known server-side; re-sending it only churns.
 *
 * The fingerprint covers exactly what would be imported (phone,
 * first name, last name), order-independent, so any real phonebook
 * change re-imports and nothing else does. It is stored per
 * account slot by the caller: a different account has never
 * imported this phonebook, whatever another slot stored.
 */
object ContactsImportPolicy {
    /** One phonebook entry as it would be imported: phone, first, last. */
    data class Entry(
        val phoneNumber: String,
        val firstName: String,
        val lastName: String,
    )

    fun fingerprint(entries: List<Entry>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        entries
            .sortedWith(compareBy({ it.phoneNumber }, { it.firstName }, { it.lastName }))
            .forEach { entry ->
                digest.update(entry.phoneNumber.toByteArray(Charsets.UTF_8))
                digest.update(0)
                digest.update(entry.firstName.toByteArray(Charsets.UTF_8))
                digest.update(0)
                digest.update(entry.lastName.toByteArray(Charsets.UTF_8))
                digest.update(0)
            }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Import when forced (Joe toggled sync on himself), when nothing
     * was ever stored for this slot, or when the phonebook changed.
     */
    fun shouldImport(
        storedFingerprint: String?,
        currentFingerprint: String,
        force: Boolean,
    ): Boolean = force || storedFingerprint != currentFingerprint
}
