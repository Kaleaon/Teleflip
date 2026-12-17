package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock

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
}
