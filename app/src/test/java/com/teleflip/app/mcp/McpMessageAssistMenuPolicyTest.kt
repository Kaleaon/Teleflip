package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit coverage for [McpMessageAssistMenuPolicy] across configured/unconfigured
 * MCP servers, all [TtsSource] modes, text/caption presence, and photo eligibility.
 */
class McpMessageAssistMenuPolicyTest {
    private val configured = McpConfig(serverUrl = "https://speech.example.com", bearerToken = "tok", enabled = true)
    private val disabledWithUrl = McpConfig(serverUrl = "https://speech.example.com", bearerToken = "tok", enabled = false)
    private val enabledBlankUrl = McpConfig(serverUrl = "", bearerToken = "", enabled = true)
    private val enabledInvalidUrl = McpConfig(serverUrl = "http://public.example.com", bearerToken = "", enabled = true)

    @Test
    fun unconfiguredAutoTextShowsOnDeviceReadAloudAndDirectTranslateOnly() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = disabledWithUrl,
                ttsSource = TtsSource.AUTO,
                hasTextOrCaption = true,
                canDescribePhoto = true,
            )

        assertTrue(visibility.showReadAloud)
        assertTrue(visibility.readAloudOnDeviceOnly)
        assertFalse(visibility.showSummarize)
        assertFalse(visibility.showDescribeImage)
        assertTrue(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.TELEGRAM_DIRECT, visibility.translateAction)
    }

    @Test
    fun unconfiguredDeviceTextShowsOnDeviceReadAloudAndDirectTranslateOnly() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = enabledBlankUrl,
                ttsSource = TtsSource.DEVICE,
                hasTextOrCaption = true,
                canDescribePhoto = true,
            )

        assertTrue(visibility.showReadAloud)
        assertTrue(visibility.readAloudOnDeviceOnly)
        assertFalse(visibility.showSummarize)
        assertFalse(visibility.showDescribeImage)
        assertTrue(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.TELEGRAM_DIRECT, visibility.translateAction)
    }

    @Test
    fun unconfiguredServerTtsHidesReadAloudAndMcpActions() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = enabledInvalidUrl,
                ttsSource = TtsSource.SERVER,
                hasTextOrCaption = true,
                canDescribePhoto = true,
            )

        assertFalse(visibility.showReadAloud)
        assertFalse(visibility.readAloudOnDeviceOnly)
        assertFalse(visibility.showSummarize)
        assertFalse(visibility.showDescribeImage)
        assertTrue(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.TELEGRAM_DIRECT, visibility.translateAction)
    }

    @Test
    fun configuredAutoShowsAllApplicableAssistActionsAndTranslatePicker() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = configured,
                ttsSource = TtsSource.AUTO,
                hasTextOrCaption = true,
                canDescribePhoto = true,
            )

        assertTrue(visibility.showReadAloud)
        assertFalse(visibility.readAloudOnDeviceOnly)
        assertTrue(visibility.showSummarize)
        assertTrue(visibility.showDescribeImage)
        assertTrue(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.PICKER, visibility.translateAction)
    }

    @Test
    fun configuredDeviceMarksReadAloudAsOnDeviceOnly() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = configured,
                ttsSource = TtsSource.DEVICE,
                hasTextOrCaption = true,
                canDescribePhoto = false,
            )

        assertTrue(visibility.showReadAloud)
        assertTrue(visibility.readAloudOnDeviceOnly)
        assertTrue(visibility.showSummarize)
        assertFalse(visibility.showDescribeImage)
        assertTrue(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.PICKER, visibility.translateAction)
    }

    @Test
    fun configuredServerShowsReadAloudWithoutOnDeviceOnlyFlag() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = configured,
                ttsSource = TtsSource.SERVER,
                hasTextOrCaption = true,
                canDescribePhoto = true,
            )

        assertTrue(visibility.showReadAloud)
        assertFalse(visibility.readAloudOnDeviceOnly)
        assertTrue(visibility.showSummarize)
        assertTrue(visibility.showDescribeImage)
        assertTrue(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.PICKER, visibility.translateAction)
    }

    @Test
    fun mediaWithoutTextOrCaptionHidesTextAssistActionsEvenWhenConfigured() {
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = configured,
                ttsSource = TtsSource.AUTO,
                hasTextOrCaption = false,
                canDescribePhoto = true,
            )

        assertFalse(visibility.showReadAloud)
        assertFalse(visibility.readAloudOnDeviceOnly)
        assertFalse(visibility.showSummarize)
        assertTrue(visibility.showDescribeImage)
        assertFalse(visibility.showTranslate)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.PICKER, visibility.translateAction)
    }

    @Test
    fun localHttpServerCountsAsConfigured() {
        val localConfig = McpConfig(serverUrl = "http://127.0.0.1:8080", bearerToken = "", enabled = true)
        val visibility =
            McpMessageAssistMenuPolicy.evaluate(
                mcpConfig = localConfig,
                ttsSource = TtsSource.SERVER,
                hasTextOrCaption = true,
                canDescribePhoto = true,
            )

        assertTrue(visibility.showReadAloud)
        assertTrue(visibility.showSummarize)
        assertTrue(visibility.showDescribeImage)
        assertEquals(McpMessageAssistMenuPolicy.TranslateAction.PICKER, visibility.translateAction)
    }
}
