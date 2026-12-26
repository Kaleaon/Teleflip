package com.teleflip.app.export

import android.content.Context
import android.os.Build
import android.os.Environment
import com.teleflip.app.storage.MediaSaveTarget
import com.teleflip.app.storage.MediaStoreSaver
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CancellationException

/**
 * MAN-02: one exported file, as the caller sees it. On Android 10+
 * the file lives in MediaStore, where no java.io.File exists for it,
 * so only the display name and its parent folder travel back; on
 * older Android the File is attached, so callers (and the Robolectric
 * tests, which run at SDK 28) can still read and delete it.
 */
data class ExportedFile(
    val name: String,
    val parentDisplayPath: String,
    val file: File?,
)

object ChatExportEngine {
    private const val PAGE_LIMIT = 100

    private data class SenderKey(
        val isChat: Boolean,
        val id: Long,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    fun exportChatHistory(
        context: Context,
        scope: CoroutineScope,
        telegramManager: TelegramManager,
        chatId: Long,
        chatTitle: String,
        format: ExportFormat,
        mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
        onProgress: (completedCount: Int) -> Unit,
        onComplete: (Result<List<ExportedFile>>) -> Unit,
    ): Job {
        return scope.launch(Dispatchers.IO, start = CoroutineStart.ATOMIC) {
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
            val savedFiles = mutableListOf<ExportedFile>()
            var stagingDir: File? = null

            try {
                if (!coroutineContext.isActive) {
                    throw CancellationException("Export cancelled")
                }

                stagingDir = createExportStagingDir(context, "chat_export_engine", chatId)
                val (chunkCount, totalMessages) =
                    stageHistoryBatches(
                        stagingDir = stagingDir,
                        telegramManager = telegramManager,
                        chatId = chatId,
                        dateFormat = dateFormat,
                        mainDispatcher = mainDispatcher,
                        onProgress = onProgress,
                    )

                if (!coroutineContext.isActive) {
                    throw CancellationException("Export cancelled")
                }

                val exportedAt = dateFormat.format(Date())
                val cleanTitle = chatTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(30).ifEmpty { "chat" }
                val timeStampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val checkActive = {
                    if (!coroutineContext.isActive) {
                        throw CancellationException("Export cancelled")
                    }
                }

                if (format == ExportFormat.JSON || format == ExportFormat.BOTH) {
                    val jsonFile =
                        writeExportFile(context, "chat_export_${cleanTitle}_$timeStampStr.json", checkActive) { writer ->
                            val sequence = reverseChunkMessageSequence(stagingDir, chunkCount, checkActive)
                            ChatExportFormatter.writeJson(
                                writer = writer,
                                chatId = chatId,
                                chatTitle = chatTitle,
                                totalCount = totalMessages,
                                messages = sequence,
                                exportedAt = exportedAt,
                            ) { checkActive() }
                        }
                    savedFiles.add(jsonFile)
                }

                if (format == ExportFormat.HTML || format == ExportFormat.BOTH) {
                    val htmlFile =
                        writeExportFile(context, "chat_export_${cleanTitle}_$timeStampStr.html", checkActive) { writer ->
                            val sequence = reverseChunkMessageSequence(stagingDir, chunkCount, checkActive)
                            ChatExportFormatter.writeHtml(
                                writer = writer,
                                chatId = chatId,
                                chatTitle = chatTitle,
                                totalCount = totalMessages,
                                messages = sequence,
                                exportedAt = exportedAt,
                            ) { checkActive() }
                        }
                    savedFiles.add(htmlFile)
                }

                if (!coroutineContext.isActive) {
                    throw CancellationException("Export cancelled")
                }

                withContext(NonCancellable + mainDispatcher) {
                    onComplete(Result.success(savedFiles))
                }
            } catch (e: Throwable) {
                deletePartialFiles(savedFiles)
                val failure = if (e is CancellationException) e else Exception(e)
                withContext(NonCancellable + mainDispatcher) {
                    onComplete(Result.failure(failure))
                }
            } finally {
                stagingDir?.deleteRecursively()
            }
        }
    }

    private suspend fun stageHistoryBatches(
        stagingDir: File,
        telegramManager: TelegramManager,
        chatId: Long,
        dateFormat: SimpleDateFormat,
        mainDispatcher: CoroutineDispatcher,
        onProgress: (completedCount: Int) -> Unit,
    ): Pair<Int, Int> {
        val resolvedSenders = mutableMapOf<SenderKey, String>()
        var fromMessageId = 0L
        var chunkCount = 0
        var totalMessages = 0
        var hasMore = true

        while (currentCoroutineContext().isActive && hasMore) {
            val batch = telegramManager.getChatHistoryBatch(chatId, fromMessageId, PAGE_LIMIT)
            if (batch.isEmpty()) {
                hasMore = false
            } else {
                if (!currentCoroutineContext().isActive) break
                prefetchSenders(batch, telegramManager, resolvedSenders)
                val parsedBatch = ArrayList<ExportMessage>(batch.size)
                for (msg in batch) {
                    if (!currentCoroutineContext().isActive) break
                    val senderName = lookupResolvedSenderName(msg.senderId, resolvedSenders)
                    parsedBatch.add(parseMessage(msg, senderName, dateFormat))
                }
                if (!currentCoroutineContext().isActive) break

                ensureStagingSpace(stagingDir)
                writeExportMessageChunk(stagingChunkFile(stagingDir, chunkCount), parsedBatch)
                chunkCount++
                totalMessages += parsedBatch.size
                fromMessageId = batch.last().id

                val progressCount = totalMessages
                withContext(mainDispatcher) {
                    onProgress(progressCount)
                }

                if (batch.size < PAGE_LIMIT) {
                    hasMore = false
                }
            }
        }

        return chunkCount to totalMessages
    }

    private suspend fun prefetchSenders(
        messages: List<TdApi.Message>,
        telegramManager: TelegramManager,
        resolvedSenders: MutableMap<SenderKey, String>,
    ) {
        val uncachedSenders = LinkedHashMap<SenderKey, TdApi.MessageSender>()
        for (msg in messages) {
            val sender = msg.senderId ?: continue
            val key = senderKey(sender) ?: continue
            if (key !in resolvedSenders && key !in uncachedSenders) {
                uncachedSenders[key] = sender
            }
        }

        if (uncachedSenders.isEmpty()) return

        val fetched =
            coroutineScope {
                uncachedSenders.entries.map { (key, sender) ->
                    async(Dispatchers.IO) {
                        val name =
                            try {
                                val resolved: String? = telegramManager.resolveSenderName(sender)
                                resolved ?: fallbackSenderName(sender)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                fallbackSenderName(sender)
                            }
                        key to name
                    }
                }.awaitAll()
            }

        for ((key, name) in fetched) {
            resolvedSenders[key] = name
        }
    }

    private fun lookupResolvedSenderName(
        sender: TdApi.MessageSender?,
        resolvedSenders: Map<SenderKey, String>,
    ): String {
        val key = senderKey(sender) ?: return "Unknown"
        return resolvedSenders[key] ?: fallbackSenderName(sender)
    }

    private fun senderKey(sender: TdApi.MessageSender?): SenderKey? =
        when (sender) {
            is TdApi.MessageSenderUser -> SenderKey(isChat = false, id = sender.userId)
            is TdApi.MessageSenderChat -> SenderKey(isChat = true, id = sender.chatId)
            else -> null
        }

    private fun fallbackSenderName(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> "User ${sender.userId}"
            is TdApi.MessageSenderChat -> "Chat ${sender.chatId}"
            else -> "Unknown"
        }

    fun parseMessage(
        msg: TdApi.Message,
        senderName: String,
        dateFormat: SimpleDateFormat,
    ): ExportMessage {
        val timestamp = msg.date.toLong()
        val dateFormatted = dateFormat.format(Date(timestamp * 1000L))
        val senderId =
            when (val sender = msg.senderId) {
                is TdApi.MessageSenderUser -> sender.userId
                is TdApi.MessageSenderChat -> sender.chatId
                else -> 0L
            }

        var text = ""
        var attachmentType: String? = null
        var attachmentDetails: String? = null

        val place = placeExport(msg.content)
        if (place != null) {
            text = place.first
            attachmentType = place.second
            attachmentDetails = place.third
        }

        when (val content = msg.content) {
            is TdApi.MessageLocation, is TdApi.MessageVenue, is TdApi.MessageLiveLocation -> Unit
            is TdApi.MessageText -> {
                text = content.text.text
            }
            is TdApi.MessagePhoto -> {
                text = content.caption?.text ?: ""
                attachmentType = "Photo"
                val size = content.photo?.sizes?.lastOrNull()
                attachmentDetails = if (size != null) "${size.width}x${size.height}" else "Photo"
            }
            is TdApi.MessageVideo -> {
                text = content.caption?.text ?: ""
                attachmentType = "Video"
                val fileName = content.video?.fileName?.ifBlank { "video.mp4" } ?: "video.mp4"
                attachmentDetails = "$fileName (${content.video?.duration ?: 0}s)"
            }
            is TdApi.MessageDocument -> {
                text = content.caption?.text ?: ""
                attachmentType = "Document"
                attachmentDetails = content.document?.fileName?.ifBlank { "file" } ?: "file"
            }
            is TdApi.MessageVoiceNote -> {
                text = content.caption?.text ?: ""
                attachmentType = "Voice Note"
                attachmentDetails = "${content.voiceNote?.duration ?: 0}s"
            }
            is TdApi.MessageAudio -> {
                text = content.caption?.text ?: ""
                attachmentType = "Audio"
                val name = content.audio?.title?.ifBlank { content.audio?.fileName } ?: "audio"
                attachmentDetails = "$name (${content.audio?.duration ?: 0}s)"
            }
            is TdApi.MessageSticker -> {
                attachmentType = "Sticker"
                attachmentDetails = content.sticker?.emoji ?: "😊"
            }
            is TdApi.MessageAnimation -> {
                text = content.caption?.text ?: ""
                attachmentType = "Animation/GIF"
                attachmentDetails = content.animation?.fileName ?: "animation.gif"
            }
            is TdApi.MessagePoll -> {
                text = content.poll?.question?.text ?: "Poll"
                attachmentType = "Poll"
                attachmentDetails = "${content.poll?.options?.size ?: 0} options"
            }
            is TdApi.MessageCall -> {
                attachmentType = "Call"
                attachmentDetails = "${content.duration}s"
            }
            is TdApi.MessageContact -> {
                val contactName = "${content.contact?.firstName ?: ""} ${content.contact?.lastName ?: ""}".trim()
                text = contactName
                attachmentType = "Contact"
                attachmentDetails = content.contact?.phoneNumber ?: ""
            }
            else -> {
                text = "[Media Content]"
                attachmentType = "Media"
            }
        }

        return ExportMessage(
            messageId = msg.id,
            timestamp = timestamp,
            dateFormatted = dateFormatted,
            senderId = senderId,
            senderName = senderName,
            text = text,
            attachmentType = attachmentType,
            attachmentDetails = attachmentDetails,
            isOutbound = msg.isOutgoing,
        )
    }

    /** Text/type/details for pin, venue (C9) and live-location exports. */
    private fun placeExport(content: TdApi.MessageContent?): Triple<String, String, String>? =
        when (content) {
            is TdApi.MessageLocation ->
                Triple(
                    "",
                    "Location",
                    "Lat: ${content.location?.latitude ?: 0.0}, Lon: ${content.location?.longitude ?: 0.0}",
                )
            is TdApi.MessageVenue -> {
                val venue = content.venue
                Triple(
                    listOfNotNull(venue?.title, venue?.address)
                        .filter { it.isNotBlank() }
                        .joinToString(", "),
                    "Venue",
                    "Lat: ${venue?.location?.latitude ?: 0.0}, Lon: ${venue?.location?.longitude ?: 0.0}",
                )
            }
            is TdApi.MessageLiveLocation -> {
                val live = content.location
                Triple(
                    "",
                    "Live Location",
                    "Lat: ${live?.location?.latitude ?: 0.0}, Lon: ${live?.location?.longitude ?: 0.0}, " +
                        "livePeriod: ${live?.livePeriod ?: 0}s, expiresIn: ${content.expiresIn}s",
                )
            }
            else -> null
        }

    /**
     * MAN-02: writes one export file — through MediaStore on Android
     * 10+, where the File path to Documents is scoped-storage blocked,
     * and through the legacy public-Documents folder below that.
     * Streams UTF-8 bytes directly without materializing full documents.
     */
    private fun writeExportFile(
        context: Context,
        fileName: String,
        checkActive: () -> Unit,
        writeBlock: (BufferedWriter) -> Unit,
    ): ExportedFile {
        val extension = fileName.substringAfterLast('.', "")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val target = MediaSaveTarget.forChatExport(extension, Build.VERSION.SDK_INT)
            val uri = target?.let { MediaStoreSaver.writeStream(context, fileName, it, writeBlock) }
            if (uri != null && target != null) {
                return ExportedFile(fileName, target.relativePath, null)
            }
            checkActive()
            throw IllegalStateException("Could not save export $fileName")
        }
        val targetDir = getExportDirectory(context)
        val file = File(targetDir, fileName)
        try {
            FileOutputStream(file).bufferedWriter(Charsets.UTF_8).use { writer ->
                writeBlock(writer)
                writer.flush()
            }
        } catch (t: Throwable) {
            if (file.exists()) {
                file.delete()
            }
            throw t
        }
        return ExportedFile(file.name, file.parent ?: "", file)
    }

    /**
     * Legacy API 26–28 public export directory lookup (fallback for [writeExportFile]).
     * API 29+ exports stream directly through [MediaStoreSaver.writeStream].
     */
    fun getExportDirectory(context: Context): File {
        val documentsDir =
            com.teleflip.app.storage.LegacyPublicStorage.publicDirectory(Environment.DIRECTORY_DOCUMENTS)
                ?: context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        val exportDir = File(documentsDir, "TeleFlip_Exports")
        if (!exportDir.exists()) {
            val created = exportDir.mkdirs()
            if (!created) {
                val downloadsDir =
                    com.teleflip.app.storage.LegacyPublicStorage.publicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        ?: context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                        ?: context.filesDir
                val fallbackDir = File(downloadsDir, "TeleFlip_Exports")
                if (!fallbackDir.exists()) {
                    fallbackDir.mkdirs()
                }
                return fallbackDir
            }
        }
        return exportDir
    }
}

private fun reverseChunkMessageSequence(
    stagingDir: File,
    chunkCount: Int,
    checkActive: () -> Unit,
): Sequence<ExportMessage> =
    sequence {
        for (chunkIndex in (chunkCount - 1) downTo 0) {
            checkActive()
            val batch = readExportMessageChunk(stagingChunkFile(stagingDir, chunkIndex))
            val sortedBatch = batch.sortedBy { it.timestamp }
            for (msg in sortedBatch) {
                yield(msg)
            }
        }
    }

private fun deletePartialFiles(files: List<ExportedFile>) {
    files.mapNotNull { it.file }.forEach { file ->
        if (file.exists()) {
            file.delete()
        }
    }
}
