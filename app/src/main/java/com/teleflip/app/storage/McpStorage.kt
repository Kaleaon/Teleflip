package com.teleflip.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.TtsSource

/**
 * MCP server settings (Phase 3a).
 *
 * Modelled on [BrowserStorage]: its own SharedPreferences file,
 * `@Synchronized` accessors, a `@Volatile` cached config, [clearCache]
 * for tests. The server URL is stored PLAIN — a URL is not a secret.
 * The bearer token IS a secret: it is encrypted with the already public
 * `ProxyStorage.encrypt` / `decrypt` helpers, never copied inline.
 * Do not copy the AES code here; call it.
 */
object McpStorage {
    @Volatile
    private var cachedConfig: McpConfig? = null

    @Synchronized
    fun clearCache() {
        cachedConfig = null
    }

    @Synchronized
    fun getConfig(context: Context): McpConfig {
        cachedConfig?.let { return it }
        val prefs = getPrefs(context)
        val config =
            McpConfig(
                serverUrl = prefs.getString(PREF_SERVER_URL, "").orEmpty(),
                bearerToken = ProxyStorage.decrypt(prefs.getString(PREF_BEARER_TOKEN, "").orEmpty()),
                enabled = prefs.getBoolean(PREF_ENABLED, false),
            )
        cachedConfig = config
        return config
    }

    @Synchronized
    fun saveConfig(
        context: Context,
        config: McpConfig,
    ) {
        cachedConfig = config
        getPrefs(context)
            .edit()
            .putString(PREF_SERVER_URL, config.serverUrl)
            .putString(PREF_BEARER_TOKEN, ProxyStorage.encrypt(config.bearerToken))
            .putBoolean(PREF_ENABLED, config.enabled)
            .apply()
    }

    @Synchronized
    fun setEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        saveConfig(context, getConfig(context).copy(enabled = enabled))
    }

    /**
     * Read-aloud voice source (Phase 5b). A plain preference, not a
     * secret — stored as the enum name, no encryption. An unrecognised
     * stored value reads as [TtsSource.AUTO].
     */
    @Synchronized
    fun getTtsSource(context: Context): TtsSource {
        val name = getPrefs(context).getString(PREF_TTS_SOURCE, TtsSource.AUTO.name).orEmpty()
        return try {
            TtsSource.valueOf(name)
        } catch (ignored: IllegalArgumentException) {
            TtsSource.AUTO
        }
    }

    @Synchronized
    fun saveTtsSource(
        context: Context,
        source: TtsSource,
    ) {
        getPrefs(context).edit().putString(PREF_TTS_SOURCE, source.name).apply()
    }
}

private const val PREFS_NAME = "teleflip_mcp_prefs"
private const val PREF_SERVER_URL = "pref_mcp_server_url"
private const val PREF_BEARER_TOKEN = "pref_mcp_bearer_token"
private const val PREF_ENABLED = "pref_mcp_enabled"
private const val PREF_TTS_SOURCE = "pref_tts_source"

private fun getPrefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
