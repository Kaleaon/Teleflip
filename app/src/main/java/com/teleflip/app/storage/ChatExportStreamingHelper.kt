package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.export.FlatJsonObjectParser
import com.teleflip.app.export.createExportStagingDir
import com.teleflip.app.export.ensureStagingSpace
import com.teleflip.app.export.stagingChunkFile
import com.teleflip.app.export.writeJsonEscapedString
import com.teleflip.app.export.writeJsonQuotedOrNull
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.Writer
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

private const val STREAM_JSON_FLUSH_INTERVAL = 200
internal const val DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY = 4

@Volatile
internal var mediaDownloadConcurrency: Int = DEFAULT_MEDIA_DOWNLOAD_CONCURRENCY

internal class StreamingExportRequest(
    val context: Context,
    val chatId: Long,
    val chatTitle: String,
    val options: ChatExportOptions,
    val batchesAreNewestFirst: Boolean,
    val batchProducer: suspend (onBatch: suspend (List<MessageModel>) -> Unit) -> Unit,
    val fileDownloader: (suspend (fileId: Int) -> String?)?,
    val onProgress: ((ChatExportProgress) -> Unit)?,
)

private data class StagedExportStats(
    val chunkCount: Int,
    val totalMessages: Int,
    val mediaDownloaded: Int,
    val totalMedia: Int,
)

internal suspend fun runStreamingExport(request: StreamingExportRequest): Result<File> =
    withContext(Dispatchers.IO) {
        var stagingDir: File? = null
        var exportDir: File? = null
        try {
            if (!isActive) throw CancellationException("Export cancelled by user")

            request.onProgress?.invoke(
                ChatExportProgress(
                    stage = ExportStage.STARTING,
                    statusText = "Initializing export for \"${request.chatTitle}\"...",
                ),
            )

            stagingDir = createExportStagingDir(request.context, "chat_export_mgr", request.chatId)
            val createdExportDir = createExportOutputDir(request)
            exportDir = createdExportDir
            val mediaFolders = createExportMediaFolders(createdExportDir, request.options)

            val checkActive = {
                if (!isActive) throw CancellationException("Export cancelled by user")
            }

            val stats = stageStreamingBatches(request, stagingDir, createdExportDir, mediaFolders, checkActive)
            checkActive()

            assembleStreamedOutputs(request, stagingDir, createdExportDir, stats, checkActive)

            request.onProgress?.invoke(
                ChatExportProgress(
                    stage = ExportStage.COMPLETED,
                    messagesProcessed = stats.totalMessages,
                    totalMessages = stats.totalMessages,
                    mediaDownloaded = stats.mediaDownloaded,
                    totalMedia = stats.totalMedia,
                    statusText = "Export completed successfully to ${createdExportDir.name}!",
                    exportDir = createdExportDir,
                ),
            )

            Result.success(createdExportDir)
        } catch (e: CancellationException) {
            exportDir?.deleteRecursively()
            request.onProgress?.invoke(
                ChatExportProgress(
                    stage = ExportStage.CANCELLED,
                    statusText = "Export cancelled.",
                ),
            )
            Result.failure(e)
        } catch (t: Throwable) {
            exportDir?.deleteRecursively()
            request.onProgress?.invoke(
                ChatExportProgress(
                    stage = ExportStage.FAILED,
                    statusText = "Export failed: ${t.message}",
                ),
            )
            Result.failure(t)
        } finally {
            stagingDir?.deleteRecursively()
        }
    }

private fun createExportOutputDir(request: StreamingExportRequest): File {
    val exportBaseDir = StorageManager.getExportDirectory(request.context, request.options.targetStorageType)
    val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val cleanTitle = ChatExportManager.sanitizeFilename(request.chatTitle)
    val createdExportDir = File(exportBaseDir, "${cleanTitle}_$timeStamp")
    if (!createdExportDir.exists() && !createdExportDir.mkdirs()) {
        throw IllegalStateException("Could not create export directory: ${createdExportDir.absolutePath}")
    }
    return createdExportDir
}

private suspend fun stageStreamingBatches(
    request: StreamingExportRequest,
    stagingDir: File,
    exportDir: File,
    mediaFolders: ExportMediaFolders,
    checkActive: () -> Unit,
): StagedExportStats {
    var chunkCount = 0
    var totalMessages = 0
    var totalMedia = 0
    var mediaDownloaded = 0

    request.batchProducer { batch ->
        checkActive()
        if (batch.isEmpty()) return@batchProducer

        val mediaTasks = ArrayList<MediaCopyTask>()
        val mediaTaskBatchIndices = ArrayList<Int>()
        batch.forEachIndexed { index, msg ->
            val targetFolder = targetFolderForMedia(msg.mediaType, mediaFolders)
            if (targetFolder != null) {
                mediaTasks.add(MediaCopyTask(msg, targetFolder))
                mediaTaskBatchIndices.add(index)
            }
        }

        val mediaDownloadedBeforeBatch = mediaDownloaded
        totalMedia += mediaTasks.size

        val copiedPaths =
            copyMediaBatchConcurrently(
                tasks = mediaTasks,
                fileDownloader = request.fileDownloader,
            ) { completedInBatch ->
                val currentDownloaded = mediaDownloadedBeforeBatch + completedInBatch
                request.onProgress?.invoke(
                    ChatExportProgress(
                        stage = ExportStage.DOWNLOADING_MEDIA,
                        messagesProcessed = totalMessages,
                        totalMessages = totalMessages,
                        mediaDownloaded = currentDownloaded,
                        totalMedia = totalMedia,
                        statusText = "Exporting media: $currentDownloaded/$totalMedia",
                        exportDir = exportDir,
                    ),
                )
            }
        mediaDownloaded += mediaTasks.size

        val relativePathsByIndex = arrayOfNulls<String>(batch.size)
        mediaTaskBatchIndices.forEachIndexed { taskIndex, batchIndex ->
            relativePathsByIndex[batchIndex] = copiedPaths[taskIndex]
        }

        val stagedRecords =
            batch.mapIndexed { index, msg ->
                StagedChatMessage(
                    id = msg.id,
                    chatId = msg.chatId,
                    senderName = msg.senderName,
                    isOutbound = msg.isOutbound,
                    time = msg.time,
                    text = msg.text,
                    mediaType = msg.mediaType,
                    localRelativePath = relativePathsByIndex[index],
                )
            }

        ensureStagingSpace(stagingDir)
        writeStagedChatChunk(stagingChunkFile(stagingDir, chunkCount), stagedRecords)
        chunkCount++
        totalMessages += stagedRecords.size
    }

    return StagedExportStats(
        chunkCount = chunkCount,
        totalMessages = totalMessages,
        mediaDownloaded = mediaDownloaded,
        totalMedia = totalMedia,
    )
}

private fun assembleStreamedOutputs(
    request: StreamingExportRequest,
    stagingDir: File,
    exportDir: File,
    stats: StagedExportStats,
    checkActive: () -> Unit,
) {
    request.onProgress?.invoke(
        ChatExportProgress(
            stage = ExportStage.GENERATING_FILES,
            messagesProcessed = 0,
            totalMessages = stats.totalMessages,
            mediaDownloaded = stats.mediaDownloaded,
            totalMedia = stats.totalMedia,
            statusText = "Generating HTML, TXT, and JSON chat logs...",
            exportDir = exportDir,
        ),
    )

    if (!request.options.includeText) return

    writeStreamedHtmlFile(
        exportDir = exportDir,
        chatTitle = request.chatTitle,
        totalMessages = stats.totalMessages,
        messages = stagedChatMessageSequence(stagingDir, stats.chunkCount, request.batchesAreNewestFirst, checkActive),
        checkActive = checkActive,
    )
    writeStreamedTxtFile(
        exportDir = exportDir,
        chatTitle = request.chatTitle,
        totalMessages = stats.totalMessages,
        messages = stagedChatMessageSequence(stagingDir, stats.chunkCount, request.batchesAreNewestFirst, checkActive),
        checkActive = checkActive,
    )
    writeStreamedJsonFile(
        exportDir = exportDir,
        chatId = request.chatId,
        chatTitle = request.chatTitle,
        totalMessages = stats.totalMessages,
        messages = stagedChatMessageSequence(stagingDir, stats.chunkCount, request.batchesAreNewestFirst, checkActive),
    ) { flushedCount ->
        checkActive()
        request.onProgress?.invoke(
            ChatExportProgress(
                stage = ExportStage.GENERATING_FILES,
                messagesProcessed = flushedCount,
                totalMessages = stats.totalMessages,
                mediaDownloaded = stats.mediaDownloaded,
                totalMedia = stats.totalMedia,
                statusText = "Writing JSON chat log: $flushedCount/${stats.totalMessages}",
                exportDir = exportDir,
            ),
        )
    }
}

internal data class StagedChatMessage(
    val id: Long,
    val chatId: Long,
    val senderName: String,
    val isOutbound: Boolean,
    val time: String,
    val text: String,
    val mediaType: MediaType,
    val localRelativePath: String?,
)

internal data class ExportMediaFolders(
    val images: File?,
    val gifs: File?,
    val videos: File?,
    val audio: File?,
    val files: File?,
)

internal fun createExportMediaFolders(
    exportDir: File,
    options: ChatExportOptions,
): ExportMediaFolders =
    ExportMediaFolders(
        images = if (options.includePhotos) File(exportDir, "images").apply { mkdirs() } else null,
        gifs = if (options.includeGifs) File(exportDir, "gifs").apply { mkdirs() } else null,
        videos = if (options.includeVideos) File(exportDir, "videos").apply { mkdirs() } else null,
        audio = if (options.includeVoice) File(exportDir, "audio").apply { mkdirs() } else null,
        files = if (options.includeDocuments) File(exportDir, "files").apply { mkdirs() } else null,
    )

internal fun targetFolderForMedia(
    mediaType: MediaType,
    folders: ExportMediaFolders,
): File? =
    when (mediaType) {
        MediaType.PHOTO -> folders.images
        MediaType.ANIMATION -> folders.gifs
        MediaType.VIDEO -> folders.videos
        MediaType.VOICE, MediaType.AUDIO -> folders.audio
        MediaType.DOCUMENT -> folders.files
        else -> null
    }

internal data class MediaCopyTask(
    val message: MessageModel,
    val targetDir: File,
)

internal suspend fun copyMediaBatchConcurrently(
    tasks: List<MediaCopyTask>,
    fileDownloader: (suspend (fileId: Int) -> String?)?,
    maxConcurrency: Int = mediaDownloadConcurrency,
    onItemCompleted: ((completedCount: Int) -> Unit)? = null,
): List<String?> {
    if (tasks.isEmpty()) return emptyList()
    val semaphore = Semaphore(maxConcurrency.coerceAtLeast(1))
    val completedCounter = AtomicInteger(0)
    val progressLock = Any()
    return coroutineScope {
        tasks
            .map { task ->
                async {
                    semaphore.withPermit {
                        ensureActive()
                        val copied = copyMessageMediaIfNeeded(task.message, task.targetDir, fileDownloader)
                        ensureActive()
                        if (onItemCompleted != null) {
                            synchronized(progressLock) {
                                val completed = completedCounter.incrementAndGet()
                                onItemCompleted(completed)
                            }
                        } else {
                            completedCounter.incrementAndGet()
                        }
                        copied
                    }
                }
            }.awaitAll()
    }
}

internal suspend fun copyMessageMediaIfNeeded(
    msg: MessageModel,
    targetDir: File,
    fileDownloader: (suspend (fileId: Int) -> String?)?,
): String? {
    var localPath = msg.mediaFilePath
    val needsDownload = localPath.isNullOrBlank() || !File(localPath).exists()
    if (needsDownload && msg.mediaFileId != 0 && fileDownloader != null) {
        localPath = fileDownloader(msg.mediaFileId)
    }
    if (localPath.isNullOrBlank()) return null

    val srcFile = File(localPath)
    if (!srcFile.exists() || !srcFile.isFile) return null

    val ext = srcFile.extension.ifBlank { fallbackMediaExtension(msg.mediaType) }
    val destName = "msg_${msg.id}_${ChatExportManager.sanitizeFilename(srcFile.nameWithoutExtension)}.$ext"
    val destFile = File(targetDir, destName)
    return try {
        srcFile.copyTo(destFile, overwrite = true)
        "${targetDir.name}/$destName"
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private fun fallbackMediaExtension(mediaType: MediaType): String =
    when (mediaType) {
        MediaType.PHOTO -> "jpg"
        MediaType.ANIMATION -> "gif"
        MediaType.VIDEO -> "mp4"
        MediaType.VOICE, MediaType.AUDIO -> "ogg"
        else -> "dat"
    }

internal fun writeStagedChatChunk(
    chunkFile: File,
    records: List<StagedChatMessage>,
) {
    chunkFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
        for (record in records) {
            writer.write("{\"id\":")
            writer.write(record.id.toString())
            writer.write(",\"cid\":")
            writer.write(record.chatId.toString())
            writer.write(",\"sname\":")
            writeJsonQuotedOrNull(writer, record.senderName)
            writer.write(",\"out\":")
            writer.write(record.isOutbound.toString())
            writer.write(",\"time\":")
            writeJsonQuotedOrNull(writer, record.time)
            writer.write(",\"text\":")
            writeJsonQuotedOrNull(writer, record.text)
            writer.write(",\"mtype\":")
            writeJsonQuotedOrNull(writer, record.mediaType.name)
            writer.write(",\"mpath\":")
            writeJsonQuotedOrNull(writer, record.localRelativePath)
            writer.write("}\n")
        }
        writer.flush()
    }
}

internal fun readStagedChatChunk(chunkFile: File): List<StagedChatMessage> {
    val result = mutableListOf<StagedChatMessage>()
    chunkFile.bufferedReader(StandardCharsets.UTF_8).use { reader ->
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isBlank()) continue
            val fields = FlatJsonObjectParser(line).parse()
            val mediaName = (fields["mtype"] as? String).orEmpty()
            val mediaType = runCatching { MediaType.valueOf(mediaName) }.getOrDefault(MediaType.NONE)
            result.add(
                StagedChatMessage(
                    id = (fields["id"] as? Long) ?: 0L,
                    chatId = (fields["cid"] as? Long) ?: 0L,
                    senderName = (fields["sname"] as? String).orEmpty(),
                    isOutbound = (fields["out"] as? Boolean) ?: false,
                    time = (fields["time"] as? String).orEmpty(),
                    text = (fields["text"] as? String).orEmpty(),
                    mediaType = mediaType,
                    localRelativePath = fields["mpath"] as? String,
                ),
            )
        }
    }
    return result
}

internal fun stagedChatMessageSequence(
    stagingDir: File,
    chunkCount: Int,
    batchesAreNewestFirst: Boolean,
    checkActive: () -> Unit,
): Sequence<StagedChatMessage> =
    sequence {
        val indices = if (batchesAreNewestFirst) (chunkCount - 1) downTo 0 else 0 until chunkCount
        for (chunkIndex in indices) {
            checkActive()
            val batch = readStagedChatChunk(stagingChunkFile(stagingDir, chunkIndex))
            val ordered = if (batchesAreNewestFirst) batch.asReversed() else batch
            for (record in ordered) {
                yield(record)
            }
        }
    }

internal fun writeStreamedHtmlFile(
    exportDir: File,
    chatTitle: String,
    totalMessages: Int,
    messages: Sequence<StagedChatMessage>,
    checkActive: () -> Unit,
) {
    val htmlFile = File(exportDir, "messages.html")
    val exportDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    htmlFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
        writeManagerHtmlHeader(writer, chatTitle, exportDate, totalMessages)
        var written = 0
        for (msg in messages) {
            if (written % STREAM_JSON_FLUSH_INTERVAL == 0) checkActive()
            writeManagerHtmlMessage(writer, msg)
            written++
        }
        writer.write(
            """
                </div>
            </div>
            </body>
            </html>
            """.trimIndent(),
        )
        writer.flush()
    }
}

internal fun writeStreamedTxtFile(
    exportDir: File,
    chatTitle: String,
    totalMessages: Int,
    messages: Sequence<StagedChatMessage>,
    checkActive: () -> Unit,
) {
    val txtFile = File(exportDir, "messages.txt")
    val exportDate = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    txtFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
        writer.write("======================================================================\n")
        writer.write("TeleFlip Chat Export: $chatTitle\n")
        writer.write("Export Date: $exportDate\n")
        writer.write("Total Messages: $totalMessages\n")
        writer.write("======================================================================\n\n")

        var written = 0
        for (msg in messages) {
            if (written % STREAM_JSON_FLUSH_INTERVAL == 0) checkActive()
            val sender = if (msg.isOutbound) "You" else msg.senderName
            writer.write("[${msg.time}] $sender:\n")
            if (msg.text.isNotBlank()) {
                writer.write("${msg.text}\n")
            }
            val mediaPath = msg.localRelativePath
            if (!mediaPath.isNullOrBlank()) {
                writer.write("[Attached ${msg.mediaType}: $mediaPath]\n")
            }
            writer.write("\n")
            written++
        }

        writer.flush()
    }
}

internal fun writeStreamedJsonFile(
    exportDir: File,
    chatId: Long,
    chatTitle: String,
    totalMessages: Int,
    messages: Sequence<StagedChatMessage>,
    onFlushProgress: ((Int) -> Unit)? = null,
) {
    val jsonFile = File(exportDir, "messages.json")
    val exportDate = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())

    jsonFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
        writer.write("{\n")
        writer.write("  \"chatId\": ")
        writer.write(chatId.toString())
        writer.write(",\n  \"title\": \"")
        writeJsonEscapedString(writer, chatTitle)
        writer.write("\",\n  \"exportDate\": \"")
        writer.write(exportDate)
        writer.write("\",\n  \"messageCount\": ")
        writer.write(totalMessages.toString())
        writer.write(",\n  \"messages\": [\n")

        var written = 0
        for (msg in messages) {
            if (written > 0) {
                writer.write(",\n")
            }
            writeManagerJsonMessage(writer, msg)
            written++
            if (written % STREAM_JSON_FLUSH_INTERVAL == 0 && written < totalMessages) {
                writer.flush()
                onFlushProgress?.invoke(written)
            }
        }
        if (written > 0) {
            writer.write("\n")
        }

        writer.write("  ]\n}\n")
        writer.flush()
        onFlushProgress?.invoke(written)
    }
}

private fun writeManagerJsonMessage(
    writer: Writer,
    msg: StagedChatMessage,
) {
    writer.write("    {\n      \"id\": ")
    writer.write(msg.id.toString())
    writer.write(",\n      \"chatId\": ")
    writer.write(msg.chatId.toString())
    writer.write(",\n      \"senderName\": \"")
    writeJsonEscapedString(writer, msg.senderName)
    writer.write("\",\n      \"isOutbound\": ")
    writer.write(msg.isOutbound.toString())
    writer.write(",\n      \"time\": \"")
    writeJsonEscapedString(writer, msg.time)
    writer.write("\",\n      \"text\": \"")
    writeJsonEscapedString(writer, msg.text)
    writer.write("\",\n      \"mediaType\": \"")
    writer.write(msg.mediaType.name)
    writer.write("\"")
    val media = msg.localRelativePath
    if (media != null) {
        writer.write(",\n      \"localRelativePath\": \"")
        writeJsonEscapedString(writer, media)
        writer.write("\"\n")
    } else {
        writer.write("\n")
    }
    writer.write("    }")
}

private const val MANAGER_HTML_STYLES =
    """        body {
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
            background: #0f141c;
            color: #e0e4eb;
            margin: 0;
            padding: 16px;
        }
        .container {
            max-width: 680px;
            margin: 0 auto;
        }
        .header {
            text-align: center;
            background: #17212b;
            padding: 16px;
            border-radius: 12px;
            margin-bottom: 20px;
            box-shadow: 0 4px 12px rgba(0,0,0,0.3);
        }
        .header h1 {
            margin: 0 0 6px 0;
            font-size: 20px;
            color: #ffffff;
        }
        .header p {
            margin: 0;
            font-size: 13px;
            color: #82868e;
        }
        .message-feed {
            display: flex;
            flex-direction: column;
            gap: 12px;
        }
        .message-row {
            display: flex;
            width: 100%;
        }
        .message-row.outbound {
            justify-content: flex-end;
        }
        .message-row.inbound {
            justify-content: flex-start;
        }
        .message-box {
            max-width: 78%;
            padding: 10px 14px;
            border-radius: 14px;
            font-size: 14px;
            line-height: 1.45;
            word-break: break-word;
            box-shadow: 0 2px 4px rgba(0,0,0,0.2);
        }
        .message-row.outbound .message-box {
            background: #2b5278;
            color: #ffffff;
            border-bottom-right-radius: 4px;
        }
        .message-row.inbound .message-box {
            background: #182533;
            color: #e4ecf2;
            border-bottom-left-radius: 4px;
        }
        .sender {
            font-size: 12px;
            font-weight: bold;
            color: #5288c1;
            margin-bottom: 4px;
        }
        .time {
            font-size: 10px;
            color: #8da4be;
            text-align: right;
            margin-top: 6px;
        }
        .media-img {
            max-width: 100%;
            border-radius: 8px;
            margin-top: 6px;
            display: block;
        }
        .media-video {
            max-width: 100%;
            border-radius: 8px;
            margin-top: 6px;
            display: block;
        }
        .media-audio {
            width: 100%;
            margin-top: 6px;
        }
        .media-file {
            display: inline-block;
            padding: 6px 12px;
            background: rgba(0, 0, 0, 0.25);
            border-radius: 6px;
            text-decoration: none;
            color: #64b5f6;
            margin-top: 6px;
            font-weight: 500;
        }"""

private fun writeManagerHtmlHeader(
    writer: Writer,
    chatTitle: String,
    exportDate: String,
    totalMessages: Int,
) {
    writer.write("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n")
    writer.write("    <meta charset=\"UTF-8\">\n")
    writer.write("    <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n")
    writer.write("    <title>TeleFlip Export - ${escapeManagerHtml(chatTitle)}</title>\n")
    writer.write("    <style>\n")
    writer.write(MANAGER_HTML_STYLES)
    writer.write("\n    </style>\n</head>\n<body>\n<div class=\"container\">\n")
    writer.write("    <div class=\"header\">\n")
    writer.write("        <h1>${escapeManagerHtml(chatTitle)}</h1>\n")
    writer.write("        <p>Exported from TeleFlip • $exportDate • $totalMessages Messages</p>\n")
    writer.write("    </div>\n    <div class=\"message-feed\">\n")
}

private fun writeManagerHtmlMessage(
    writer: Writer,
    msg: StagedChatMessage,
) {
    val rowClass = if (msg.isOutbound) "outbound" else "inbound"
    writer.write("        <div class=\"message-row $rowClass\">\n")
    writer.write("            <div class=\"message-box\">\n")
    if (!msg.isOutbound) {
        writer.write("                <div class=\"sender\">${escapeManagerHtml(msg.senderName)}</div>\n")
    }
    if (msg.text.isNotBlank()) {
        writer.write("                <div class=\"text\">${escapeManagerHtml(msg.text)}</div>\n")
    }
    writeManagerHtmlMedia(writer, msg.mediaType, msg.localRelativePath)
    writer.write("                <div class=\"time\">${escapeManagerHtml(msg.time)}</div>\n")
    writer.write("            </div>\n")
    writer.write("        </div>\n")
}

private fun writeManagerHtmlMedia(
    writer: Writer,
    mediaType: MediaType,
    relativeMedia: String?,
) {
    if (relativeMedia.isNullOrBlank()) return
    when (mediaType) {
        MediaType.PHOTO -> {
            writer.write("                <a href=\"$relativeMedia\" target=\"_blank\">")
            writer.write("<img class=\"media-img\" src=\"$relativeMedia\" alt=\"Photo\" /></a>\n")
        }
        MediaType.ANIMATION -> {
            writer.write("                <img class=\"media-img\" src=\"$relativeMedia\" alt=\"GIF\" />\n")
        }
        MediaType.VIDEO -> {
            writer.write("                <video class=\"media-video\" controls src=\"$relativeMedia\"></video>\n")
        }
        MediaType.VOICE, MediaType.AUDIO -> {
            writer.write("                <audio class=\"media-audio\" controls src=\"$relativeMedia\"></audio>\n")
        }
        MediaType.DOCUMENT -> {
            val fileName = relativeMedia.substringAfterLast('/')
            writer.write("                <a class=\"media-file\" href=\"$relativeMedia\" download>")
            writer.write("📄 ${escapeManagerHtml(fileName)}</a>\n")
        }
        else -> Unit
    }
}

private fun escapeManagerHtml(text: String): String =
    text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")
