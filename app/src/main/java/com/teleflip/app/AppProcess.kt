// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app

import android.app.Application
import android.os.Build
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets

/**
 * Process-name classification for the isolated `:browser` process.
 *
 * Uses [Application.getProcessName] on API 28+ and falls back to
 * `/proc/self/cmdline` on API 26-27 where [Application.getProcessName]
 * does not exist.
 */
object AppProcess {
    const val BROWSER_PROCESS_SUFFIX = ":browser"
    const val BROWSER_WEBVIEW_DATA_SUFFIX = "browser"

    private const val PROC_SELF_CMDLINE = "/proc/self/cmdline"

    fun isBrowserProcessName(processName: String?): Boolean = processName?.endsWith(BROWSER_PROCESS_SUFFIX) == true

    fun parseCmdlineProcessName(rawBytes: ByteArray): String? {
        val nulIndex = rawBytes.indexOf(0.toByte())
        val length = if (nulIndex >= 0) nulIndex else rawBytes.size
        val name = String(rawBytes, 0, length, StandardCharsets.UTF_8).trim()
        return name.ifBlank { null }
    }

    fun resolveProcessName(
        sdkInt: Int = Build.VERSION.SDK_INT,
        api28Provider: () -> String? = ::currentApi28ProcessName,
        cmdlineReader: () -> ByteArray? = ::readProcSelfCmdline,
    ): String? {
        val api28Name =
            if (sdkInt >= Build.VERSION_CODES.P) {
                api28Provider()?.trim()?.ifBlank { null }
            } else {
                null
            }
        return api28Name ?: cmdlineReader()?.let(::parseCmdlineProcessName)
    }

    fun isBrowserProcess(
        sdkInt: Int = Build.VERSION.SDK_INT,
        api28Provider: () -> String? = ::currentApi28ProcessName,
        cmdlineReader: () -> ByteArray? = ::readProcSelfCmdline,
    ): Boolean = isBrowserProcessName(resolveProcessName(sdkInt, api28Provider, cmdlineReader))

    private fun currentApi28ProcessName(): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            null
        }

    private fun readProcSelfCmdline(): ByteArray? =
        try {
            File(PROC_SELF_CMDLINE).readBytes()
        } catch (ignored: IOException) {
            null
        } catch (ignored: SecurityException) {
            null
        }
}
