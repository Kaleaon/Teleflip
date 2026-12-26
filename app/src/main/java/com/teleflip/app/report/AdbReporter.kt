package com.teleflip.app.report

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.teleflip.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.BufferedWriter
import java.io.File
import java.io.FileWriter
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object AdbReporter {
    const val TAG = "TELEFLIP_REPORT"
    private var logFile: File? = null

    /**
     * Structured-report queue, next to the log file (same dir).
     * Null until [setLogFile] runs — a crash/error before [init] is
     * logged only, never queued.
     */
    private var reportQueue: ReportQueue? = null
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val logQueue = ConcurrentLinkedQueue<String>()
    private val signalChannel = Channel<Unit>(Channel.UNLIMITED)

    private val fileLock = Any()
    private var writer: BufferedWriter? = null

    private const val WORKER_THREAD_NAME = "AdbReporter-Worker"

    private val workerExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, WORKER_THREAD_NAME).apply { isDaemon = true }
        }
    private val workerScope =
        CoroutineScope(
            workerExecutor.asCoroutineDispatcher() + SupervisorJob() +
                CoroutineFailureHandler.handler("AdbReporter"),
        )

    init {
        workerScope.launch {
            for (signal in signalChannel) {
                drainQueue()
            }
        }
    }

    /**
     * Crash-report port (P-01): whether the uncaught handler is
     * installed in this process, and the handler it chains to.
     * Guarded by [handlerLock]: [init] runs on the main thread
     * from both TeleFlipApp and MainActivity, and tests install
     * from the test thread.
     */
    private val handlerLock = Any()
    private var handlerInstalled = false
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    /**
     * Crash-report port (P-02/P-06): whether the previous-run
     * inspection may run. [resetForTest] disables it — inspection
     * must never fire a real send from a test (spec §5.4) — and a
     * real [init] re-enables it. [inspectionArmed] is the check
     * [inspectPreviousRun] starts with.
     */
    private var inspectionDisabledForTest = false

    /**
     * Breadcrumb ring (crash-report port P-04, spec §5.3): the
     * "what just happened" trail, attached to every captured
     * report in [enqueueReport]. In-memory only, no init needed —
     * a breadcrumb recorded before [init] still lands.
     */
    private val breadcrumbs = Breadcrumbs()

    /**
     * Installs the global uncaught handler exactly once per process
     * (P-01). A second call — the MainActivity init after
     * TeleFlipApp's — is a no-op, and an already-installed handler
     * of ours is kept rather than double-wrapped (Linkpoint's
     * unwrap rule); its chained handler is recovered so
     * [resetForTest] still restores the right one. No Context
     * needed, so tests can drive it directly.
     */
    internal fun installUncaughtHandler() {
        synchronized(handlerLock) {
            if (handlerInstalled) return
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is CrashUncaughtHandler) {
                previousHandler = current.previous
                handlerInstalled = true
                return
            }
            previousHandler = current
            Thread.setDefaultUncaughtExceptionHandler(CrashUncaughtHandler(current))
            handlerInstalled = true
            // Crash-report port (P-04, spec §5.3): the install
            // itself is the first breadcrumb — a crash report
            // then shows the handler was in place.
            recordBreadcrumb("lifecycle", "crash handler installed")
        }
    }

    /**
     * Records one breadcrumb (crash-report port P-04, spec §5.3)
     * — `"<category>: <message>"`, sanitized and capped at 240
     * chars by [Breadcrumbs], oldest evicted past 60. Call sites
     * sit next to the existing `reportInfo` points (TeleFlipApp
     * lifecycle, TelegramManager start / client / connection /
     * auth, update check, flush attempts, captures). Never throws.
     */
    @JvmStatic
    fun recordBreadcrumb(
        category: String,
        message: String,
    ) {
        try {
            breadcrumbs.record(category, message)
        } catch (_: Throwable) {
            // Breadcrumbs are diagnostics; never break the caller.
        }
    }

    /** A copy of the breadcrumb ring, oldest first — tests and [enqueueReport]. */
    internal fun breadcrumbsSnapshot(): List<String> = breadcrumbs.snapshot()

    @JvmStatic
    fun init(context: Context) {
        try {
            // Crash-report port (P-02/P-06): a real init re-arms
            // the previous-run inspection; tests disable it again
            // in resetForTest.
            inspectionDisabledForTest = false
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            setLogFile(File(dir, "teleflip_reports.log"))

            // Crash-report port (P-01): the handler installs here
            // (TeleFlipApp.onCreate calls init first) and exactly
            // once — a second init (MainActivity) re-attaches the
            // log file / queue but does not re-wrap the handler.
            installUncaughtHandler()

            reportInfo("AdbReporter", "Error reporting initialized. Log file: ${logFile?.absolutePath}")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to initialize AdbReporter: ${e.message}")
        }
    }

    /**
     * Crash-report port (P-02/P-06, spec §5.4): inspects the
     * previous run's exit and files a report when it ended
     * uncleanly — on API 30+ from the platform's exit reasons
     * ([inspectApi30Exits]), on older APIs from the
     * clean-shutdown marker ([CleanShutdownMarker]). Called from
     * [TeleFlipApp.onCreate] after [init], before TelegramManager
     * starts, so a crash in the startup path itself is still
     * caught by the next launch. A no-op when the queue is not
     * attached or after [resetForTest] (a test must never fire a
     * real send), and never throws — an inspection failure must
     * never break app start.
     */
    @JvmStatic
    fun inspectPreviousRun(context: Context) {
        if (!inspectionArmed()) return
        val appContext = context.applicationContext ?: context
        val startupToken = CleanShutdownMarker.beginStartupInspection()
        val posted = postToWorker { executeStartupInspection(appContext, startupToken) }
        if (!posted) CleanShutdownMarker.cancelStartupInspectionIfPending(startupToken)
    }

    /** Whether [inspectPreviousRun] may run: a queue is attached and no test reset disabled it. */
    internal fun inspectionArmed(): Boolean = reportQueue != null && !inspectionDisabledForTest

    /**
     * Enqueues a previous-run exit report (crash-report port
     * P-02/P-06, spec §5.4): a CRASH report with component
     * "SystemExit", the exit's message and trace, the recent log
     * tail, and the current breadcrumbs — then triggers the
     * after-capture flush, like [reportError]/[reportCrash].
     * Internal so the marker tests can drive it directly; the
     * caller is [inspectPreviousRun] (API-30 exit records and
     * the clean-shutdown marker). Never throws.
     */
    internal fun enqueueSystemExitReport(
        message: String,
        stackTrace: String?,
    ) {
        enqueueReport(ReportKind.CRASH, SYSTEM_EXIT_COMPONENT, message, stackTrace)
        afterCaptureFlush()
    }

    @JvmStatic
    fun setLogFile(file: File) {
        val targetPath = file.absolutePath
        val attached =
            synchronized(fileLock) {
                if (logFile?.absolutePath == targetPath && reportQueue != null) {
                    return
                }
                closeWriterQuietly()
                logFile = file
                // The structured-report queue lives next to the log file,
                // so a queued report and its log tail share one dir.
                reportQueue = file.parentFile?.let { ReportQueue(it) }
                true
            }
        if (attached) {
            postToWorker {
                synchronized(fileLock) {
                    if (logFile?.absolutePath == targetPath) {
                        trimLogFileIfNeeded()
                    }
                }
            }
        }
    }

    /**
     * Trims the report log back to [LogFileCap.MAX_LOG_FILE_BYTES]
     * when it grew past [thresholdBytes] (SEC-08). Runs with the writer
     * closed and under [fileLock], so no write can race the rewrite; the
     * next write reopens the writer in append mode.
     */
    private fun trimLogFileIfNeeded(thresholdBytes: Long = LogFileCap.MAX_LOG_FILE_BYTES.toLong()) {
        val file = logFile ?: return
        try {
            if (!file.exists() || file.length() <= thresholdBytes) {
                return
            }
            closeWriterQuietly()
            LogFileCap.trimFileInPlace(file, LogFileCap.MAX_LOG_FILE_BYTES)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to trim report log file: ${e.message}")
        } catch (_: OutOfMemoryError) {
            Log.e(TAG, "Failed to trim report log file: out of memory")
        }
    }

    private fun trimLogFileIfRuntimeThresholdExceeded() {
        synchronized(fileLock) {
            val file = logFile ?: return
            if (LogFileCap.needsRuntimeTrim(file.length())) {
                trimLogFileIfNeeded(LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES.toLong())
            }
        }
    }

    private fun formatLogLine(
        level: String,
        component: String,
        message: String,
    ): String {
        val timestamp =
            synchronized(dateFormat) {
                dateFormat.format(Date())
            }
        return "[$timestamp] [$level] [$component] $message"
    }

    private fun writeLog(
        level: String,
        component: String,
        message: String,
        throwable: Throwable? = null,
        bannerChar: Char? = null,
        syncFlush: Boolean = false,
    ) {
        val safeMessage = ReportRedactor.redact(message)
        val logLine = formatLogLine(level, component, safeMessage)
        val fileContent = emitLogcatAndFormatContent(TAG, level, logLine, throwable, bannerChar)
        writeToFile(fileContent, syncFlush = syncFlush)
    }

    @JvmStatic
    @JvmOverloads
    fun reportPopup(
        source: String,
        message: String,
        isError: Boolean = false,
    ) {
        val level = if (isError) "ERROR_POPUP" else "INFO_POPUP"
        val bannerChar = if (isError) '-' else null
        writeLog(level, source, message, bannerChar = bannerChar, syncFlush = isError)
    }

    @JvmStatic
    @JvmOverloads
    fun reportError(
        component: String,
        message: String,
        throwable: Throwable? = null,
    ) {
        val stackTrace = throwable?.let { formatRedactedStackTrace(it) }
        val safeMessage = ReportRedactor.redact(message)
        val logLine = formatLogLine("ERROR", component, safeMessage)
        val fileContent =
            emitLogcatAndFormatContent(
                tag = TAG,
                level = "ERROR",
                logLine = logLine,
                throwable = throwable,
                bannerChar = '=',
                precomputedStackTrace = stackTrace,
            )
        recordBreadcrumb("capture", "${ReportKind.ERROR} in $component")
        val capturedBreadcrumbs = breadcrumbsSnapshot()
        postToWorker {
            flushSync(fileContent)
            enqueueReport(ReportKind.ERROR, component, message, stackTrace, capturedBreadcrumbs)
            afterCaptureFlush()
            trimLogFileIfRuntimeThresholdExceeded()
        }
    }

    @JvmStatic
    fun reportWarning(
        component: String,
        message: String,
    ) {
        writeLog("WARN", component, message)
    }

    @JvmStatic
    fun reportInfo(
        component: String,
        message: String,
    ) {
        writeLog("INFO", component, message)
    }

    @JvmStatic
    fun reportCrash(
        contextInfo: String,
        throwable: Throwable,
    ) {
        writeLog("FATAL CRASH", contextInfo, throwable.message ?: "null", throwable = throwable, bannerChar = '!', syncFlush = true)
        enqueueReport(ReportKind.CRASH, contextInfo, throwable.message ?: "null", throwable)
        afterCaptureFlush()
    }

    private fun enqueueReport(
        kind: ReportKind,
        component: String,
        message: String,
        throwable: Throwable?,
    ) {
        enqueueReport(kind, component, message, throwable?.let { formatRedactedStackTrace(it) })
    }

    /**
     * Appends a structured [BugReport] for a crash or error to the
     * on-device queue (item 6), with the recent log tail attached.
     * Synchronous on purpose: on the crash path the process dies
     * right after this returns, so a background write would be lost.
     * Never throws — a queue failure must never become a second
     * crash; the log file already holds the same report line.
     */
    private fun enqueueReport(
        kind: ReportKind,
        component: String,
        message: String,
        stackTrace: String?,
        preCapturedBreadcrumbs: List<String>? = null,
    ) {
        try {
            val queue = reportQueue ?: return
            val logTail =
                try {
                    getRecentLogs(REPORT_LOG_TAIL_LINES)
                        .filter { it != "No errors recorded." }
                } catch (_: Exception) {
                    emptyList()
                }
            // Crash-report port (P-04, spec §5.3): the capture
            // itself is the last breadcrumb, recorded before the
            // snapshot is taken — the report carries its own
            // capture as the trail's final line.
            val trail =
                preCapturedBreadcrumbs ?: run {
                    recordBreadcrumb("capture", "$kind in $component")
                    breadcrumbsSnapshot()
                }
            val report =
                BugReport.create(
                    BugReportDetails(
                        kind = kind,
                        component = component,
                        message = message,
                        stackTrace = stackTrace,
                        logTail = logTail,
                        appVersion = BuildConfig.VERSION_NAME,
                        appVersionCode = BuildConfig.VERSION_CODE,
                        deviceModel = Build.MODEL ?: "unknown",
                        deviceApi = Build.VERSION.SDK_INT,
                        breadcrumbs = trail,
                    ),
                )
            queue.enqueue(report)
        } catch (_: Exception) {
            Log.e(TAG, "Failed to enqueue bug report")
        } catch (_: OutOfMemoryError) {
            Log.e(TAG, "Failed to enqueue bug report: out of memory")
        }
    }

    /**
     * Number of structured bug reports currently queued (item 6) —
     * the launch re-offer and the Settings entry read this. Never
     * throws: a queue failure reads as empty, never as a crash.
     */
    @JvmStatic
    fun pendingReportCount(): Int =
        try {
            reportQueue?.pending()?.size ?: 0
        } catch (_: Exception) {
            0
        }

    /**
     * The oldest queued bug report, or null when the queue is empty
     * — the send step always works oldest-first. Never throws.
     */
    @JvmStatic
    fun oldestPendingReport(): BugReport? =
        try {
            reportQueue?.pending()?.firstOrNull()
        } catch (_: Exception) {
            null
        }

    /**
     * Drops the queued report with [id] — the send step's
     * confirmation, called only once the shell confirms the mail was
     * sent (or the endpoint answered 200). Returns false only on an
     * I/O error; a missing queue or an unknown id still returns
     * true. Never throws.
     */
    @JvmStatic
    fun dropReport(id: String): Boolean =
        try {
            reportQueue?.remove(setOf(id)) ?: true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            // An Error, not an Exception: uncaught, it killed
            // the app from the reporter thread (Dec 12, 2026).
            false
        }

    /**
     * Queued reports, oldest first — the re-offer at launch and the
     * mail-composer send step read through here. Empty before [init].
     * Never throws.
     */
    @JvmStatic
    fun pendingReports(): List<BugReport> =
        try {
            reportQueue?.pending() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        } catch (_: OutOfMemoryError) {
            // An Error, not an Exception: uncaught, it killed
            // the app from the reporter thread (Dec 12, 2026).
            emptyList()
        }

    /**
     * Drops the reports whose ids are in [ids] — the ones Joe confirmed
     * were sent. True when there was no queue to drop from. Never throws.
     */
    @JvmStatic
    fun removeReports(ids: Set<String>): Boolean =
        try {
            reportQueue?.remove(ids) ?: true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            // An Error, not an Exception: uncaught, it killed
            // the app from the reporter thread (Dec 12, 2026).
            false
        }

    /** Drops every queued report. Never throws. */
    @JvmStatic
    fun clearQueuedReports(): Boolean =
        try {
            reportQueue?.clear() ?: true
        } catch (_: Exception) {
            false
        } catch (_: OutOfMemoryError) {
            // An Error, not an Exception: uncaught, it killed
            // the app from the reporter thread (Dec 12, 2026).
            false
        }

    /**
     * After-capture flush trigger (spec §6 step 3): [reportError] and
     * [reportCrash] run this right after enqueueing, so a captured
     * report goes out on the next flush without waiting for a launch
     * or a reconnect. The default posts the real flush to
     * [workerExecutor] — no network ever runs on the calling thread,
     * so calling it from the dying thread on the crash path is safe
     * (the Runnable may not run before the process dies; the report
     * stays queued and the launch flush picks it up).
     *
     * Replaceable in tests so a capture never fires a real network
     * attempt from a unit test; [resetForTest] restores the no-op.
     */
    internal var afterCaptureFlush: () -> Unit = { flushQueuedReports() }

    /**
     * True while a flush is posted to [workerExecutor] but not yet
     * started. Flush triggers (launch, after-capture, reconnect)
     * coalesce: at most one flush waits behind the running one,
     * so a reconnect flap cannot queue a line of flushes that
     * each re-read the whole queue on a saturated heap — on
     * Dec 12, 2026 two queued flushes OOM'd back to back, the
     * second on the executor's replacement thread. Cleared when
     * [flushQueuedReportsNow] starts, so a trigger during a
     * running flush still posts one follow-up.
     */
    private val flushQueued = AtomicBoolean(false)

    /**
     * Flushes queued bug reports to the auto-send endpoint (§6) on
     * the [workerExecutor] background thread — never on the UI
     * thread, and never from the dying thread on the crash path
     * (capture enqueues synchronously; the triggers are the launch
     * flush, the after-capture trigger, and the connectivity
     * callback — spec step 3). A blank key or endpoint is a silent
     * no-op (queue-only). Never throws.
     */
    @JvmStatic
    fun flushQueuedReports() {
        if (!flushQueued.compareAndSet(false, true)) return
        try {
            workerExecutor.execute { flushQueuedReportsNow() }
        } catch (_: Exception) {
            flushQueued.set(false)
        } catch (_: OutOfMemoryError) {
            flushQueued.set(false)
        }
    }

    /**
     * The synchronous flush core, run on [workerExecutor] by
     * [flushQueuedReports]. The [send] seam and the [appKey] /
     * [endpoint] defaults exist so tests can drive the real queue
     * with a fake sender; production callers use the no-arg
     * [flushQueuedReports]. Never throws.
     */
    internal fun flushQueuedReportsNow(
        appKey: String = BuildConfig.BUG_REPORT_KEY,
        endpoint: String = ReportHttpSender.DEFAULT_ENDPOINT,
        send: (BugReport, String, String) -> SendResult = { report, key, ep -> ReportHttpSender.send(report, key, ep) },
    ) {
        flushQueued.set(false)
        try {
            // One queue read per flush, shared by the breadcrumb
            // and the walk: the old shape read (and decoded) the
            // whole queue twice per attempt.
            val queued = pendingReports()
            // Crash-report port (P-04, spec §5.3): the flush
            // attempt itself is a breadcrumb, and the outcome
            // lines (422 / oversized drop) trail alongside the
            // ReportFlush log lines.
            recordBreadcrumb("flush", "attempt (${queued.size} queued)")
            ReportFlusher.flush(
                pending = { queued },
                drop = { id -> dropReport(id) },
                appKey = appKey,
                endpoint = endpoint,
                send = send,
                log = { message ->
                    reportInfo("ReportFlush", message)
                    recordBreadcrumb("flush", message)
                },
            )
        } catch (_: Exception) {
            Log.e(TAG, "Failed to flush queued bug reports")
        } catch (_: OutOfMemoryError) {
            // Heap saturated: drop this attempt quietly. The
            // reports stay queued for the next trigger; the
            // reporter must never be what kills the app.
            Log.e(TAG, "Flush skipped: out of memory")
        }
    }

    private const val BLOCK_SIZE = 4096

    /** Upper bound on bytes read for a tail slice so a newline-less corrupt log cannot OOM. */
    private const val MAX_TAIL_READ_BYTES = 2L * 1024 * 1024

    /** Log lines attached to a queued report (same as the default tail). */
    private const val REPORT_LOG_TAIL_LINES = 30

    /** Component for previous-run exit reports (spec §3). */
    private const val SYSTEM_EXIT_COMPONENT: String = "SystemExit"

    @JvmStatic
    @JvmOverloads
    fun getRecentLogs(maxLines: Int = 30): List<String> {
        if (maxLines <= 0) return emptyList()
        return try {
            flushSync()
            synchronized(fileLock) {
                val file = logFile
                if (file != null && file.exists() && file.length() > 0L) {
                    val lines = readTailLines(file, maxLines)
                    if (lines.isNotEmpty()) lines else listOf("No errors recorded.")
                } else {
                    listOf("No errors recorded.")
                }
            }
        } catch (e: Exception) {
            listOf("Error reading log: ${e.message}")
        } catch (_: OutOfMemoryError) {
            listOf("Error reading log: out of memory")
        }
    }

    private fun readTailLines(
        file: File,
        maxLines: Int,
    ): List<String> {
        RandomAccessFile(file, "r").use { raf ->
            val fileLength = raf.length()
            if (fileLength == 0L) {
                return emptyList()
            }

            raf.seek(fileLength - 1)
            val lastByte = raf.read()
            if (lastByte == -1) {
                return emptyList()
            }
            val targetNewlines = if (lastByte == '\n'.code) maxLines + 1 else maxLines

            var newlinesFound = 0
            var targetNewlinePos = -1L
            var currentPos = fileLength
            val buffer = ByteArray(BLOCK_SIZE)

            while (currentPos > 0 && newlinesFound < targetNewlines) {
                val readSize = minOf(currentPos, BLOCK_SIZE.toLong()).toInt()
                val blockStart = currentPos - readSize
                raf.seek(blockStart)
                var bytesRead = 0
                while (bytesRead < readSize) {
                    val r = raf.read(buffer, bytesRead, readSize - bytesRead)
                    if (r <= 0) break
                    bytesRead += r
                }

                for (i in bytesRead - 1 downTo 0) {
                    if (buffer[i] == '\n'.code.toByte()) {
                        newlinesFound++
                        if (newlinesFound == targetNewlines) {
                            targetNewlinePos = blockStart + i
                            break
                        }
                    }
                }

                currentPos = blockStart
            }

            val startOffset = if (targetNewlinePos >= 0) targetNewlinePos + 1 else 0L
            val endOffset = minOf(fileLength, raf.length())
            val rawBytesToRead = endOffset - startOffset
            if (rawBytesToRead <= 0L) {
                return emptyList()
            }

            val capped = rawBytesToRead > MAX_TAIL_READ_BYTES
            val effectiveStart = if (capped) endOffset - MAX_TAIL_READ_BYTES else startOffset
            val bytesToRead = (endOffset - effectiveStart).toInt()

            val tailBytes = ByteArray(bytesToRead)
            raf.seek(effectiveStart)
            var readTotal = 0
            while (readTotal < bytesToRead) {
                val r = raf.read(tailBytes, readTotal, bytesToRead - readTotal)
                if (r <= 0) break
                readTotal += r
            }
            if (readTotal <= 0) {
                return emptyList()
            }

            var decodeOffset = 0
            if (capped) {
                while (decodeOffset < readTotal && (tailBytes[decodeOffset].toInt() and 0xC0) == 0x80) {
                    decodeOffset++
                }
            }

            val text = String(tailBytes, decodeOffset, readTotal - decodeOffset, Charsets.UTF_8)
            val lines = text.reader().readLines()
            return if (lines.size > maxLines) lines.takeLast(maxLines) else lines
        }
    }

    @JvmStatic
    fun flush() {
        flushSync()
    }

    @JvmStatic
    fun resetForTest() {
        synchronized(fileLock) {
            closeWriterQuietly()
            logQueue.clear()
            while (signalChannel.tryReceive().isSuccess) { }
            logFile = null
            reportQueue = null
            // Crash-report port (P-02/P-06): the previous-run
            // inspection stays off until a real init re-arms it —
            // a test must never fire a real send (spec §5.4).
            inspectionDisabledForTest = true
            // The breadcrumb ring is test state too: a capture in
            // one test must not trail into the next suite's report.
            breadcrumbs.clear()
            // Tests never fire a real flush from a capture: the
            // trigger is a no-op until a test installs its own.
            afterCaptureFlush = { }
        }
        // The handler is JVM-wide: a test that installed it must
        // not leak it into the next suite. Restore the handler
        // that was default before the install, but only when ours
        // is still the current one — never clobber a replacement.
        synchronized(handlerLock) {
            if (handlerInstalled) {
                val current = Thread.getDefaultUncaughtExceptionHandler()
                if (current is CrashUncaughtHandler) {
                    Thread.setDefaultUncaughtExceptionHandler(previousHandler)
                }
                handlerInstalled = false
                previousHandler = null
            }
        }
        if (Thread.currentThread().name != WORKER_THREAD_NAME) {
            awaitWorkerForTest()
        }
        CleanShutdownMarker.resetForTest()
    }

    /**
     * Barrier for unit tests that assert on async work posted to [workerExecutor]
     * (startup trim, previous-run inspection, [reportError], or queued flushes).
     */
    internal fun awaitWorkerForTest(timeoutMs: Long = 5_000L) {
        val latch = CountDownLatch(1)
        postToWorker { latch.countDown() }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun postToWorker(task: () -> Unit): Boolean =
        try {
            workerExecutor.execute(task)
            true
        } catch (_: Exception) {
            Log.e(TAG, "Failed to post task to AdbReporter worker")
            false
        } catch (_: OutOfMemoryError) {
            Log.e(TAG, "Failed to post task to AdbReporter worker: out of memory")
            false
        }

    private fun writeToFile(
        text: String,
        syncFlush: Boolean = false,
    ) {
        if (syncFlush) {
            flushSync(text)
        } else {
            logQueue.add(text)
            signalChannel.trySend(Unit)
        }
    }

    fun flushSync(extraText: String? = null) {
        synchronized(fileLock) {
            val file = logFile ?: return
            if (writer == null && logQueue.isEmpty() && extraText == null) {
                return
            }
            try {
                if (writer == null) {
                    writer = BufferedWriter(FileWriter(file, true))
                }
                val activeWriter = writer!!
                while (true) {
                    val item = logQueue.poll() ?: break
                    activeWriter.write(item)
                }
                if (extraText != null) {
                    activeWriter.write(extraText)
                }
                activeWriter.flush()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write report to file in flushSync: ${e.message}")
                closeWriterQuietly()
            }
        }
    }

    private fun drainQueue() {
        synchronized(fileLock) {
            val file = logFile ?: return
            if (writer == null && logQueue.isEmpty()) {
                return
            }
            try {
                if (writer == null) {
                    writer = BufferedWriter(FileWriter(file, true))
                }
                val activeWriter = writer!!
                var writtenAny = false
                while (true) {
                    val item = logQueue.poll() ?: break
                    activeWriter.write(item)
                    writtenAny = true
                }
                if (writtenAny) {
                    activeWriter.flush()
                    if (LogFileCap.needsRuntimeTrim(file.length())) {
                        trimLogFileIfNeeded(LogFileCap.RUNTIME_TRIM_THRESHOLD_BYTES.toLong())
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write report to file: ${e.message}")
                closeWriterQuietly()
            } catch (_: OutOfMemoryError) {
                Log.e(TAG, "Failed to write report to file: out of memory")
                closeWriterQuietly()
            }
        }
    }

    private fun closeWriterQuietly() {
        try {
            writer?.close()
        } catch (_: Exception) {
        }
        writer = null
    }
}

private const val PREFS_NAME: String = "teleflip_prefs"
private const val PREF_LAST_EXIT_TIMESTAMP_MS: String = "pref_last_exit_timestamp_ms"

@RequiresApi(Build.VERSION_CODES.R)
private fun inspectApi30Exits(context: Context): List<Long> {
    return try {
        val records = Api30ExitInspector.fetchHistoricalRecords(context)
        if (records.isEmpty()) return emptyList()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val watermark = prefs.getLong(PREF_LAST_EXIT_TIMESTAMP_MS, 0L)
        val recentJvmCrashes =
            AdbReporter
                .pendingReports()
                .filter { it.kind == ReportKind.CRASH }
                .map { it.epochMs }
        val decisions = ProcessExitInspector.decide(records, watermark, recentJvmCrashes)
        for (decision in decisions) {
            AdbReporter.enqueueSystemExitReport(decision.message, decision.stackTrace)
        }
        val maxSeen = records.maxOfOrNull { it.timestampMs } ?: watermark
        if (maxSeen > watermark) {
            prefs.edit().putLong(PREF_LAST_EXIT_TIMESTAMP_MS, maxSeen).apply()
        }
        decisions.map { it.timestampMs }
    } catch (_: Throwable) {
        Log.e(AdbReporter.TAG, "Failed to inspect previous process exits")
        emptyList()
    }
}

private fun executeStartupInspection(
    appContext: Context,
    startupToken: Any,
) {
    try {
        if (!AdbReporter.inspectionArmed()) return
        val covering =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                inspectApi30Exits(appContext)
            } else {
                emptyList()
            }
        val finding =
            CleanShutdownMarker.completeStartupInspection(
                appContext.filesDir,
                covering,
                startupToken,
            )
        if (finding != null && finding.reportOwed) {
            AdbReporter.enqueueSystemExitReport(CleanShutdownMarker.messageFor(finding), null)
        }
    } catch (_: Throwable) {
        // Throwable, not Exception (1.1.4): a linkage Error in
        // this path must never take the app down with it — the
        // reporter is a witness, never a cause.
        Log.e(AdbReporter.TAG, "Failed to inspect previous run exit")
    } finally {
        CleanShutdownMarker.cancelStartupInspectionIfPending(startupToken)
    }
}

private class CrashUncaughtHandler(
    val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(
        thread: Thread,
        throwable: Throwable,
    ) {
        AdbReporter.reportCrash("Thread: ${thread.name}", throwable)
        previous?.uncaughtException(thread, throwable)
    }
}

private fun emitLogcatAndFormatContent(
    tag: String,
    level: String,
    logLine: String,
    throwable: Throwable? = null,
    bannerChar: Char? = null,
    precomputedStackTrace: String? = null,
): String {
    if (bannerChar != null) {
        val banner = bannerChar.toString().repeat(50)
        Log.e(tag, banner)
        Log.e(tag, logLine)
        throwable?.let {
            Log.e(tag, Log.getStackTraceString(it))
        }
        Log.e(tag, banner)
    } else {
        when (level) {
            "WARN" -> Log.w(tag, logLine)
            "INFO", "INFO_POPUP" -> Log.i(tag, logLine)
            else -> Log.e(tag, logLine)
        }
    }

    return if (throwable != null) {
        val stackTrace = precomputedStackTrace ?: formatRedactedStackTrace(throwable)
        if (stackTrace.isNotEmpty()) "$logLine\n$stackTrace\n" else "$logLine\n"
    } else {
        "$logLine\n"
    }
}

private fun formatRedactedStackTrace(throwable: Throwable): String {
    val str: String? =
        try {
            Log.getStackTraceString(throwable)
        } catch (_: Throwable) {
            null
        }
    val trace = if (!str.isNullOrEmpty()) str else throwable.stackTraceToString()
    // Stack traces can carry values (e.g. a failing call's
    // arguments): redact them like every other queued line.
    return ReportRedactor.redact(trace)
}
