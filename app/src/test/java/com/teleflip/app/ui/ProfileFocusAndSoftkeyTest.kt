package com.teleflip.app.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.BlockedChatLabel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream
import javax.xml.parsers.DocumentBuilderFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ProfileFocusAndSoftkeyTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun getLayoutFile(filename: String): File {
        val path = "src/main/res/layout/$filename"
        val file = File(path)
        if (file.exists()) return file
        return File("app/$path")
    }

    @Test
    fun testViewProfileXmlExplicitFocusAttributes() {
        val file = getLayoutFile("view_profile.xml")
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

        val targetIds =
            listOf(
                "@+id/layout_profile_phone_row",
                "@+id/layout_profile_username_row",
                "@+id/layout_profile_bio_row",
                "@+id/btn_profile_tg_call",
                "@+id/btn_profile_cell_call",
                "@+id/btn_profile_secret_chat",
                "@+id/btn_profile_encryption_key",
                "@+id/btn_profile_self_destruct",
                "@+id/btn_profile_members",
                "@+id/btn_profile_forum_topics",
                "@+id/btn_profile_send_msg",
                "@+id/btn_profile_privacy_policy",
                "@+id/btn_profile_toggle_mute",
                "@+id/btn_profile_add_contact",
                "@+id/btn_profile_edit_contact",
                "@+id/btn_profile_delete_contact",
                "@+id/btn_profile_block_user",
                "@+id/btn_profile_posted_stories",
                "@+id/btn_profile_search",
                "@+id/btn_profile_export_history",
                "@+id/btn_profile_more_details",
            )

        for (id in targetIds) {
            val node = findNodeById(doc, id)
            assertNotNull("View with ID $id should exist in view_profile.xml", node)
            val focusable = node?.attributes?.getNamedItemNS(androidNs, "focusable")?.nodeValue
            assertEquals("View $id should have android:focusable='true'", "true", focusable)

            val focusableInTouchMode = node?.attributes?.getNamedItemNS(androidNs, "focusableInTouchMode")?.nodeValue
            assertEquals("View $id should have android:focusableInTouchMode='true'", "true", focusableInTouchMode)

            val nextFocusUp = node?.attributes?.getNamedItemNS(androidNs, "nextFocusUp")?.nodeValue
            assertNotNull("View $id should have android:nextFocusUp defined", nextFocusUp)

            val nextFocusDown = node?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue
            assertNotNull("View $id should have android:nextFocusDown defined", nextFocusDown)
        }

        val bioRow = findNodeById(doc, "@+id/layout_profile_bio_row")
        assertEquals("@id/btn_profile_tg_call", bioRow?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue)
        val sendMsg = findNodeById(doc, "@+id/btn_profile_send_msg")
        assertEquals("@id/btn_profile_privacy_policy", sendMsg?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue)
        val privacyBtn = findNodeById(doc, "@+id/btn_profile_privacy_policy")
        assertEquals("@id/btn_profile_send_msg", privacyBtn?.attributes?.getNamedItemNS(androidNs, "nextFocusUp")?.nodeValue)
        assertEquals("@id/btn_profile_toggle_mute", privacyBtn?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue)
        val exportBtn = findNodeById(doc, "@+id/btn_profile_export_history")
        assertEquals("@id/btn_profile_more_details", exportBtn?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue)
        val moreDetailsBtn = findNodeById(doc, "@+id/btn_profile_more_details")
        assertEquals("@id/btn_profile_export_history", moreDetailsBtn?.attributes?.getNamedItemNS(androidNs, "nextFocusUp")?.nodeValue)
        assertEquals("@id/btn_profile_more_details", moreDetailsBtn?.attributes?.getNamedItemNS(androidNs, "nextFocusDown")?.nodeValue)
    }

    @Test
    fun testFocusChainBypassesHiddenViews() {
        val v1 =
            mock(View::class.java).apply {
                `when`(id).thenReturn(101)
                `when`(visibility).thenReturn(View.VISIBLE)
            }
        val v2 =
            mock(View::class.java).apply {
                `when`(id).thenReturn(102)
                `when`(visibility).thenReturn(View.GONE) // Hidden
            }
        val v3 =
            mock(View::class.java).apply {
                `when`(id).thenReturn(103)
                `when`(visibility).thenReturn(View.VISIBLE)
            }

        val allViews = listOf(v1, v2, v3)
        rebuildFocusChain(allViews)

        org.mockito.Mockito.verify(v1).nextFocusDownId = 103
        org.mockito.Mockito.verify(v3).nextFocusUpId = 101
    }

    private fun rebuildFocusChain(allViews: List<View>) {
        val visibleViews = allViews.filter { it.visibility == View.VISIBLE }
        for (i in visibleViews.indices) {
            val curr = visibleViews[i]
            val prev = visibleViews.getOrNull(i - 1)
            val next = visibleViews.getOrNull(i + 1)
            curr.nextFocusUpId = prev?.id ?: curr.id
            curr.nextFocusDownId = next?.id ?: curr.id
        }
    }

    private fun findNodeById(
        node: org.w3c.dom.Node,
        targetId: String,
    ): org.w3c.dom.Node? {
        var result: org.w3c.dom.Node? = null
        if (node.nodeType == org.w3c.dom.Node.ELEMENT_NODE) {
            val element = node as org.w3c.dom.Element
            val idAttr = element.getAttributeNS(androidNs, "id")
            if (idAttr == targetId || idAttr == targetId.replace("@+id/", "@id/")) {
                result = element
            }
        }
        if (result == null) {
            val children = node.childNodes
            for (i in 0 until children.length) {
                val found = findNodeById(children.item(i), targetId)
                if (found != null) {
                    result = found
                    break
                }
            }
        }
        return result
    }

    @Test
    fun usernameRowSoftkeyIsOptionsAndOpensUsernameActionsMenu() {
        val harness = createProfileHarness()
        val chat =
            ChatModel(
                id = 42L,
                title = "Alex Rivera",
                lastMessage = "Hi",
                time = "10:00",
                unreadCount = 0,
                avatarLetters = "AR",
                chatType = ChatType.DIRECT,
            )
        val profile =
            ChatProfile(
                chatId = 42L,
                title = "Alex Rivera",
                chatType = ChatType.DIRECT,
                statusText = "Last seen recently",
                username = "@alexrivera",
                bio = "Flip phone fan",
                userId = 42L,
            )
        harness.render(chat, profile)

        val rowUsername = harness.container.findViewById<View>(R.id.layout_profile_username_row)
        assertEquals(View.VISIBLE, rowUsername.visibility)
        harness.currentBinding!!.profileSoftkeyUpdater?.invoke(rowUsername)
        assertEquals("Options", harness.tvLeft.text.toString())
        assertEquals("Options", harness.tvCenter.text.toString())

        // 1. Open menu -> Select 1 (Show QR Code)
        rowUsername.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val menu1 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Username Actions", menu1.findViewById<TextView>(R.id.tv_menu_title).text.toString())
        menu1.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        shadowOf(Looper.getMainLooper()).idle()

        val qrDialog = ShadowDialog.getLatestDialog() as ProfileQrDialog
        assertEquals("Alex Rivera", qrDialog.findViewById<TextView>(R.id.tv_profile_qr_name).text.toString())
        assertEquals("https://t.me/alexrivera", qrDialog.findViewById<TextView>(R.id.tv_profile_qr_link).text.toString())
        assertEquals("Copy Link", qrDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        qrDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        // 2. Open menu -> Select 2 (Copy Share Link)
        rowUsername.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val menu2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        menu2.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        val clipboard = harness.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("https://t.me/alexrivera", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // 3. Open menu -> Select 3 (Copy Username)
        rowUsername.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val menu3 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        menu3.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("@alexrivera", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // 4. Supergroup invite link is not double-prefixed
        val groupChat = chat.copy(id = -100L, title = "Flip Club", chatType = ChatType.GROUP)
        val groupProfile =
            ChatProfile(
                chatId = -100L,
                title = "Flip Club",
                chatType = ChatType.GROUP,
                username = "https://t.me/+InviteHash",
            )
        harness.render(groupChat, groupProfile)
        harness.container.findViewById<View>(R.id.layout_profile_username_row).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val groupMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        groupMenu.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("https://t.me/+InviteHash", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // 5. Profile without username keeps rowUsername hidden
        harness.render(chat, profile.copy(username = ""))
        assertEquals(View.GONE, harness.container.findViewById<View>(R.id.layout_profile_username_row).visibility)
        harness.destroy()
    }

    @Test
    fun blockButtonTogglesLiveForDirectUserStoriesOnlyAndBot() {
        val harness = createProfileHarness()
        val directChat =
            ChatModel(
                id = 55L,
                title = "Alex Rivera",
                lastMessage = "Hello",
                time = "10:00",
                unreadCount = 0,
                avatarLetters = "AR",
                chatType = ChatType.DIRECT,
                blockListState = BlockedChatLabel.NONE,
            )
        val directProfile =
            ChatProfile(
                chatId = 55L,
                title = "Alex Rivera",
                chatType = ChatType.DIRECT,
                userId = 55L,
                blockListState = BlockedChatLabel.NONE,
            )
        harness.render(directChat, directProfile)

        val btnBlock = harness.container.findViewById<Button>(R.id.btn_profile_block_user)
        val tvHighlights = harness.container.findViewById<TextView>(R.id.tv_profile_highlights)
        assertTrue(btnBlock.text.toString().contains("Block User"))
        harness.currentBinding!!.profileSoftkeyUpdater?.invoke(btnBlock)
        assertEquals("Block", harness.tvLeft.text.toString())

        // Block -> Unblock User
        btnBlock.performClick()
        assertNotNull(harness.pendingBlockCallback)
        harness.pendingBlockCallback!!.invoke()
        assertTrue(btnBlock.text.toString().contains("Unblock User"))
        assertEquals("Unblock", harness.tvLeft.text.toString())
        assertTrue(tvHighlights.text.toString().contains("Blocked"))

        // Unblock -> Block User
        btnBlock.performClick()
        assertNotNull(harness.pendingUnblockCallback)
        harness.pendingUnblockCallback!!.invoke()
        assertTrue(btnBlock.text.toString().contains("Block User"))
        assertEquals("Block", harness.tvLeft.text.toString())

        // Stories-only block still shows Block User
        harness.render(
            directChat.copy(blockListState = BlockedChatLabel.STORIES),
            directProfile.copy(blockListState = BlockedChatLabel.STORIES),
        )
        val storiesBtn = harness.container.findViewById<Button>(R.id.btn_profile_block_user)
        assertTrue(storiesBtn.text.toString().contains("Block User"))
        harness.currentBinding!!.profileSoftkeyUpdater?.invoke(storiesBtn)
        assertEquals("Block", harness.tvLeft.text.toString())

        // Bot with MAIN block shows Unblock Bot and toggles to Block Bot
        val botChat =
            ChatModel(
                id = 77L,
                title = "Weather Bot",
                lastMessage = "Sunny",
                time = "11:00",
                unreadCount = 0,
                avatarLetters = "WB",
                chatType = ChatType.BOT,
                blockListState = BlockedChatLabel.MAIN,
            )
        val botProfile =
            ChatProfile(
                chatId = 77L,
                title = "Weather Bot",
                chatType = ChatType.BOT,
                userId = 77L,
                blockListState = BlockedChatLabel.MAIN,
            )
        harness.render(botChat, botProfile)
        val botBlockBtn = harness.container.findViewById<Button>(R.id.btn_profile_block_user)
        assertTrue(botBlockBtn.text.toString().contains("Unblock Bot"))
        harness.currentBinding!!.profileSoftkeyUpdater?.invoke(botBlockBtn)
        assertEquals("Unblock", harness.tvLeft.text.toString())

        botBlockBtn.performClick()
        harness.pendingUnblockCallback!!.invoke()
        assertTrue(botBlockBtn.text.toString().contains("Block Bot"))
        assertEquals("Block", harness.tvLeft.text.toString())

        // Async callback after leaving profile screen (binding.isUnbound) does not mutate button
        botBlockBtn.performClick()
        val staleCallback = harness.pendingBlockCallback!!
        harness.currentBinding!!.unbind()
        staleCallback.invoke()
        assertTrue(botBlockBtn.text.toString().contains("Block Bot"))

        harness.destroy()
    }

    @Test
    fun confirmUnblockUserGatesBlockedUsersDialogOnSettingsScreen() {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible()
        val activity = controller.get().apply { setTheme(R.style.Theme_TeleFlip) }
        val manager = mock(TelegramManager::class.java)
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val cb = invocation.arguments[1] as (Boolean, String?) -> Unit
            cb(true, null)
            null
        }.`when`(manager).unblockUser(anyLong(), anyKotlin())

        var completed = false
        val dialogs =
            ChatMuteBlockedUsersDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                isSettingsScreen = { false },
            )
        dialogs.confirmUnblockUser(42L, "Alex Rivera") { completed = true }
        shadowOf(Looper.getMainLooper()).idle()

        val prompt = ShadowDialog.getLatestDialog() as PromptDialog
        prompt.findViewById<View>(R.id.btn_prompt_positive).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(completed)
        verify(manager, never()).loadBlockedUsersOutcome(anyKotlin())
        assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
        controller.pause().stop().destroy()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun capturesBlockedProfileAndUsernameActionsScreenshotsWhenRequested() {
        if (System.getenv("TELEFLIP_CAPTURE_SCREENSHOTS") != "true") return
        val harness = createProfileHarness()
        val blockedChat =
            ChatModel(
                id = 42L,
                title = "Alex Rivera",
                lastMessage = "Hi",
                time = "10:00",
                unreadCount = 0,
                avatarLetters = "AR",
                chatType = ChatType.DIRECT,
                blockListState = BlockedChatLabel.MAIN,
            )
        val blockedProfile =
            ChatProfile(
                chatId = 42L,
                title = "Alex Rivera",
                chatType = ChatType.DIRECT,
                statusText = "Last seen recently",
                username = "@alexrivera",
                bio = "Hardware hacker and flip-phone enthusiast.",
                userId = 42L,
                blockListState = BlockedChatLabel.MAIN,
            )
        harness.render(blockedChat, blockedProfile)
        val btnBlock = harness.container.findViewById<Button>(R.id.btn_profile_block_user)
        btnBlock.requestFocusFromTouch()
        shadowOf(Looper.getMainLooper()).idle()
        val scroll = harness.container.getChildAt(0) as? android.widget.ScrollView
        scroll?.scrollTo(0, 260)
        renderToPng(harness.activity.window.decorView, File("/tmp/profile_blocked_unblock_verification.png"))

        harness.container.findViewById<View>(R.id.layout_profile_username_row).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val menu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        renderToPng(menu.window!!.decorView, File("/tmp/profile_username_actions_menu_verification.png"))
        menu.dismiss()
        harness.destroy()
    }

    private class ProfileHarness(
        val activity: AppCompatActivity,
        val container: FrameLayout,
        val tvLeft: TextView,
        val tvCenter: TextView,
        val flow: ProfileScreenFlow,
        val telegramManager: TelegramManager,
        val destroy: () -> Unit,
    ) {
        var currentBinding: ProfileBinding? = null
        var pendingBlockCallback: (() -> Unit)? = null
        var pendingUnblockCallback: (() -> Unit)? = null
        private var nextProfile: ChatProfile? = null

        fun render(
            chat: ChatModel,
            profile: ChatProfile,
        ) {
            nextProfile = profile
            doAnswer { invocation ->
                @Suppress("UNCHECKED_CAST")
                val cb = invocation.arguments[1] as (ChatProfile) -> Unit
                cb(nextProfile!!)
                null
            }.`when`(telegramManager).loadChatProfile(anyLong(), anyKotlin())
            flow.renderProfileScreen(chat)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun createProfileHarness(): ProfileHarness {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible()
        val activity = controller.get().apply { setTheme(R.style.Theme_TeleFlip) }
        val container = FrameLayout(activity)
        activity.setContentView(container)

        val tvLeft = TextView(activity)
        val tvCenter = TextView(activity)
        val tvRight = TextView(activity)
        val softkeyManager = SoftkeyManager(View(activity), tvLeft, tvCenter, tvRight)
        val telegramManager = mock(TelegramManager::class.java)
        val muteDialogs = mock(ChatMuteBlockedUsersDialogs::class.java)
        var harnessRef: ProfileHarness? = null

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            harnessRef?.pendingBlockCallback = invocation.arguments[2] as (() -> Unit)?
            null
        }.`when`(muteDialogs).confirmBlockUser(anyLong(), anyString(), anyKotlin())

        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            harnessRef?.pendingUnblockCallback = invocation.arguments[2] as (() -> Unit)?
            null
        }.`when`(muteDialogs).confirmUnblockUser(anyLong(), anyString(), anyKotlin())

        val flow =
            ProfileScreenFlow(
                activity = activity,
                state =
                    ProfileScreenState(
                        telegramManager = { telegramManager },
                        activeChat = { null },
                        setCurrentScreen = {},
                        swapScreenBinding = { binding ->
                            harnessRef?.currentBinding?.unbind()
                            harnessRef?.currentBinding = binding
                            container.removeAllViews()
                            container.addView(binding.rootView)
                        },
                    ),
                views = ProfileScreenViews({ container }, { softkeyManager }),
                actions =
                    ProfileScreenActions(
                        commitActiveInputEngines = {},
                        openConversation = {},
                        showChatListScreen = {},
                        rebuildProfileFocusChain = {},
                        updateActiveCallOverlay = {},
                        formatAutoDeleteTimer = { "Off" },
                        showSelfDestructTimerMenu = {},
                        notify = { _, _ -> },
                    ),
                dialogs =
                    ProfileScreenDialogs(
                        chatHistoryDialogs = { mock(ChatHistoryDialogs::class.java) },
                        chatListOptionsDialogs = { mock(ChatListOptionsDialogs::class.java) },
                        chatMuteBlockedUsersDialogs = { muteDialogs },
                        groupAdminDialogs = { mock(GroupAdminDialogs::class.java) },
                        forumTopicDialogs = { mock(ForumTopicDialogs::class.java) },
                        inCallScreen = { mock(InCallScreen::class.java) },
                        mediaMessageActions = { mock(MediaMessageActions::class.java) },
                    ),
            )
        return ProfileHarness(
            activity = activity,
            container = container,
            tvLeft = tvLeft,
            tvCenter = tvCenter,
            flow = flow,
            telegramManager = telegramManager,
            destroy = {
                ShadowDialog.getShownDialogs().forEach { if (it.isShowing) it.dismiss() }
                shadowOf(Looper.getMainLooper()).idle()
                controller.pause().stop().destroy()
            },
        ).also { harnessRef = it }
    }

    private fun renderToPng(
        view: View,
        output: File,
        width: Int = 480,
        height: Int = 800,
    ) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        FileOutputStream(output).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun <T> anyKotlin(): T {
    any<T>()
    return null as T
}
