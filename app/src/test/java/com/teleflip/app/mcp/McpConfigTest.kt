package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpConfigTest {
    @Test
    fun testNormalizeAddsHttpsWhenNoScheme() {
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("example.com"))
    }

    @Test
    fun testNormalizeStripsTrailingSlash() {
        assertEquals("https://example.com", McpConfig.normalizeServerUrl("https://example.com/"))
    }

    @Test
    fun testNormalizeKeepsMcpPath() {
        assertEquals("https://example.com/mcp", McpConfig.normalizeServerUrl("https://example.com/mcp"))
        assertEquals("https://example.com/mcp", McpConfig.normalizeServerUrl("https://example.com/mcp/"))
    }

    @Test
    fun testNormalizeKeepsExplicitPort() {
        assertEquals("https://example.com:8443", McpConfig.normalizeServerUrl("example.com:8443"))
    }

    @Test
    fun testNormalizeRejectsOtherPaths() {
        assertNull(McpConfig.normalizeServerUrl("https://example.com/foo"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com/mcp/extra"))
    }

    @Test
    fun testNormalizeRejectsQueryAndFragment() {
        assertNull(McpConfig.normalizeServerUrl("https://example.com?x=1"))
        assertNull(McpConfig.normalizeServerUrl("https://example.com#frag"))
    }

    @Test
    fun testNormalizeRejectsBlankAndBadScheme() {
        assertNull(McpConfig.normalizeServerUrl(""))
        assertNull(McpConfig.normalizeServerUrl("   "))
        assertNull(McpConfig.normalizeServerUrl("ftp://example.com"))
        assertNull(McpConfig.normalizeServerUrl("not a url at all"))
    }

    @Test
    fun testNormalizeAllowsHttpOnLocalHosts() {
        assertEquals("http://localhost:8000", McpConfig.normalizeServerUrl("http://localhost:8000"))
        assertEquals("http://10.0.0.5:8000", McpConfig.normalizeServerUrl("http://10.0.0.5:8000"))
        assertEquals("http://192.168.1.2", McpConfig.normalizeServerUrl("http://192.168.1.2"))
    }

    @Test
    fun testNormalizeRejectsHttpOnPublicHost() {
        assertNull(McpConfig.normalizeServerUrl("http://example.com"))
    }

    @Test
    fun testNormalizeRejectsHttpOnPrivatePrefixHostnames() {
        // Public hostnames that merely start with a private-range
        // prefix must not qualify for plaintext HTTP.
        assertNull(McpConfig.normalizeServerUrl("http://10.evil.example"))
        assertNull(McpConfig.normalizeServerUrl("http://192.168.evil.example"))
        assertNull(McpConfig.normalizeServerUrl("http://10.0.0.5.evil.example"))
    }

    @Test
    fun testNormalizeRejectsHttpOnMalformedPrivateAddresses() {
        assertNull(McpConfig.normalizeServerUrl("http://10.0.0.256"))
        assertNull(McpConfig.normalizeServerUrl("http://10.0.0"))
        assertNull(McpConfig.normalizeServerUrl("http://010.0.0.1"))
        assertNull(McpConfig.normalizeServerUrl("http://192.168.1"))
        assertNull(McpConfig.normalizeServerUrl("http://172.16.0.5"))
    }

    @Test
    fun testNormalizeAllowsHttpsOnPrivatePrefixHostnames() {
        assertEquals("https://10.evil.example", McpConfig.normalizeServerUrl("https://10.evil.example"))
    }

    @Test
    fun testIsConfiguredNeedsEnabledAndValidUrl() {
        assertTrue(McpConfig.isConfigured(McpConfig("example.com", "", true)))
        assertFalse(McpConfig.isConfigured(McpConfig("example.com", "", false)))
        assertFalse(McpConfig.isConfigured(McpConfig("not a url", "", true)))
        assertFalse(McpConfig.isConfigured(McpConfig("", "", true)))
    }
}
