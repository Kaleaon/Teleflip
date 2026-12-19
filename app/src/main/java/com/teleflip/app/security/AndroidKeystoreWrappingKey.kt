// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Shared Android Keystore AES-GCM wrapping key helper for [CredentialStore]
 * and [DatabaseKeyStore].
 *
 * Each store passes its own key alias so credential wrapping keys and TDLib
 * database wrapping keys remain isolated while sharing a single Keystore
 * lookup and key-generation implementation.
 */
internal object AndroidKeystoreWrappingKey {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"

    /**
     * Load an existing AES-GCM wrapping key for [alias] from `AndroidKeyStore`,
     * or generate a new one if absent. Returns null on any exception — never throws.
     */
    fun loadOrGenerate(alias: String): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER)
            keyStore.load(null)
            (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec =
                KeyGenParameterSpec
                    .Builder(
                        alias,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            generator.init(spec)
            generator.generateKey()
        } catch (_: Exception) {
            null
        }
    }
}
