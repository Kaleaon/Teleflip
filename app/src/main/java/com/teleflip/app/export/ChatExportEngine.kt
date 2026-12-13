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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.io.BufferedWriter
import java.io.File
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
            val allMessages = mutableListOf<ExportMessage>()
            val resolvedSenders = mutableMapOf<SenderKey, String>()
            var fromMessageId = 0L
            val limit = 100
            val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

            try {
                var hasMore = true
                while (coroutineContext.isActive && hasMore) {
                    val batch = telegramManager.getChatHistoryBatch(chatId, fromMessageId, limit)
                    if (batch.isEmpty()) {
                        hasMore = false
                    } else {
                        if (!coroutineContext.isActive) break
                        prefetchSenders(batch, telegramManager, resolvedSenders)
                        for (msg in batch) {
                            if (!coroutineContext.isActive) break
                            val senderName = lookupResolvedSenderName(msg.senderId, resolvedSenders)
                            val parsed = parseMessage(msg, senderName, dateFormat)
                            allMessages.add(parsed)
                        }

                        fromMessageId = batch.last().id

                        val currentSize = allMessages.size
                        withContext(mainDispatcher) {
                            onProgress(currentSize)
                        }

                        if (batch.size < limit) {
                            hasMore = false
                        }
                    }
                }

                if (!coroutineContext.isActive) {
                    withContext(NonCancellable + mainDispatcher) {
                        onComplete(Result.failure(CancellationException("Export cancelled")))
                    }
                    return@launch
                }

                // Sort messages chronologically (oldest first)
                val sortedMessages = allMessages.sortedBy { it.timestamp }

                val exportedAt = dateFormat.format(Date())
                val cleanTitle = chatTitle.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(30).ifEmpty { "chat" }
                val timeStampStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

                val savedFiles = mutableListOf<ExportedFile>()

                if (format == ExportFormat.JSON || format == ExportFormat.BOTH) {
                    savedFiles.add(
                        writeExportStream(context, "chat_export_${cleanTitle}_$timeStampStr.json") { writer ->
                            ChatExportFormatter.writeJsonTo(
                                writer = writer,
                                chatId = chatId,
                                chatTitle = chatTitle,
                                messages = sortedMessages,
                                exportedAt = exportedAt,
                            ) {
                                if (!coroutineContext.isActive) {
                                    throw CancellationException("Export cancelled")
                                }
                            }
                        },
                    )
                }

                if (format == ExportFormat.HTML || format == ExportFormat.BOTH) {
                    val htmlContent = ChatExportFormatter.formatToHtml(chatId, chatTitle, sortedMessages, exportedAt)
                    savedFiles.add(writeExportFile(context, "chat_export_${cleanTitle}_$timeStampStr.html", htmlContent))
                }

                if (!coroutineContext.isActive) {
                    savedFiles.mapNotNull { it.file }.forEach { if (it.exists()) it.delete() }
                    withContext(NonCancellable + mainDispatcher) {
                        onComplete(Result.failure(CancellationException("Export cancelled")))
                    }
                    return@launch
                }

                withContext(NonCancellable + mainDispatcher) {
                    onComplete(Result.success(savedFiles))
                }
            } catch (e: Throwable) {
                withContext(NonCancellable + mainDispatcher) {
                    onComplete(Result.failure(if (e is CancellationException) e else Exception(e)))
                }
            }
        }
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
     * Throws when the write fails, like the old File.writeText did, so
     * the caller's catch turns it into a failed Result.
     */
    private fun writeExportStream(
        context: Context,
        fileName: String,
        writeBlock: (BufferedWriter) -> Unit,
    ): ExportedFile {
        val extension = fileName.substringAfterLast('.', "")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val target = MediaSaveTarget.forChatExport(extension, Build.VERSION_CODES.Q)
            val uri = target?.let { MediaStoreSaver.writeStream(context, fileName, it, writeBlock) }
            if (uri != null && target != null) {
                return ExportedFile(fileName, target.relativePath, null)
            }
            throw IllegalStateException("Could not save export $fileName")
        }
        val targetDir = getExportDirectory(context)
        val file = File(targetDir, fileName)
        try {
            file.bufferedWriter(Charsets.UTF_8).use { writer ->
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

    private fun writeExportFile(
        context: Context,
        fileName: String,
        content: String,
    ): ExportedFile {
        val extension = fileName.substringAfterLast('.', "")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val target = MediaSaveTarget.forChatExport(extension, Build.VERSION.SDK_INT)
            val uri = target?.let { MediaStoreSaver.writeText(context, fileName, it, content) }
            if (uri != null && target != null) {
                return ExportedFile(fileName, target.relativePath, null)
            }
            throw IllegalStateException("Could not save export $fileName")
        }
        val targetDir = getExportDirectory(context)
        val file = File(targetDir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return ExportedFile(file.name, file.parent ?: "", file)
    }

    fun getExportDirectory(context: Context): File {
        val documentsDir =
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                ?: context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
        val exportDir = File(documentsDir, "TeleFlip_Exports")
        if (!exportDir.exists()) {
            val created = exportDir.mkdirs()
            if (!created) {
                val downloadsDir =
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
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
