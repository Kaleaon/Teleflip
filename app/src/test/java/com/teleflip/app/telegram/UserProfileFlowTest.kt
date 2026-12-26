// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.model.PersonalChatOption
import com.teleflip.app.model.ProfileBirthdate
import com.teleflip.app.model.UserProfileModel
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class UserProfileFlowTest {
    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var context: Application
    private lateinit var mockClient: Client
    private val sentQueries = mutableListOf<TdApi.Function<*>>()
    private var storedUser: UserProfileModel? = null
    private var queryHandler: (TdApi.Function<*>) -> TdApi.Object = { TdApi.Ok() }
    private lateinit var flow: UserProfileFlow

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        mockClient = mock(Client::class.java)
        sentQueries.clear()
        storedUser = null
        queryHandler = { TdApi.Ok() }
        flow =
            UserProfileFlow(
                context = context,
                scope = CoroutineScope(SupervisorJob() + testDispatcher),
                tdClient = { mockClient },
                sendQuery = { fn ->
                    sentQueries.add(fn)
                    queryHandler(fn)
                },
                currentUser = { storedUser },
                setCurrentUser = { storedUser = it },
                setCurrentUserIsPremium = {},
                isReady = { true },
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadCurrentUserReadsBirthdateAndResolvesPersonalChatTitle() {
        val clientCalls = mutableListOf<TdApi.Function<*>>()
        doAnswer { invocation ->
            val fn = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler>(1)
            clientCalls.add(fn)
            when (fn) {
                is TdApi.GetMe -> {
                    handler.onResult(
                        TdApi.User().apply {
                            id = 7L
                            firstName = "Ada"
                            lastName = "Lovelace"
                            phoneNumber = "+15551234567"
                            usernames =
                                TdApi.Usernames().apply {
                                    activeUsernames = arrayOf("adalovelace")
                                }
                        },
                    )
                }
                is TdApi.GetUserFullInfo -> {
                    handler.onResult(
                        TdApi.UserFullInfo().apply {
                            bio = TdApi.FormattedText("Analytical Engine notes", emptyArray())
                            birthdate = TdApi.Birthdate(10, 12, 1992)
                            personalChatId = -100999L
                        },
                    )
                }
                is TdApi.GetChat -> {
                    handler.onResult(
                        TdApi.Chat().apply {
                            id = fn.chatId
                            title = "Analytical Updates"
                        },
                    )
                }
            }
            null
        }.`when`(mockClient).send(any(), any())

        var loaded: UserProfileModel? = null
        flow.loadCurrentUser { loaded = it }

        assertNotNull(loaded)
        assertEquals(10, loaded?.birthdateDay)
        assertEquals(12, loaded?.birthdateMonth)
        assertEquals(1992, loaded?.birthdateYear)
        assertEquals(-100999L, loaded?.personalChatId)
        assertEquals("Analytical Updates", loaded?.personalChatTitle)
        assertTrue(clientCalls.any { it is TdApi.GetChat && it.chatId == -100999L })
    }

    @Test
    fun updateProfileClearsExistingUsernameWithEmptySetUsername() {
        storedUser =
            UserProfileModel(
                userId = 7L,
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+15551234567",
                username = "adalovelace",
                bio = "Notes",
            )

        var okResult = false
        flow.updateProfile(
            firstName = "Ada",
            lastName = "Lovelace",
            bio = "Notes",
            username = "",
            birthdate = null,
            personalChatId = 0L,
        ) { ok, _ -> okResult = ok }

        assertTrue(okResult)
        assertEquals(1, sentQueries.size)
        val setUsername = sentQueries.single() as TdApi.SetUsername
        assertEquals("", setUsername.username)
    }

    @Test
    fun updateProfileSkipsUnchangedBlankUsernameAndUnchangedFields() {
        storedUser =
            UserProfileModel(
                userId = 7L,
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+15551234567",
                username = "",
                bio = "Notes",
                birthdateDay = 10,
                birthdateMonth = 12,
                birthdateYear = 1992,
                personalChatId = -100555L,
            )

        var okResult = false
        flow.updateProfile(
            firstName = "Ada",
            lastName = "Lovelace",
            bio = "Notes",
            username = "",
            birthdate = ProfileBirthdate(day = 10, month = 12, year = 1992),
            personalChatId = -100555L,
        ) { ok, _ -> okResult = ok }

        assertTrue(okResult)
        assertTrue("No TDLib queries should be sent when nothing changed", sentQueries.isEmpty())
    }

    @Test
    fun updateProfileSendsSetBirthdateAndSetPersonalChatOnlyWhenChanged() {
        storedUser =
            UserProfileModel(
                userId = 7L,
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+15551234567",
                username = "",
                bio = "Notes",
                birthdateDay = 10,
                birthdateMonth = 12,
                birthdateYear = 1992,
                personalChatId = -100555L,
            )

        flow.updateProfile(
            firstName = "Ada",
            lastName = "Lovelace",
            bio = "Notes",
            username = "",
            birthdate = ProfileBirthdate(day = 29, month = 2, year = 0),
            personalChatId = -100888L,
        ) { _, _ -> }

        assertEquals(2, sentQueries.size)
        val setBirthdate = sentQueries[0] as TdApi.SetBirthdate
        assertEquals(29, setBirthdate.birthdate.day)
        assertEquals(2, setBirthdate.birthdate.month)
        assertEquals(0, setBirthdate.birthdate.year)
        val setPersonalChat = sentQueries[1] as TdApi.SetPersonalChat
        assertEquals(-100888L, setPersonalChat.chatId)

        // Now test clearing birthdate and unlinking personal channel
        sentQueries.clear()
        flow.updateProfile(
            firstName = "Ada",
            lastName = "Lovelace",
            bio = "Notes",
            username = "",
            birthdate = null,
            personalChatId = 0L,
        ) { _, _ -> }

        assertEquals(2, sentQueries.size)
        val clearBirthdate = sentQueries[0] as TdApi.SetBirthdate
        assertNull(clearBirthdate.birthdate)
        val unlinkChat = sentQueries[1] as TdApi.SetPersonalChat
        assertEquals(0L, unlinkChat.chatId)
    }

    @Test
    fun loadSuitablePersonalChatsReturnsResolvedChannelTitles() {
        queryHandler = { fn ->
            when (fn) {
                is TdApi.GetSuitablePersonalChats -> TdApi.Chats(2, longArrayOf(-1001L, -1002L))
                is TdApi.GetChat -> {
                    TdApi.Chat().apply {
                        id = fn.chatId
                        title = if (fn.chatId == -1001L) "Analytical Updates" else "Engine Log"
                    }
                }
                else -> TdApi.Ok()
            }
        }

        var resultChats: List<PersonalChatOption> = emptyList()
        var resultErr: String? = "unset"
        flow.loadSuitablePersonalChats { chats, err ->
            resultChats = chats
            resultErr = err
        }

        assertNull(resultErr)
        assertEquals(
            listOf(
                PersonalChatOption(-1001L, "Analytical Updates"),
                PersonalChatOption(-1002L, "Engine Log"),
            ),
            resultChats,
        )
    }
}
