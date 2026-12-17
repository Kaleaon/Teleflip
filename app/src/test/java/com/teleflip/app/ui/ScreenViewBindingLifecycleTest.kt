package com.teleflip.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.security.CredentialStore
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.lang.ref.WeakReference

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenViewBindingLifecycleTest {
    private lateinit var context: Context

    private val testChat =
        ChatModel(
            id = 501L,
            title = "Alice",
            lastMessage = "Hello",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val testDispatcher = UnconfinedTestDispatcher()
        PasscodeManager.defaultDispatcher = testDispatcher
        PasscodeManager.ioDispatcher = testDispatcher
        CredentialStore.clearCacheForTesting()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        PasscodeManager.defaultDispatcher = Dispatchers.Default
        PasscodeManager.ioDispatcher = Dispatchers.IO
        CredentialStore.clearCacheForTesting()
    }

    @Test
    fun mainActivityAndControllersHoldNoPerScreenViewFieldsOutsideActiveBinding() {
        val allowedMainActivityViews =
            setOf(
                "mainContainer",
                "tvSoftkeyLeft",
                "tvSoftkeyCenter",
                "tvSoftkeyRight",
                "layoutActiveCallOverlay",
                "tvActiveCallOverlayText",
            )
        val forbiddenMainFields =
            MainActivity::class.java.declaredFields.filter { field ->
                val type = field.type
                val isViewOrAdapterOrEngine =
                    View::class.java.isAssignableFrom(type) ||
                        RecyclerView.Adapter::class.java.isAssignableFrom(type) ||
                        KeypadInputEngine::class.java.isAssignableFrom(type)
                isViewOrAdapterOrEngine && field.name !in allowedMainActivityViews
            }
        assertTrue(
            "MainActivity should hold no per-screen View/Adapter/KeypadInputEngine fields, found: ${forbiddenMainFields.map { it.name }}",
            forbiddenMainFields.isEmpty(),
        )

        val controllers =
            listOf(
                CallsScreen::class.java to emptySet<String>(),
                ChatListTabFilter::class.java to emptySet(),
                InlineBotDrawerController::class.java to emptySet(),
                WaitCodeFlow::class.java to emptySet(),
                PasscodeLockDialogs::class.java to setOf("mainContainer"),
            )
        for ((clazz, allowed) in controllers) {
            val leakingFields =
                clazz.declaredFields.filter { field ->
                    val type = field.type
                    val isRetainedUiRef =
                        View::class.java.isAssignableFrom(type) ||
                            RecyclerView.Adapter::class.java.isAssignableFrom(type) ||
                            KeypadInputEngine::class.java.isAssignableFrom(type) ||
                            Job::class.java.isAssignableFrom(type)
                    isRetainedUiRef && field.name !in allowed
                }
            assertTrue(
                "${clazz.simpleName} should hold no view/adapter/engine/job fields, found: ${leakingFields.map { it.name }}",
                leakingFields.isEmpty(),
            )
        }
    }

    @Test
    fun cyclingAllSevenScreensReplacesAndReleasesBindingsAndRootViews() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val replacedBindings = mutableListOf<Pair<String, WeakReference<ScreenViewBinding>>>()
            val replacedRoots = mutableListOf<Pair<String, WeakReference<View>>>()

            fun captureCurrent(label: String) {
                val binding = activity.screenBindingHost.activeScreenBinding
                assertNotNull("$label should install an active ScreenViewBinding", binding)
                replacedBindings.add(label to WeakReference(binding!!))
                replacedRoots.add(label to WeakReference(binding.rootView))
            }

            invokeRenderLogin(activity, AuthState.WaitPhoneNumber())
            assertTrue(activity.screenBindingHost.activeScreenBinding is LoginBinding)
            captureCurrent("Login")

            invokeRenderChatList(activity)
            assertTrue(activity.screenBindingHost.activeScreenBinding is ChatListBinding)
            captureCurrent("ChatList")

            activity.showCallsScreen(onlyMissed = false)
            assertTrue(activity.screenBindingHost.activeScreenBinding is CallsBinding)
            captureCurrent("Calls")

            invokeOpenConversation(activity, testChat)
            assertTrue(activity.screenBindingHost.activeScreenBinding is ConversationBinding)
            captureCurrent("Conversation")

            invokeRenderProfile(activity, testChat)
            assertTrue(activity.screenBindingHost.activeScreenBinding is ProfileBinding)
            captureCurrent("Profile")

            invokeRenderSettings(activity)
            assertTrue(activity.screenBindingHost.activeScreenBinding is SettingsBinding)
            captureCurrent("Settings")

            PasscodeManager.setPasscode(activity, "1234")
            PasscodeManager.lock()
            invokeShowChatList(activity)
            assertTrue(activity.screenBindingHost.activeScreenBinding is PasscodeLockBinding)
            captureCurrent("PasscodeLock")

            controller.pause().stop().destroy()
            shadowOf(activity.mainLooper).idleFor(java.time.Duration.ofSeconds(1))
            assertNull("onDestroy must clear activeScreenBinding", activity.screenBindingHost.activeScreenBinding)

            forceGcUntilCollected(replacedBindings.map { it.second } + replacedRoots.map { it.second })

            val retainedBindings = replacedBindings.mapNotNull { (label, ref) -> ref.get()?.let { "$label($it)" } }
            val retainedRoots = replacedRoots.mapNotNull { (label, ref) -> ref.get()?.let { "$label($it)" } }
            assertEquals("Replaced bindings should be garbage collected", emptyList<String>(), retainedBindings)
            assertEquals("Replaced rootViews should be garbage collected", emptyList<String>(), retainedRoots)
        } finally {
            PasscodeManager.disablePasscode(context)
        }
    }

    @Test
    fun leavingConversationCommitsPendingInputAndPreservesDraftBeforeUnbind() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val tgField = MainActivity::class.java.getDeclaredField("telegramManager").apply { isAccessible = true }
            val realTm = tgField.get(activity) as TelegramManager
            realTm.saveChatDraft(testChat.id, "")

            invokeOpenConversation(activity, testChat)
            val convBinding = activity.screenBindingHost.activeScreenBinding as ConversationBinding
            val engine = convBinding.composeInputEngine
            assertNotNull("ConversationBinding must hold composeInputEngine", engine)

            val downEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)
            assertTrue(engine!!.handleKeyEvent(KeyEvent.KEYCODE_2, downEvent))
            assertTrue("Multi-tap key should leave pending input before commit", engine.hasPendingInput)
            assertEquals("A", convBinding.etComposeInput?.text?.toString())

            // Navigate to ChatList; swapScreenBinding must commit input & save draft BEFORE unbinding.
            invokeRenderChatList(activity)

            assertTrue("Outgoing ConversationBinding must be unbound", convBinding.isUnbound)
            assertFalse("Pending input must be committed on exit", engine.hasPendingInput)
            assertNull("rvMessages adapter must be detached on unbind", convBinding.rvMessages?.adapter)
            assertNull("rvMessages background must be cleared on unbind", convBinding.rvMessages?.background)
            assertEquals("A", realTm.getChatDraft(testChat.id))
        } finally {
            controller.pause().stop().destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun leavingLoginCancelsQrJobClearsQrDrawableAndReleasesQrBitmap() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            invokeRenderLogin(activity, AuthState.WaitOtherDeviceConfirmation(link = "tg://login?token=unit"))
            val loginBinding = activity.screenBindingHost.activeScreenBinding as LoginBinding
            val ivQr = loginBinding.ivQrCode
            assertNotNull("LoginBinding must reference iv_login_qr", ivQr)

            val pendingJob =
                kotlinx.coroutines.CoroutineScope(Dispatchers.Unconfined).launch {
                    CompletableDeferred<Unit>().await()
                }
            loginBinding.qrGenerationJob?.cancel()
            loginBinding.qrGenerationJob = pendingJob

            val bitmapRef = attachTransientQrBitmap(ivQr!!)
            assertNotNull(ivQr.drawable)

            invokeRenderChatList(activity)

            assertTrue("LoginBinding must be unbound on exit", loginBinding.isUnbound)
            assertTrue("qrGenerationJob must be cancelled on login exit", pendingJob.isCancelled)
            assertNull("iv_login_qr drawable must be cleared on login exit", ivQr.drawable)

            forceGcUntilCollected(listOf(bitmapRef))
            assertNull("512x512 QR bitmap should be collectible after leaving Screen.LOGIN", bitmapRef.get())
        } finally {
            controller.pause().stop().destroy()
            shadowOf(activity.mainLooper).idle()
        }
    }

    @Test
    fun screenBindingHostSwapsAndUnbindsInDeterministicOrder() {
        val events = mutableListOf<String>()
        val container = FrameLayout(context)
        val rootA = View(context)
        val rootB = View(context)
        val bindingA =
            ConversationBinding(
                rootView = rootA,
                chatId = 1L,
                onClearWallpaperState = { events.add("unbindA") },
            )
        val bindingB = ChatListBinding(rootView = rootB)

        val host =
            ScreenBindingHost(
                mainContainer = { container },
                onBeforeUnbind = { outgoing ->
                    assertFalse("onBeforeUnbind must run before unbind()", outgoing.isUnbound)
                    events.add("beforeUnbind")
                },
                onClearSoftkeys = { events.add("clearSoftkeys") },
            )

        host.swapScreenBinding(bindingA)
        assertEquals(bindingA, host.activeScreenBinding)
        assertEquals(1, container.childCount)
        assertEquals(rootA, container.getChildAt(0))

        events.clear()
        host.swapScreenBinding(bindingB)
        assertEquals(listOf("beforeUnbind", "unbindA", "clearSoftkeys"), events)
        assertTrue(bindingA.isUnbound)
        assertEquals(bindingB, host.activeScreenBinding)
        assertEquals(1, container.childCount)
        assertEquals(rootB, container.getChildAt(0))

        host.swapScreenBinding(null)
        assertTrue(bindingB.isUnbound)
        assertNull(host.activeScreenBinding)
        assertEquals(0, container.childCount)
    }

    private fun invokeRenderLogin(
        activity: MainActivity,
        state: AuthState,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod("renderLoginScreen", AuthState::class.java)
        method.isAccessible = true
        method.invoke(activity, state)
        shadowOf(activity.mainLooper).idle()
    }

    private fun invokeRenderChatList(activity: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("renderChatListScreen")
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(activity.mainLooper).idle()
    }

    private fun invokeShowChatList(activity: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("showChatListScreen")
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(activity.mainLooper).idle()
    }

    private fun invokeOpenConversation(
        activity: MainActivity,
        chat: ChatModel,
    ) {
        val method =
            MainActivity::class.java.getDeclaredMethod(
                "openConversation",
                ChatModel::class.java,
                java.lang.Long::class.java,
                java.lang.Boolean.TYPE,
            )
        method.isAccessible = true
        method.invoke(activity, chat, null, false)
        shadowOf(activity.mainLooper).idle()
    }

    private fun invokeRenderProfile(
        activity: MainActivity,
        chat: ChatModel,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod("renderProfileScreen", ChatModel::class.java)
        method.isAccessible = true
        method.invoke(activity, chat)
        shadowOf(activity.mainLooper).idle()
    }

    private fun invokeRenderSettings(activity: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("renderSettingsScreen")
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(activity.mainLooper).idle()
    }

    private fun attachTransientQrBitmap(imageView: android.widget.ImageView): WeakReference<Bitmap> {
        val qrBitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        imageView.setImageBitmap(qrBitmap)
        return WeakReference(qrBitmap)
    }

    @Suppress("ExplicitGarbageCollectionCall")
    private fun forceGcUntilCollected(refs: List<WeakReference<*>>) {
        repeat(15) {
            if (refs.all { it.get() == null }) return
            System.gc()
            System.runFinalization()
            Thread.sleep(20)
        }
    }
}
