package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.export.ChatExportEngine
import com.teleflip.app.export.ExportFormat
import com.teleflip.app.export.ExportedFile
import com.teleflip.app.storage.ChatExportProgress
import com.teleflip.app.storage.ExportStage
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

class ChatExportProgressDialog : BaseDialog {
    private var onCancelRequested: (() -> Unit)? = null

    // Engine export parameters
    private var scope: CoroutineScope? = null
    private var telegramManager: TelegramManager? = null
    private var chatId: Long = 0L
    private var chatTitle: String = ""
    private var format: ExportFormat? = null
    private var onCompleteCallback: ((Result<List<ExportedFile>>) -> Unit)? = null

    private var exportJob: Job? = null
    private var cancelHandled = false

    // Views for R.layout.dialog_chat_export_progress
    private var tvTitle: TextView? = null
    private var tvStatus: TextView? = null
    private var tvDetail: TextView? = null
    private var progressBar: ProgressBar? = null

    constructor(
        context: Context,
        onCancelRequested: () -> Unit = {},
    ) : super(context) {
        this.onCancelRequested = onCancelRequested
    }

    constructor(
        context: Context,
        scope: CoroutineScope,
        telegramManager: TelegramManager,
        chatId: Long,
        chatTitle: String,
        format: ExportFormat,
        onCompleteCallback: (Result<List<ExportedFile>>) -> Unit,
    ) : super(context) {
        this.scope = scope
        this.telegramManager = telegramManager
        this.chatId = chatId
        this.chatTitle = chatTitle
        this.format = format
        this.onCompleteCallback = onCompleteCallback
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val currentFormat = format
        val currentScope = scope
        val currentTelegramManager = telegramManager
        val currentOnComplete = onCompleteCallback

        if (currentFormat != null && currentScope != null && currentTelegramManager != null && currentOnComplete != null) {
            setContentView(R.layout.dialog_export_progress)
            setupDismissKeys { cancelExportAndDismiss() }

            val tvChatName = findViewById<TextView>(R.id.tv_export_chat_name)
            val tvEngineStatus = findViewById<TextView>(R.id.tv_export_status)
            val btnCancel = findViewById<Button>(R.id.btn_cancel_export)

            tvChatName?.let { it.text = it.context.getString(R.string.ui_chatexportprogressdialog_chat, chatTitle, currentFormat.label) }
            tvEngineStatus?.setText(R.string.ui_chatexportprogressdialog_exported_0_messages)

            btnCancel?.setOnClickListener {
                cancelExportAndDismiss()
            }
            btnCancel?.requestFocus()
            btnCancel?.post {
                btnCancel.requestFocus()
            }

            exportJob =
                ChatExportEngine.exportChatHistory(
                    context = context,
                    scope = currentScope,
                    telegramManager = currentTelegramManager,
                    chatId = chatId,
                    chatTitle = chatTitle,
                    format = currentFormat,
                    onProgress = { count ->
                        tvEngineStatus?.let { it.text = it.context.getString(R.string.ui_chatexportprogressdialog_exported_messages, count) }
                    },
                    onComplete = { result ->
                        if (isShowing) {
                            dismiss()
                        }
                        currentOnComplete(result)
                    },
                )
        } else {
            setContentView(R.layout.dialog_chat_export_progress)
            setCancelable(false)
            setupDismissKeys { cancelExportAndDismiss() }

            tvTitle = findViewById(R.id.tv_progress_title)
            tvStatus = findViewById(R.id.tv_progress_status)
            tvDetail = findViewById(R.id.tv_progress_detail)
            progressBar = findViewById(R.id.pb_export_progress)

            val btnCancel = findViewById<Button>(R.id.btn_cancel_progress)
            btnCancel?.setOnClickListener {
                cancelExportAndDismiss()
            }
            btnCancel?.requestFocus()
            btnCancel?.post {
                btnCancel.requestFocus()
            }
        }

        setOnCancelListener { cancelExportAndDismiss() }

        setupSoftkeys(
            left = "",
            center = "",
            right = "Cancel",
            onRight = { cancelExportAndDismiss() },
        )
    }

    private fun cancelExportAndDismiss() {
        if (cancelHandled) return
        cancelHandled = true
        exportJob?.cancel()
        onCancelRequested?.invoke()
        if (isShowing) {
            dismiss()
        }
    }

    override fun handleBackPress() {
        cancelExportAndDismiss()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (isBackOrRightSoftKey(keyCode)) {
            cancelExportAndDismiss()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    fun updateProgress(progress: ChatExportProgress) {
        val updateAction =
            Runnable {
                val titleText =
                    when (progress.stage) {
                        ExportStage.STARTING -> "⏳ Initializing Download..."
                        ExportStage.FETCHING_CLOUD_HISTORY -> "☁️ Fetching Cloud History..."
                        ExportStage.DOWNLOADING_MEDIA -> "📥 Downloading Media Files..."
                        ExportStage.GENERATING_FILES -> "📄 Writing Export Logs..."
                        ExportStage.COMPLETED -> "✅ Export Complete!"
                        ExportStage.FAILED -> "❌ Export Failed"
                        ExportStage.CANCELLED -> "🚫 Export Cancelled"
                    }
                tvTitle?.text = titleText
                tvStatus?.text = progress.statusText

                if (progress.totalMedia > 0 && progress.stage == ExportStage.DOWNLOADING_MEDIA) {
                    progressBar?.isIndeterminate = false
                    val pct = ((progress.mediaDownloaded.toDouble() / progress.totalMedia.toDouble()) * 100).toInt().coerceIn(0, 100)
                    progressBar?.progress = pct
                    tvDetail?.let {
                        it.text =
                            it.context.getString(
                                R.string.ui_chatexportprogressdialog_media_messages, progress.mediaDownloaded,
                                progress.totalMedia, pct, progress.totalMessages,
                            )
                    }
                } else if (progress.stage == ExportStage.FETCHING_CLOUD_HISTORY) {
                    progressBar?.isIndeterminate = true
                    tvDetail?.let {
                        it.text =
                            it.context.getString(
                                R.string.ui_chatexportprogressdialog_retrieved_messages_from_cloud,
                                progress.messagesProcessed,
                            )
                    }
                } else if (progress.stage == ExportStage.GENERATING_FILES) {
                    if (progress.totalMessages > 0) {
                        progressBar?.isIndeterminate = false
                        val pct =
                            ((progress.messagesProcessed.toDouble() / progress.totalMessages.toDouble()) * 100)
                                .toInt()
                                .coerceIn(0, 100)
                        progressBar?.progress = pct
                        tvDetail?.let {
                            it.text =
                                it.context.getString(
                                    R.string.ui_chatexportprogressdialog_written_messages, progress.messagesProcessed,
                                    progress.totalMessages, pct,
                                )
                        }
                    } else {
                        progressBar?.isIndeterminate = true
                        tvDetail?.setText(R.string.ui_chatexportprogressdialog_writing_html_txt_and_json_files)
                    }
                } else if (progress.stage == ExportStage.COMPLETED) {
                    progressBar?.isIndeterminate = false
                    progressBar?.progress = 100
                    val destName = progress.exportDir?.name ?: ""
                    tvDetail?.let {
                        it.text =
                            it.context.getString(
                                R.string.ui_chatexportprogressdialog_saved_to_msgs_media, destName,
                                progress.totalMessages, progress.mediaDownloaded,
                            )
                    }
                }
            }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            updateAction.run()
        } else {
            Handler(Looper.getMainLooper()).post(updateAction)
        }
    }
}
