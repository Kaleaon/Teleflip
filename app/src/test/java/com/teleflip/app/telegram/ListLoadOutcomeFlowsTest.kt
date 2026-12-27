package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.InlineBotResult
import com.teleflip.app.model.InlineBotResultType
import com.teleflip.app.model.InlineQueryOutcome
import com.teleflip.app.model.InlineQueryPage
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.UiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ListLoadOutcomeFlowsTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var scope: CoroutineScope
    private lateinit var mockClient: Client
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        scope = CoroutineScope(SupervisorJob() + testDispatcher)
        mockClient = mock(Client::class.java)
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun contactManagementFlow_preservesCachedContactsOnErrorAndEmitsStaleWithError() {
        val cache = BoundedCache<Long, TdApi.User>(64)
        cache[1L] =
            TdApi.User().apply {
                id = 1L
                firstName = "Alice"
                lastName = "Chen"
                phoneNumber = "+15550142"
            }
        var shouldFail = false
        doAnswer { invocation ->
            val fn = invocation.arguments[0] as TdApi.Function<*>
            val handler = invocation.arguments[1] as Client.ResultHandler
            if (fn is TdApi.GetContacts) {
                if (shouldFail) {
                    handler.onResult(TdApi.Error(503, "Network unreachable"))
                } else {
                    handler.onResult(TdApi.Users(1, longArrayOf(1L)))
                }
            }
            null
        }.`when`(mockClient).send(any(), any())

        var publishedContacts = emptyList<ContactModel>()
        val flow =
            ContactManagementFlow(
                context = mockContext,
                prefs = mockPrefs,
                scope = scope,
                tdClient = { mockClient },
                chats = { emptyList() },
                setContacts = { publishedContacts = it },
                syncContactsEnabled = { false },
                tag = "ListLoadOutcomeFlowsTest",
                userCache = cache,
                currentContacts = { publishedContacts },
            )

        var firstOutcome: ListLoadOutcome<List<ContactModel>>? = null
        flow.loadContactsOutcome { firstOutcome = it }
        assertTrue(firstOutcome is ListLoadOutcome.Success)
        assertEquals(listOf("Alice"), (firstOutcome as ListLoadOutcome.Success).data.map { it.firstName })
        assertEquals(1, publishedContacts.size)

        shouldFail = true
        var secondOutcome: ListLoadOutcome<List<ContactModel>>? = null
        flow.loadContactsOutcome { secondOutcome = it }
        assertTrue("Expected StaleWithError, got $secondOutcome", secondOutcome is ListLoadOutcome.StaleWithError)
        val stale = secondOutcome as ListLoadOutcome.StaleWithError
        assertEquals(ListLoadErrorReason.NETWORK_UNAVAILABLE, stale.error)
        assertEquals(listOf("Alice"), stale.data.map { it.firstName })
        assertEquals("Cached contacts must not be wiped on error", 1, publishedContacts.size)
    }

    @Test
    fun contactManagementFlow_emitsFailureWhenCacheIsEmptyAndClientThrows() {
        `when`(mockClient.send(any(), any())).thenThrow(RuntimeException("network timeout"))
        val flow =
            ContactManagementFlow(
                context = mockContext,
                prefs = mockPrefs,
                scope = scope,
                tdClient = { mockClient },
                chats = { emptyList() },
                setContacts = {},
                syncContactsEnabled = { false },
                tag = "ListLoadOutcomeFlowsTest",
            )

        var outcome: ListLoadOutcome<List<ContactModel>>? = null
        flow.loadContactsOutcome { outcome = it }
        assertTrue(outcome is ListLoadOutcome.Failure)
        assertEquals(ListLoadErrorReason.TIMEOUT, (outcome as ListLoadOutcome.Failure).error)
    }

    @Test
    fun accountSecurityFlow_loadBlockedUsersOutcome_propagatesNullClientAndTdError() {
        val nullFlow = AccountSecurityFlow(scope = scope, tdClient = { null }, formatTime = { "now" })
        var nullOutcome: ListLoadOutcome<List<ContactModel>>? = null
        nullFlow.loadBlockedUsersOutcome { nullOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED), nullOutcome)

        doAnswer { invocation ->
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.Error(429, "FLOOD_WAIT_10"))
            null
        }.`when`(mockClient).send(any(), any())

        val flow = AccountSecurityFlow(scope = scope, tdClient = { mockClient }, formatTime = { "now" })
        var errOutcome: ListLoadOutcome<List<ContactModel>>? = null
        flow.loadBlockedUsersOutcome { errOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.RATE_LIMITED), errOutcome)
    }

    @Test
    fun accountSecurityFlow_loadActiveSessionsWithTtlOutcome_propagatesNullClientAndTdError() {
        val nullFlow = AccountSecurityFlow(scope = scope, tdClient = { null }, formatTime = { "now" })
        var nullOutcome: ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>? = null
        nullFlow.loadActiveSessionsWithTtlOutcome { nullOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.NOT_CONNECTED), nullOutcome)

        doAnswer { invocation ->
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.Error(408, "Request timed out"))
            null
        }.`when`(mockClient).send(any(), any())

        val flow = AccountSecurityFlow(scope = scope, tdClient = { mockClient }, formatTime = { "now" })
        var errOutcome: ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>? = null
        flow.loadActiveSessionsWithTtlOutcome { errOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.TIMEOUT), errOutcome)
    }

    @Test
    fun mediaSendFlow_searchInlineGifsOutcome_propagatesErrorsAndSuccess() {
        val inlineBots = mock(InlineBotEngine::class.java)
        var nextInlineOutcome: InlineQueryOutcome = InlineQueryOutcome.Error("Network offline")
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[5] as (InlineQueryOutcome) -> Unit
            cb(nextInlineOutcome)
            null
        }.`when`(inlineBots).queryInlineBot(
            anyString(),
            anyLong(),
            anyString(),
            anyString(),
            anyBoolean(),
            anyKotlin(),
        )

        val flow =
            MediaSendFlow(
                scope = scope,
                tdClient = { mockClient },
                tag = "ListLoadOutcomeFlowsTest",
                inlineBots = inlineBots,
                chatMap = mutableMapOf(),
                dispatchMessage = {},
                createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
                parseFormattedText = { TdApi.FormattedText(it, emptyArray()) },
                sendChatAction = { _, _ -> },
                resultHandler = Client.ResultHandler {},
                reportOperationError = {},
            )

        var errOutcome: ListLoadOutcome<List<SavedGifItem>>? = null
        flow.searchInlineGifsOutcome("cats", chatId = 1L) { errOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.NETWORK_UNAVAILABLE), errOutcome)

        nextInlineOutcome =
            InlineQueryOutcome.Success(
                InlineQueryPage(
                    botUsername = "gif",
                    botUserId = 1L,
                    queryId = 99L,
                    items =
                        listOf(
                            InlineBotResult(
                                id = "r1",
                                queryId = 99L,
                                type = InlineBotResultType.ANIMATION,
                                title = "Cat",
                                subtitle = UiText.Dynamic(""),
                                animationFileId = 77,
                                animationDuration = 2,
                            ),
                        ),
                    nextOffset = "",
                ),
            )
        var okOutcome: ListLoadOutcome<List<SavedGifItem>>? = null
        flow.searchInlineGifsOutcome("cats", chatId = 1L) { okOutcome = it }
        assertTrue(okOutcome is ListLoadOutcome.Success)
        assertEquals(1, (okOutcome as ListLoadOutcome.Success).data.size)
    }

    @Test
    fun stickerFlow_loadInstalledAndSearchStickersOutcome_propagatesFailures() {
        doAnswer { invocation ->
            val handler = invocation.arguments[1] as Client.ResultHandler
            handler.onResult(TdApi.Error(503, "Connection lost"))
            null
        }.`when`(mockClient).send(any(), any())

        val flow =
            StickerFlow(
                context = mockContext,
                prefs = mockPrefs,
                scope = scope,
                tdClient = { mockClient },
                tag = "ListLoadOutcomeFlowsTest",
                dispatchMessage = {},
                createSendOptions = { _, _, _ -> TdApi.MessageSendOptions() },
                requestFileDownload = { _, _ -> },
                resolveFile = { _, _ -> 0 to null },
                registerCustomEmojiSticker = { _, _ -> },
                reportOperationError = {},
            )

        var setsOutcome: ListLoadOutcome<List<StickerSetModel>>? = null
        flow.loadInstalledStickersOutcome { setsOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.NETWORK_UNAVAILABLE), setsOutcome)

        var searchOutcome: ListLoadOutcome<List<StickerItem>>? = null
        flow.searchStickersOutcome("wave") { searchOutcome = it }
        assertEquals(ListLoadOutcome.Failure(ListLoadErrorReason.NETWORK_UNAVAILABLE), searchOutcome)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        any<T>()
        return null as T
    }
}
