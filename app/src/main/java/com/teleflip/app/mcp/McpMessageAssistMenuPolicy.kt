package com.teleflip.app.mcp

/**
 * Pure visibility and routing policy for MCP-backed assist actions in the
 * per-message options menu. No Android imports, so this file is covered by
 * plain-JUnit tests.
 */
object McpMessageAssistMenuPolicy {
    enum class TranslateAction {
        /** Route directly to native TDLib translation. */
        TELEGRAM_DIRECT,

        /** Offer a two-option picker between Telegram and the MCP Speech server. */
        PICKER,
    }

    data class Visibility(
        val showReadAloud: Boolean,
        val readAloudOnDeviceOnly: Boolean,
        val showSummarize: Boolean,
        val showDescribeImage: Boolean,
        val showTranslate: Boolean,
        val translateAction: TranslateAction,
    )

    fun evaluate(
        mcpConfig: McpConfig,
        ttsSource: TtsSource,
        hasTextOrCaption: Boolean,
        canDescribePhoto: Boolean,
    ): Visibility =
        evaluate(
            mcpConfigured = McpConfig.isConfigured(mcpConfig),
            ttsSource = ttsSource,
            hasTextOrCaption = hasTextOrCaption,
            canDescribePhoto = canDescribePhoto,
        )

    fun evaluate(
        mcpConfigured: Boolean,
        ttsSource: TtsSource,
        hasTextOrCaption: Boolean,
        canDescribePhoto: Boolean,
    ): Visibility {
        val allowReadAloud = ttsSource != TtsSource.SERVER || mcpConfigured
        val showReadAloud = hasTextOrCaption && allowReadAloud
        val readAloudOnDeviceOnly = showReadAloud && (!mcpConfigured || ttsSource == TtsSource.DEVICE)
        return Visibility(
            showReadAloud = showReadAloud,
            readAloudOnDeviceOnly = readAloudOnDeviceOnly,
            showSummarize = hasTextOrCaption && mcpConfigured,
            showDescribeImage = canDescribePhoto && mcpConfigured,
            showTranslate = hasTextOrCaption,
            translateAction = if (mcpConfigured) TranslateAction.PICKER else TranslateAction.TELEGRAM_DIRECT,
        )
    }
}
