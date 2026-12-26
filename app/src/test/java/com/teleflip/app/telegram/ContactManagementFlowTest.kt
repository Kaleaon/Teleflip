package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ContactModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ContactManagementFlowTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockClient: Client

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockClient = mock(Client::class.java)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createFlow(
        scope: TestScope,
        client: Client? = mockClient,
        onSetContacts: (List<ContactModel>) -> Unit = {},
    ): ContactManagementFlow =
        ContactManagementFlow(
            context = mockContext,
            prefs = mockPrefs,
            scope = scope,
            tdClient = { client },
            chats = { emptyList() },
            setContacts = onSetContacts,
            applyUserStatus = { _, _ -> },
            syncContactsEnabled = { false },
            tag = "ContactManagementFlowTest",
        )

    @Test
    fun saveContact_withBlankPhone_sendsAddContactAndReloadsContacts() =
        runTest(testDispatcher) {
            val sentFunctions = mutableListOf<TdApi.Function<*>>()
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                sentFunctions.add(fn)
                when (fn) {
                    is TdApi.AddContact -> handler.onResult(TdApi.Ok())
                    is TdApi.GetContacts -> handler.onResult(TdApi.Users(1, longArrayOf(42L)))
                    is TdApi.GetUser ->
                        handler.onResult(
                            TdApi.User().apply {
                                id = 42L
                                firstName = "Alice"
                                lastName = "Smith"
                                phoneNumber = ""
                                isContact = true
                            },
                        )
                }
                null
            }.`when`(mockClient).send(any(), any())

            var cachedContacts: List<ContactModel> = emptyList()
            val flow = createFlow(this) { cachedContacts = it }

            var callbackSuccess = false
            var callbackError: String? = "unset"
            flow.saveContact(
                userId = 42L,
                firstName = "Alice",
                lastName = "Smith",
                phoneNumber = "",
            ) { ok, err ->
                callbackSuccess = ok
                callbackError = err
            }
            advanceUntilIdle()

            assertTrue(callbackSuccess)
            assertNull(callbackError)
            val addReq = sentFunctions.filterIsInstance<TdApi.AddContact>().single()
            assertEquals(42L, addReq.userId)
            assertEquals("Alice", addReq.contact.firstName)
            assertEquals("Smith", addReq.contact.lastName)
            assertEquals("", addReq.contact.phoneNumber)
            assertEquals(1, cachedContacts.size)
            assertEquals(42L, cachedContacts[0].userId)
            assertEquals("Alice", cachedContacts[0].firstName)
        }

    @Test
    fun saveContact_withPhone_normalizesPhoneNumber() =
        runTest(testDispatcher) {
            var capturedReq: TdApi.AddContact? = null
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                when (fn) {
                    is TdApi.AddContact -> {
                        capturedReq = fn
                        handler.onResult(TdApi.Ok())
                    }
                    is TdApi.GetContacts -> handler.onResult(TdApi.Users(0, LongArray(0)))
                }
                null
            }.`when`(mockClient).send(any(), any())

            val flow = createFlow(this)
            var okResult = false
            flow.saveContact(
                userId = 7L,
                firstName = "Bob",
                lastName = "",
                phoneNumber = "(555) 123-4567",
            ) { ok, _ -> okResult = ok }
            advanceUntilIdle()

            assertTrue(okResult)
            assertEquals("+5551234567", capturedReq?.contact?.phoneNumber)
        }

    @Test
    fun saveContact_returnsErrorOnTdApiErrorOrDisconnectedClient() =
        runTest(testDispatcher) {
            val disconnectedFlow = createFlow(this, client = null)
            var disconnectedOk = true
            var disconnectedErr: String? = null
            disconnectedFlow.saveContact(1L, "Test", "") { ok, err ->
                disconnectedOk = ok
                disconnectedErr = err
            }
            assertFalse(disconnectedOk)
            assertEquals("Client not connected", disconnectedErr)

            doAnswer { invocation ->
                val handler = invocation.arguments[1] as Client.ResultHandler
                handler.onResult(TdApi.Error(400, "USER_NOT_FOUND"))
                null
            }.`when`(mockClient).send(any(), any())

            val flow = createFlow(this)
            var errorOk = true
            var errorMsg: String? = null
            flow.saveContact(99L, "Ghost", "") { ok, err ->
                errorOk = ok
                errorMsg = err
            }
            advanceUntilIdle()

            assertFalse(errorOk)
            assertEquals("USER_NOT_FOUND", errorMsg)
        }

    @Test
    fun removeContact_sendsRemoveContactsAndReloadsContacts() =
        runTest(testDispatcher) {
            val sentFunctions = mutableListOf<TdApi.Function<*>>()
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                sentFunctions.add(fn)
                when (fn) {
                    is TdApi.RemoveContacts -> handler.onResult(TdApi.Ok())
                    is TdApi.GetContacts -> handler.onResult(TdApi.Users(0, LongArray(0)))
                }
                null
            }.`when`(mockClient).send(any(), any())

            var reloadedContacts: List<ContactModel>? = null
            val flow = createFlow(this) { reloadedContacts = it }

            var callbackSuccess = false
            var callbackError: String? = "unset"
            flow.removeContact(55L) { ok, err ->
                callbackSuccess = ok
                callbackError = err
            }
            advanceUntilIdle()

            assertTrue(callbackSuccess)
            assertNull(callbackError)
            val removeReq = sentFunctions.filterIsInstance<TdApi.RemoveContacts>().single()
            assertArrayEquals(longArrayOf(55L), removeReq.userIds)
            assertEquals(emptyList<ContactModel>(), reloadedContacts)
        }

    @Test
    fun removeContact_returnsErrorOnTdApiErrorOrDisconnectedClient() =
        runTest(testDispatcher) {
            val disconnectedFlow = createFlow(this, client = null)
            var disconnectedOk = true
            var disconnectedErr: String? = null
            disconnectedFlow.removeContact(55L) { ok, err ->
                disconnectedOk = ok
                disconnectedErr = err
            }
            assertFalse(disconnectedOk)
            assertEquals("Client not connected", disconnectedErr)

            doAnswer { invocation ->
                val handler = invocation.arguments[1] as Client.ResultHandler
                handler.onResult(TdApi.Error(500, "INTERNAL_ERROR"))
                null
            }.`when`(mockClient).send(any(), any())

            val flow = createFlow(this)
            var errorOk = true
            var errorMsg: String? = null
            flow.removeContact(55L) { ok, err ->
                errorOk = ok
                errorMsg = err
            }
            advanceUntilIdle()

            assertFalse(errorOk)
            assertEquals("INTERNAL_ERROR", errorMsg)
        }

    @Test
    fun loadContacts_usesUserCacheBeforeGetUser_andBatchesStatusAndContactWrites() =
        runTest(testDispatcher) {
            val cache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
            cache[1L] =
                TdApi.User().apply {
                    id = 1L
                    firstName = "Zoe"
                    lastName = "Cached"
                    phoneNumber = "+1000"
                    status = TdApi.UserStatusOnline(100)
                }
            val fetchedIds = mutableListOf<Long>()
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                when (fn) {
                    is TdApi.GetContacts -> handler.onResult(TdApi.Users(2, longArrayOf(1L, 2L)))
                    is TdApi.GetUser -> {
                        fetchedIds.add(fn.userId)
                        handler.onResult(
                            TdApi.User().apply {
                                id = fn.userId
                                firstName = "Alice"
                                lastName = "Fetched"
                                phoneNumber = "+2000"
                                status = TdApi.UserStatusRecently()
                            },
                        )
                    }
                }
                null
            }.`when`(mockClient).send(any(), any())

            val statusBatches = mutableListOf<Map<Long, TdApi.UserStatus>>()
            val contactWrites = mutableListOf<List<ContactModel>>()
            val flow =
                ContactManagementFlow(
                    context = mockContext,
                    prefs = mockPrefs,
                    scope = this,
                    tdClient = { mockClient },
                    chats = { emptyList() },
                    setContacts = { contactWrites.add(it) },
                    syncContactsEnabled = { false },
                    tag = "ContactManagementFlowTest",
                    userCache = cache,
                    applyUserStatuses = { statusBatches.add(it) },
                )

            var callbackResult: List<ContactModel>? = null
            flow.loadContacts { callbackResult = it }
            advanceUntilIdle()

            assertEquals(listOf(2L), fetchedIds)
            assertNotNull(cache[2L])
            assertEquals("Alice", cache[2L]?.firstName)
            assertEquals(1, statusBatches.size)
            assertEquals(setOf(1L, 2L), statusBatches.single().keys)
            assertEquals(1, contactWrites.size)
            assertEquals(listOf("Alice", "Zoe"), contactWrites.single().map { it.firstName })
            assertEquals(contactWrites.single(), callbackResult)
        }

    @Test
    fun loadContacts_boundsConcurrentGetUserRequests() =
        runTest(testDispatcher) {
            val cache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
            val totalContacts = 18
            val cap = 4
            val pendingGetUsers = ArrayDeque<Pair<Long, Client.ResultHandler>>()
            val inFlight = AtomicInteger(0)
            var peakInFlight = 0

            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                when (fn) {
                    is TdApi.GetContacts -> {
                        val ids = LongArray(totalContacts) { (it + 1).toLong() }
                        handler.onResult(TdApi.Users(totalContacts, ids))
                    }
                    is TdApi.GetUser -> {
                        val current = inFlight.incrementAndGet()
                        if (current > peakInFlight) peakInFlight = current
                        pendingGetUsers.addLast(fn.userId to handler)
                    }
                }
                null
            }.`when`(mockClient).send(any(), any())

            val flow =
                ContactManagementFlow(
                    context = mockContext,
                    prefs = mockPrefs,
                    scope = this,
                    tdClient = { mockClient },
                    chats = { emptyList() },
                    setContacts = {},
                    syncContactsEnabled = { false },
                    tag = "ContactManagementFlowTest",
                    userCache = cache,
                    applyUserStatuses = {},
                    maxConcurrentUserFetches = cap,
                )

            var result: List<ContactModel>? = null
            flow.loadContacts { result = it }
            advanceUntilIdle()

            assertEquals(cap, pendingGetUsers.size)
            assertTrue("Expected peak concurrency <= $cap, was $peakInFlight", peakInFlight <= cap)

            while (pendingGetUsers.isNotEmpty()) {
                val (uid, handler) = pendingGetUsers.removeFirst()
                inFlight.decrementAndGet()
                handler.onResult(
                    TdApi.User().apply {
                        id = uid
                        firstName = "User$uid"
                        lastName = ""
                        phoneNumber = ""
                        status = TdApi.UserStatusRecently()
                    },
                )
                advanceUntilIdle()
                assertTrue("Expected in-flight <= $cap, was ${inFlight.get()}", inFlight.get() <= cap)
            }

            assertEquals(cap, peakInFlight)
            assertEquals(totalContacts, result?.size)
            assertEquals(totalContacts, cache.size())
        }

    @Test
    fun loadContacts_coalescesConcurrentInFlightCalls() =
        runTest(testDispatcher) {
            val cache = BoundedCache<Long, TdApi.User>(TelegramManager.USER_CACHE_LIMIT)
            cache[10L] =
                TdApi.User().apply {
                    id = 10L
                    firstName = "Coalesced"
                    lastName = "Contact"
                    phoneNumber = ""
                }
            var getContactsCount = 0
            var pendingContactsHandler: Client.ResultHandler? = null
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                if (fn is TdApi.GetContacts) {
                    getContactsCount++
                    pendingContactsHandler = handler
                }
                null
            }.`when`(mockClient).send(any(), any())

            val flow =
                ContactManagementFlow(
                    context = mockContext,
                    prefs = mockPrefs,
                    scope = this,
                    tdClient = { mockClient },
                    chats = { emptyList() },
                    setContacts = {},
                    syncContactsEnabled = { false },
                    tag = "ContactManagementFlowTest",
                    userCache = cache,
                    applyUserStatuses = {},
                )

            var firstResult: List<ContactModel>? = null
            var secondResult: List<ContactModel>? = null
            flow.loadContacts { firstResult = it }
            flow.loadContacts { secondResult = it }
            flow.loadContacts(null)

            assertEquals(1, getContactsCount)
            pendingContactsHandler?.onResult(TdApi.Users(1, longArrayOf(10L)))
            advanceUntilIdle()

            assertEquals(listOf(10L), firstResult?.map { it.userId })
            assertEquals(listOf(10L), secondResult?.map { it.userId })

            // Subsequent load after completion starts a fresh GetContacts.
            flow.loadContacts()
            assertEquals(2, getContactsCount)
        }

    @Test
    fun clearImportedContacts_onOk_clearsSlotFingerprintResetsAutoSyncAndReloadsContacts() =
        runTest(testDispatcher) {
            val mockEditor = mock(SharedPreferences.Editor::class.java)
            `when`(mockContext.getSharedPreferences(anyString(), anyInt())).thenReturn(mockPrefs)
            `when`(mockPrefs.getInt(AccountSlotPolicy.PREF_ACTIVE_SLOT, AccountSlotPolicy.PRIMARY_SLOT)).thenReturn(2)
            `when`(mockPrefs.edit()).thenReturn(mockEditor)
            `when`(mockEditor.remove(anyString())).thenReturn(mockEditor)

            val sentFunctions = mutableListOf<TdApi.Function<*>>()
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                sentFunctions.add(fn)
                when (fn) {
                    is TdApi.ClearImportedContacts -> handler.onResult(TdApi.Ok())
                    is TdApi.GetContacts -> handler.onResult(TdApi.Users(0, LongArray(0)))
                }
                null
            }.`when`(mockClient).send(any(), any())

            var reloadedContacts: List<ContactModel>? = null
            val flow = createFlow(this) { reloadedContacts = it }
            val autoSyncField = ContactManagementFlow::class.java.getDeclaredField("autoContactSyncDone")
            autoSyncField.isAccessible = true
            autoSyncField.setBoolean(flow, true)

            var callbackSuccess = false
            var callbackError: String? = "unset"
            flow.clearImportedContacts { ok, err ->
                callbackSuccess = ok
                callbackError = err
            }
            advanceUntilIdle()

            assertTrue(callbackSuccess)
            assertNull(callbackError)
            assertEquals(1, sentFunctions.filterIsInstance<TdApi.ClearImportedContacts>().size)
            verify(mockEditor).remove("pref_contacts_import_fingerprint_2")
            verify(mockEditor).apply()
            assertFalse("autoContactSyncDone must be reset to false", autoSyncField.getBoolean(flow))
            assertEquals(emptyList<ContactModel>(), reloadedContacts)
        }

    @Test
    fun clearImportedContacts_returnsErrorOnTdApiErrorOrDisconnectedClientAndKeepsStateIntact() =
        runTest(testDispatcher) {
            val autoSyncField = ContactManagementFlow::class.java.getDeclaredField("autoContactSyncDone")
            autoSyncField.isAccessible = true

            val disconnectedFlow = createFlow(this, client = null)
            autoSyncField.setBoolean(disconnectedFlow, true)
            var disconnectedOk = true
            var disconnectedErr: String? = null
            disconnectedFlow.clearImportedContacts { ok, err ->
                disconnectedOk = ok
                disconnectedErr = err
            }
            assertFalse(disconnectedOk)
            assertEquals("Client not connected", disconnectedErr)
            assertTrue(autoSyncField.getBoolean(disconnectedFlow))
            verify(mockPrefs, never()).edit()

            doAnswer { invocation ->
                val handler = invocation.arguments[1] as Client.ResultHandler
                handler.onResult(TdApi.Error(500, "NETWORK_UNREACHABLE"))
                null
            }.`when`(mockClient).send(any(), any())

            val flow = createFlow(this)
            autoSyncField.setBoolean(flow, true)
            var errorOk = true
            var errorMsg: String? = null
            flow.clearImportedContacts { ok, err ->
                errorOk = ok
                errorMsg = err
            }
            advanceUntilIdle()

            assertFalse(errorOk)
            assertEquals("NETWORK_UNREACHABLE", errorMsg)
            assertTrue(autoSyncField.getBoolean(flow))
            verify(mockPrefs, never()).edit()
        }
}
