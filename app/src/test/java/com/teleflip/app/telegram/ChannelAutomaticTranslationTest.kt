package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito
import org.mockito.Mockito.mock

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelAutomaticTranslationTest {
    private lateinit var telegramManager: TelegramManager
    private lateinit var storedStrings: MutableMap<String, String?>
    private var prefStringReads = 0

    @Before
    fun setUp() {
        setTestMainDispatcher(UnconfinedTestDispatcher())
        storedStrings = mutableMapOf()
        prefStringReads = 0
        val context = mock(Context::class.java)
        val prefs = mock(SharedPreferences::class.java)
        val editor = mock(SharedPreferences.Editor::class.java)
        Mockito.`when`(context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)).thenReturn(prefs)
        Mockito.`when`(prefs.edit()).thenReturn(editor)
        Mockito.`when`(prefs.getString(Mockito.anyString(), Mockito.any())).thenAnswer { inv ->
            val key = inv.getArgument<String>(0)
            val def = inv.getArgument<String?>(1)
            if (key == ManagerSettingsFlow.KEY_TRANSLATION_TARGET_LANGUAGE) {
                prefStringReads++
            }
            storedStrings[key] ?: def
        }
        Mockito.`when`(editor.putString(Mockito.anyString(), Mockito.any())).thenAnswer { inv ->
            storedStrings[inv.getArgument(0)] = inv.getArgument(1)
            editor
        }
        Mockito.`when`(editor.putStringSet(Mockito.anyString(), Mockito.any())).thenReturn(editor)
        telegramManager = TelegramManager(context)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun translationTargetLanguagePersistsAndNormalizes() {
        telegramManager.translationTargetLanguage = "ES"
        assertEquals("es", storedStrings["translation_target_language"])
        assertEquals("es", telegramManager.translationTargetLanguage)

        telegramManager.translationTargetLanguage = "pt-br"
        assertEquals("pt-BR", storedStrings["translation_target_language"])
        assertEquals("pt-BR", telegramManager.translationTargetLanguage)
    }

    @Test
    fun translationTargetLanguageCachesReadUntilWriteOrReset() {
        storedStrings[ManagerSettingsFlow.KEY_TRANSLATION_TARGET_LANGUAGE] = "FR"

        assertEquals("fr", telegramManager.translationTargetLanguage)
        assertEquals("fr", telegramManager.translationTargetLanguage)
        assertEquals("fr", telegramManager.translationTargetLanguage)
        assertEquals(1, prefStringReads)

        telegramManager.translationTargetLanguage = "de"
        assertEquals("de", telegramManager.translationTargetLanguage)
        assertEquals("de", telegramManager.translationTargetLanguage)
        assertEquals(1, prefStringReads)

        storedStrings[ManagerSettingsFlow.KEY_TRANSLATION_TARGET_LANGUAGE] = "ja"
        telegramManager.resetTranslationTargetLanguageCache()
        assertEquals("ja", telegramManager.translationTargetLanguage)
        assertEquals("ja", telegramManager.translationTargetLanguage)
        assertEquals(2, prefStringReads)
    }

    @Test
    fun updateChannelAutomaticTranslationDispatchesTdApiAndUpdatesChatModel() {
        val chatId = -100777L
        val supergroupId = 777L
        val chatObj =
            TdApi.Chat().apply {
                id = chatId
                title = "News Channel"
                type = TdApi.ChatTypeSupergroup(supergroupId, true)
                isTranslatable = true
                positions = arrayOf(TdApi.ChatPosition(TdApi.ChatListMain(), 100L, false, null))
            }
        telegramManager.onResult(TdApi.UpdateNewChat(chatObj))

        val dispatched = mutableListOf<TdApi.Function<*>>()
        val client = mock(Client::class.java)
        Mockito.doAnswer { inv ->
            val fn = inv.getArgument<TdApi.Function<*>>(0)
            val handler = inv.getArgument<Client.ResultHandler>(1)
            dispatched.add(fn)
            when (fn) {
                is TdApi.GetChat -> handler.onResult(chatObj)
                is TdApi.GetSupergroup ->
                    handler.onResult(
                        TdApi.Supergroup().apply {
                            id = supergroupId
                            isChannel = true
                            status = TdApi.ChatMemberStatusCreator()
                        },
                    )
                is TdApi.GetSupergroupFullInfo -> handler.onResult(TdApi.SupergroupFullInfo())
                is TdApi.GetMe ->
                    handler.onResult(
                        TdApi.User().apply {
                            id = 42L
                        },
                    )
                is TdApi.GetChatMember ->
                    handler.onResult(
                        TdApi.ChatMember().apply {
                            status = TdApi.ChatMemberStatusCreator()
                        },
                    )
                else -> handler.onResult(TdApi.Ok())
            }
            null
        }.`when`(client).send(Mockito.any<TdApi.Function<*>>(), Mockito.any<Client.ResultHandler>())
        telegramManager.setTdClientForTesting(client)

        val latch1 = java.util.concurrent.CountDownLatch(1)
        var callbackOk: Boolean? = null
        var callbackErr: String? = null
        telegramManager.updateChannelAutomaticTranslation(chatId, enabled = true) { ok, err ->
            callbackOk = ok
            callbackErr = err
            latch1.countDown()
        }
        assertTrue(latch1.await(5, java.util.concurrent.TimeUnit.SECONDS))

        val toggleCall = dispatched.filterIsInstance<TdApi.ToggleSupergroupHasAutomaticTranslation>().single()
        assertEquals(supergroupId, toggleCall.supergroupId)
        assertTrue(toggleCall.hasAutomaticTranslation)
        assertTrue(callbackOk == true)
        assertEquals(null, callbackErr)

        assertTrue(awaitAutoTranslateState(chatId, expected = true))

        val latch2 = java.util.concurrent.CountDownLatch(1)
        telegramManager.updateChannelAutomaticTranslation(chatId, enabled = false) { ok, err ->
            callbackOk = ok
            callbackErr = err
            latch2.countDown()
        }
        assertTrue(latch2.await(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(callbackOk == true)
        assertEquals(null, callbackErr)
        assertTrue(awaitAutoTranslateState(chatId, expected = false))
    }

    private fun awaitAutoTranslateState(
        chatId: Long,
        expected: Boolean,
    ): Boolean {
        val deadline = System.currentTimeMillis() + 1_000L
        while (System.currentTimeMillis() < deadline) {
            val chat = telegramManager.chats.value.firstOrNull { it.id == chatId }
            if (chat != null && chat.hasAutomaticTranslation == expected) {
                return true
            }
            Thread.sleep(25)
        }
        return false
    }
}
