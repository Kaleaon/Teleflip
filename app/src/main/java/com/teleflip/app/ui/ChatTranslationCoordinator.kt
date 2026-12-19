package com.teleflip.app.ui

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ImageCachePolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.TranslationLanguagePolicy
import org.drinkless.tdlib.TdApi

/**
 * Coordinates whole-chat inline translation state, bounded LRU caching, and
 * throttled TDLib [TdApi.TranslateMessageText] requests for visible messages
 * plus a small prefetch window.
 *
 * Original text in [MessageModel] and `ChatCache` is never mutated.
 */
class ChatTranslationCoordinator(
    private val translateMessage: (chatId: Long, messageId: Long, language: String, done: (Result<TdApi.FormattedText>) -> Unit) -> Unit,
    private val getTargetLanguage: () -> String,
    private val setTargetLanguage: (String) -> Unit,
    private val postToMain: (() -> Unit) -> Unit,
    private val onMessageTranslated: (chatId: Long, messageId: Long) -> Unit,
    private val onChatTranslationStateChanged: (chatId: Long) -> Unit,
    private val onShowToast: (message: String, isError: Boolean) -> Unit,
    maxCacheEntries: Int = DEFAULT_MAX_CACHE_ENTRIES,
) {
    data class TranslationKey(
        val chatId: Long,
        val messageId: Long,
        val languageCode: String,
    )

    private val lock = Any()
    private val cache = BoundedCache<TranslationKey, String>(maxCacheEntries)
    private val activeChats = mutableSetOf<Long>()
    private val hiddenChats = BoundedSet<Long>(MAX_HIDDEN_CHATS)
    private val inFlight = mutableSetOf<TranslationKey>()
    private val failedKeys = BoundedSet<TranslationKey>(MAX_FAILED_KEYS)
    private val pendingQueue = ArrayDeque<TranslationKey>()

    fun targetLanguage(): String = getTargetLanguage()

    fun shouldShowBanner(chat: ChatModel): Boolean = (chat.isTranslatable || chat.hasAutomaticTranslation) && !isBarHidden(chat.id)

    fun isBarHidden(chatId: Long): Boolean = synchronized(lock) { chatId in hiddenChats }

    fun hideBar(chatId: Long) {
        synchronized(lock) {
            hiddenChats.add(chatId)
            activeChats.remove(chatId)
            pendingQueue.removeAll { it.chatId == chatId }
        }
        onChatTranslationStateChanged(chatId)
    }

    fun isChatTranslated(chatId: Long): Boolean = synchronized(lock) { chatId in activeChats }

    /**
     * Toggles whole-chat translation on or off for [chatId].
     * Turning off immediately restores original text from memory without network calls.
     */
    fun toggleChatTranslation(
        chatId: Long,
        messages: List<MessageModel>,
        firstVisible: Int,
        lastVisible: Int,
    ): Boolean {
        val nowActive =
            synchronized(lock) {
                if (chatId in activeChats) {
                    activeChats.remove(chatId)
                    pendingQueue.removeAll { it.chatId == chatId }
                    false
                } else {
                    activeChats.add(chatId)
                    true
                }
            }
        onChatTranslationStateChanged(chatId)
        if (nowActive) {
            requestTranslationsForWindow(chatId, messages, firstVisible, lastVisible)
        }
        return nowActive
    }

    fun switchTargetLanguage(
        chatId: Long,
        newLanguageCode: String,
        messages: List<MessageModel>,
        firstVisible: Int,
        lastVisible: Int,
    ) {
        val normalized = TranslationLanguagePolicy.normalizeCode(newLanguageCode)
        setTargetLanguage(normalized)
        val isActive =
            synchronized(lock) {
                pendingQueue.removeAll { it.chatId == chatId }
                failedKeys.clear()
                chatId in activeChats
            }
        onChatTranslationStateChanged(chatId)
        if (isActive) {
            requestTranslationsForWindow(chatId, messages, firstVisible, lastVisible)
        }
    }

    /**
     * Returns `(translatedText, languageCode)` if whole-chat translation is active
     * for [message]'s chat and a cached translation exists; otherwise `null`.
     */
    fun resolveTranslation(message: MessageModel): Pair<String, String>? {
        if ((message.text.isBlank() && message.mediaCaption.isBlank()) || !isChatTranslated(message.chatId)) {
            return null
        }
        val lang = targetLanguage()
        val translated =
            synchronized(lock) {
                if (message.chatId !in activeChats) null else cache[TranslationKey(message.chatId, message.id, lang)]
            }
        return translated?.let { it to lang }
    }

    fun trimMemory(level: Int) {
        if (!ImageCachePolicy.shouldClearOnTrim(level)) return
        synchronized(lock) {
            cache.clear()
            failedKeys.clear()
        }
    }

    /**
     * Enqueues translations for visible messages plus a small prefetch window
     * when whole-chat translation is active for [chatId].
     */
    fun requestTranslationsForWindow(
        chatId: Long,
        messages: List<MessageModel>,
        firstVisible: Int,
        lastVisible: Int,
    ) {
        if (messages.isEmpty() || !isChatTranslated(chatId)) return
        val lang = targetLanguage()
        val window = computePrefetchWindow(messages.size, firstVisible, lastVisible)

        synchronized(lock) {
            if (chatId !in activeChats) return
            for (index in window) {
                val message = messages[index]
                if (!isMessageTranslatable(message)) continue
                val key = TranslationKey(chatId, message.id, lang)
                if (isKeyQueuedOrResolvedLocked(key)) continue
                pendingQueue.addLast(key)
            }
        }
        drainQueue()
    }

    private fun computePrefetchWindow(
        size: Int,
        firstVisible: Int,
        lastVisible: Int,
    ): IntRange {
        val safeFirst =
            if (firstVisible in 0 until size) {
                firstVisible
            } else {
                (size - FALLBACK_VISIBLE_COUNT).coerceAtLeast(0)
            }
        val safeLast =
            if (lastVisible in safeFirst until size) {
                lastVisible
            } else {
                size - 1
            }
        val start = (safeFirst - PREFETCH_WINDOW).coerceAtLeast(0)
        val end = (safeLast + PREFETCH_WINDOW).coerceAtMost(size - 1)
        return start..end
    }

    private fun isKeyQueuedOrResolvedLocked(key: TranslationKey): Boolean {
        return cache.containsKey(key) || key in inFlight || key in failedKeys || key in pendingQueue
    }

    fun isMessageTranslatable(message: MessageModel): Boolean {
        if (message.mediaType == MediaType.POLL || message.mediaType == MediaType.CHECKLIST) {
            return false
        }
        if (message.mediaCaption.isNotBlank()) return true
        val trimmed = message.text.trim()
        if (trimmed.isEmpty()) return false
        return trimmed !in NON_TRANSLATABLE_PLACEHOLDERS
    }

    private fun drainQueue() {
        val toDispatch = mutableListOf<TranslationKey>()
        synchronized(lock) {
            while (inFlight.size < MAX_CONCURRENT_REQUESTS && pendingQueue.isNotEmpty()) {
                val next = pendingQueue.removeFirst()
                if (next.chatId !in activeChats) continue
                if (cache.containsKey(next) || next in inFlight || next in failedKeys) continue
                inFlight.add(next)
                toDispatch.add(next)
            }
        }
        for (key in toDispatch) {
            dispatchTranslation(key)
        }
    }

    private fun dispatchTranslation(key: TranslationKey) {
        translateMessage(key.chatId, key.messageId, key.languageCode) { result ->
            postToMain {
                handleTranslationResult(key, result)
            }
        }
    }

    private fun handleTranslationResult(
        key: TranslationKey,
        result: Result<TdApi.FormattedText>,
    ) {
        result.fold(
            onSuccess = { formatted ->
                val translatedText = formatted.text.orEmpty()
                val shouldNotify =
                    synchronized(lock) {
                        inFlight.remove(key)
                        if (translatedText.isNotBlank()) {
                            cache[key] = translatedText
                            key.chatId in activeChats && targetLanguage() == key.languageCode
                        } else {
                            failedKeys.add(key)
                            false
                        }
                    }
                if (shouldNotify) {
                    onMessageTranslated(key.chatId, key.messageId)
                }
                drainQueue()
            },
            onFailure = { err ->
                val fatalMessage = TranslationLanguagePolicy.fatalTranslationErrorMessage(err.message)
                var wasReset = false
                synchronized(lock) {
                    inFlight.remove(key)
                    failedKeys.add(key)
                    if (fatalMessage != null && activeChats.remove(key.chatId)) {
                        pendingQueue.removeAll { it.chatId == key.chatId }
                        wasReset = true
                    }
                }
                if (wasReset && fatalMessage != null) {
                    onChatTranslationStateChanged(key.chatId)
                    onShowToast(fatalMessage, true)
                } else {
                    drainQueue()
                }
            },
        )
    }

    internal fun cachedCountForTesting(): Int = cache.size()

    internal fun failedCountForTesting(): Int = synchronized(lock) { failedKeys.size() }

    companion object {
        const val DEFAULT_MAX_CACHE_ENTRIES = 250
        const val PREFETCH_WINDOW = 4
        const val MAX_CONCURRENT_REQUESTS = 6
        private const val FALLBACK_VISIBLE_COUNT = 10
        private const val MAX_HIDDEN_CHATS = 128
        private const val MAX_FAILED_KEYS = 256
        private val NON_TRANSLATABLE_PLACEHOLDERS =
            setOf(
                "📷 [Photo]",
                "📹 [Video]",
                "🎞️ [GIF]",
                "🎤 [Voice Note]",
                "🎵 [Audio]",
                "📍 [Location]",
                "📍 [Live location]",
                "📍 [Live location ended]",
                "📊 [Poll]",
            )
    }
}
