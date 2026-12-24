// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Retained for already-persisted WorkManager requests. Storage switches now leave
 * existing media where it is; automatic migration must not overwrite or delete files.
 */
class MediaMigrationWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = Result.success()

    companion object {
        const val UNIQUE_WORK_NAME = "com.teleflip.app.media_migration_work"
        const val KEY_SOURCE_DIR = "key_source_dir"
        const val KEY_TARGET_DIR = "key_target_dir"
        const val KEY_TARGET_TYPE = "key_target_type"

        private const val SD_RETRY_DELAY_MS = 2000L
        internal const val MAX_SD_RETRY_COUNT = 5

        internal var sdRetryDelayMs: Long = SD_RETRY_DELAY_MS

        private val _isMigrationRunning = AtomicBoolean(false)
        val isMigrationRunning: Boolean
            get() = _isMigrationRunning.get()

        private val _migrationStatusFlow = MutableStateFlow(false)
        val migrationStatusFlow: StateFlow<Boolean> = _migrationStatusFlow.asStateFlow()

        @Suppress("UNUSED_PARAMETER")
        fun enqueue(
            context: Context,
            sourceDir: File,
            targetDir: File,
            targetType: StorageLocationType,
        ): Boolean = false

        fun resetStateForTests() {
            _isMigrationRunning.set(false)
            _migrationStatusFlow.value = false
            sdRetryDelayMs = SD_RETRY_DELAY_MS
        }

        fun setMigrationRunningForTests(running: Boolean) {
            _isMigrationRunning.set(running)
            _migrationStatusFlow.value = running
        }
    }
}
