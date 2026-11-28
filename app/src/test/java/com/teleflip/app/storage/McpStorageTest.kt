package com.teleflip.app.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.mcp.McpConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class McpStorageTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        McpStorage.clearCache()
        val prefs = context.getSharedPreferences("teleflip_mcp_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        McpStorage.clearCache()
    }

    @Test
    fun testDefaultConfigIsDisabledAndEmpty() {
        val config = McpStorage.getConfig(context)
        assertEquals(McpConfig("", "", false), config)
        assertFalse(McpConfig.isConfigured(config))
    }

    @Test
    fun testSaveLoadRoundTrip() {
        val saved = McpConfig("https://example.com", "secret-token", true)
        McpStorage.saveConfig(context, saved)
        assertEquals(saved, McpStorage.getConfig(context))
    }

    @Test
    fun testConfigPersistsAcrossCacheClear() {
        McpStorage.saveConfig(context, McpConfig("example.com", "t", true))
        McpStorage.clearCache()
        assertEquals("example.com", McpStorage.getConfig(context).serverUrl)
    }

    @Test
    fun testTokenIsEncryptedAtRest() {
        McpStorage.saveConfig(context, McpConfig("https://example.com", "secret-token", true))
        val prefs = context.getSharedPreferences("teleflip_mcp_prefs", Context.MODE_PRIVATE)
        val stored = prefs.getString("pref_mcp_bearer_token", null)
        assertNotEquals("secret-token", stored)
        // …and still decrypts back to the token on read.
        assertEquals("secret-token", McpStorage.getConfig(context).bearerToken)
    }

    @Test
    fun testSetEnabledKeepsUrlAndToken() {
        McpStorage.saveConfig(context, McpConfig("https://example.com", "t", true))
        McpStorage.setEnabled(context, false)
        val config = McpStorage.getConfig(context)
        assertFalse(config.enabled)
        assertEquals("https://example.com", config.serverUrl)
        assertEquals("t", config.bearerToken)
        assertFalse(McpConfig.isConfigured(config))
    }

    @Test
    fun testSetEnabledReEnables() {
        McpStorage.saveConfig(context, McpConfig("https://example.com", "t", false))
        McpStorage.setEnabled(context, true)
        assertTrue(McpStorage.getConfig(context).enabled)
        assertTrue(McpConfig.isConfigured(McpStorage.getConfig(context)))
    }
}
