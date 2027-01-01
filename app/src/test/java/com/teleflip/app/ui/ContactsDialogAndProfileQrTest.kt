// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class ContactsDialogAndProfileQrTest {
    private val sampleContacts =
        listOf(
            ContactModel(
                userId = 101L,
                firstName = "Alex",
                lastName = "Rivera",
                phoneNumber = "+1 555-0142",
                username = "alexrivera",
                isOnline = true,
            ),
            ContactModel(
                userId = 102L,
                firstName = "Alex",
                lastName = "Chen",
                phoneNumber = "",
                username = "alexchen",
                isOnline = false,
            ),
            ContactModel(
                userId = 103L,
                firstName = "Alexandra",
                lastName = "Park",
                phoneNumber = "+1 555-0198",
                username = "alexpark",
                isOnline = false,
            ),
            ContactModel(
                userId = 104L,
                firstName = "Maya",
                lastName = "Patel",
                phoneNumber = "+1 555-0222",
                username = "mayap",
                isOnline = true,
            ),
        )

    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().visible().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun dispatchKey(
        dialog: BaseDialog,
        keyCode: Int,
    ) {
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun contactsDialogFiltersLiveUpdatesMatchCountAndHandlesClearAndBack() {
        val activity = createActivity()
        var addClicked = false
        var qrClicked = false
        var selected: Pair<ContactModel, String>? = null

        val dialog =
            ContactsDialog(
                context = activity,
                allContacts = sampleContacts,
                onAddContact = { addClicked = true },
                onMyQrCode = { qrClicked = true },
                onContactSelected = { contact, name -> selected = contact to name },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Contacts (4)", dialog.headerTitleForTesting())
        assertEquals(4, dialog.visibleContactsForTesting().size)

        dialog.etSearch.setText("Alex")
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Contacts (3 matches)", dialog.headerTitleForTesting())
        assertEquals(listOf(101L, 102L, 103L), dialog.visibleContactsForTesting().map { it.userId })

        dialog.handleClearPress()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("", dialog.etSearch.text.toString())
        assertEquals("Contacts (4)", dialog.headerTitleForTesting())

        assertTrue(dialog.openContactAt(0))
        assertFalse(dialog.isShowing)
        assertEquals(101L, selected?.first?.userId)
        assertEquals("Alex Rivera", selected?.second)
        assertFalse(addClicked)
        assertFalse(qrClicked)
    }

    @Test
    fun contactsDialogQuickActionsInvokeCallbacks() {
        val activity = createActivity()
        var addClicked = false
        var qrClicked = false

        val dialog =
            ContactsDialog(
                context = activity,
                allContacts = sampleContacts,
                onAddContact = { addClicked = true },
                onMyQrCode = { qrClicked = true },
                onContactSelected = { _, _ -> },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        dialog.btnAddContact.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(addClicked)
        assertFalse(dialog.isShowing)

        val dialog2 =
            ContactsDialog(
                context = activity,
                allContacts = sampleContacts,
                onAddContact = {},
                onMyQrCode = { qrClicked = true },
                onContactSelected = { _, _ -> },
            )
        dialog2.show()
        shadowOf(Looper.getMainLooper()).idle()
        dialog2.btnMyQrCode.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(qrClicked)
        assertFalse(dialog2.isShowing)
    }

    @Test
    fun shareContactSendsInputMessageContactAndRejectsMissingPhone() {
        val activity = createActivity()
        val sentFunctions = mutableListOf<TdApi.Function<*>>()
        val features =
            TelegramFeatures { fn, cb ->
                sentFunctions.add(fn)
                cb(TdApi.Message())
            }
        val manager = mock(TelegramManager::class.java)
        val destinationChat =
            ChatModel(
                id = 500L,
                title = "Maya Patel",
                lastMessage = "",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "M",
            )
        `when`(manager.chats).thenReturn(MutableStateFlow(listOf(destinationChat)))
        `when`(manager.features).thenReturn(features)
        `when`(manager.keypadTimeoutMs).thenReturn(1000L)

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val host =
            object : ContactsProfileHost {
                override fun openConversation(chat: ChatModel) = Unit

                override fun launchProfilePhotoPicker(): Boolean = false

                override fun refreshSettingsScreenIfShowing() = Unit
            }
        val dialogs = ContactsProfileDialogs(activity, manager, { msg, err -> notifications.add(msg to err) }, {}, host)

        // 1. Contact without phone number is rejected with clear message
        dialogs.showContactActionsMenu(sampleContacts[1], "Alex Chen")
        shadowOf(Looper.getMainLooper()).idle()
        val noPhoneMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        noPhoneMenu.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            listOf(ContactsFilterPolicy.NO_PHONE_SHARE_ERROR to true),
            notifications,
        )
        assertTrue(sentFunctions.isEmpty())

        // 2. Contact with phone number opens ChatPickerDialog -> PromptDialog -> sends InputMessageContact
        notifications.clear()
        dialogs.showContactActionsMenu(sampleContacts[0], "Alex Rivera")
        shadowOf(Looper.getMainLooper()).idle()
        val menu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        menu.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        val picker = ShadowDialog.getLatestDialog() as ChatPickerDialog
        picker.toggleChatSelection(destinationChat)
        picker.handleConfirmPress()
        shadowOf(Looper.getMainLooper()).idle()

        val prompt = ShadowDialog.getLatestDialog() as PromptDialog
        prompt.findViewById<View>(R.id.btn_prompt_positive).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1, sentFunctions.size)
        val sendMsg = sentFunctions.first() as TdApi.SendMessage
        assertEquals(500L, sendMsg.chatId)
        val content = sendMsg.inputMessageContent as TdApi.InputMessageContact
        assertEquals("+1 555-0142", content.contact.phoneNumber)
        assertEquals("Alex", content.contact.firstName)
        assertEquals("Rivera", content.contact.lastName)
        assertEquals(101L, content.contact.userId)
        assertEquals(listOf("Shared Alex Rivera to Maya Patel" to false), notifications)
    }

    @Test
    fun profileQrDialogRendersQrForUsernameAndEmptyStateWhenMissing() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val userFlow =
            MutableStateFlow<UserProfileModel?>(
                UserProfileModel(
                    userId = 7L,
                    firstName = "Jordan",
                    lastName = "Lee",
                    phoneNumber = "+15550100",
                    username = "jordanlee",
                ),
            )
        `when`(manager.currentUser).thenReturn(userFlow)

        var editProfileOpened = false
        val dialog = ProfileQrDialog(activity, manager) { editProfileOpened = true }
        dialog.show()
        waitForQrBitmap(dialog)

        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_profile_qr_ready).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_profile_qr_empty).visibility)
        assertEquals("https://t.me/jordanlee", dialog.findViewById<TextView>(R.id.tv_profile_qr_link).text.toString())
        assertEquals(
            activity.resources.getDimensionPixelSize(R.dimen.profile_qr_image_size),
            dialog.ivQrCode.layoutParams.width,
        )
        assertEquals(
            Math.round(196f * activity.resources.displayMetrics.density),
            dialog.ivQrCode.layoutParams.width,
        )
        assertNotNull((dialog.ivQrCode.drawable as? BitmapDrawable)?.bitmap)
        dispatchKey(dialog, KeyEvent.KEYCODE_BACK)
        assertFalse(dialog.isShowing)

        // Now test blank username empty state
        userFlow.value =
            UserProfileModel(
                userId = 7L,
                firstName = "Jordan",
                lastName = "Lee",
                phoneNumber = "+15550100",
                username = "",
            )
        val emptyDialog = ProfileQrDialog(activity, manager) { editProfileOpened = true }
        emptyDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, emptyDialog.findViewById<View>(R.id.layout_profile_qr_ready).visibility)
        assertEquals(View.VISIBLE, emptyDialog.findViewById<View>(R.id.layout_profile_qr_empty).visibility)
        emptyDialog.btnEditProfile.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(editProfileOpened)
        assertFalse(emptyDialog.isShowing)
    }

    @Test
    fun profileQrUrlNormalizesHandlesAndTmeLinks() {
        assertEquals("https://t.me/alexrivera", ContactsFilterPolicy.profileQrUrl("@alexrivera"))
        assertEquals("https://t.me/alexrivera", ContactsFilterPolicy.profileQrUrl("  alexrivera  "))
        assertEquals("https://t.me/mychannel", ContactsFilterPolicy.profileQrUrl("https://t.me/mychannel"))
        assertEquals("https://t.me/+AbCdEf123", ContactsFilterPolicy.profileQrUrl("https://t.me/+AbCdEf123"))
        assertEquals("https://t.me/mygroup", ContactsFilterPolicy.profileQrUrl("http://t.me/mygroup"))
        assertEquals("https://t.me/mybot", ContactsFilterPolicy.profileQrUrl("t.me/mybot"))
        assertEquals("https://t.me/MyChannel", ContactsFilterPolicy.profileQrUrl("HTTPS://T.ME/MyChannel"))
        assertNull(ContactsFilterPolicy.profileQrUrl(null))
        assertNull(ContactsFilterPolicy.profileQrUrl(""))
        assertNull(ContactsFilterPolicy.profileQrUrl("   "))
        assertNull(ContactsFilterPolicy.profileQrUrl("@"))
        assertNull(ContactsFilterPolicy.profileQrUrl("https://t.me/"))
        assertNull(ContactsFilterPolicy.profileQrUrl("t.me/"))
    }

    @Test
    fun profileQrDialogTargetProfileRendersQrAndCopyLinkWithoutObservingCurrentUser() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val copiedUrls = mutableListOf<String>()
        val dialog =
            ProfileQrDialog(
                context = activity,
                telegramManager = manager,
                targetProfile = ProfileQrDialog.Target("Alex Rivera", "t.me/alexrivera"),
                onCopyLink = { copiedUrls.add(it) },
            )
        dialog.show()
        waitForQrBitmap(dialog)

        verifyNoInteractions(manager)
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_profile_qr_ready).visibility)
        assertEquals(View.GONE, dialog.findViewById<View>(R.id.layout_profile_qr_empty).visibility)
        assertEquals("Profile QR Code", dialog.findViewById<TextView>(R.id.tv_profile_qr_title).text.toString())
        assertEquals("Alex Rivera", dialog.findViewById<TextView>(R.id.tv_profile_qr_name).text.toString())
        assertEquals("https://t.me/alexrivera", dialog.findViewById<TextView>(R.id.tv_profile_qr_link).text.toString())
        assertNotNull((dialog.ivQrCode.drawable as? BitmapDrawable)?.bitmap)

        val leftSoftkey = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Copy Link", leftSoftkey.text.toString())
        leftSoftkey.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("https://t.me/alexrivera", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        assertEquals(listOf("https://t.me/alexrivera"), copiedUrls)
        dialog.dismiss()
    }

    @Test
    fun profileQrDialogClearsImageOnDismissAndBlankUsernameTransition() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val userFlow =
            MutableStateFlow<UserProfileModel?>(
                UserProfileModel(
                    userId = 7L,
                    firstName = "Jordan",
                    lastName = "Lee",
                    phoneNumber = "+15550100",
                    username = "jordanlee",
                ),
            )
        `when`(manager.currentUser).thenReturn(userFlow)

        // Dismissing before show/onCreate must not throw UninitializedPropertyAccessException
        val unshownDialog = ProfileQrDialog(activity, manager) {}
        unshownDialog.dismiss()

        val dialog = ProfileQrDialog(activity, manager) {}
        dialog.show()
        waitForQrBitmap(dialog)

        assertNotNull(dialog.ivQrCode.drawable)

        // Transitioning to a blank username clears the QR image immediately
        userFlow.value =
            UserProfileModel(
                userId = 7L,
                firstName = "Jordan",
                lastName = "Lee",
                phoneNumber = "+15550100",
                username = "",
            )
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(dialog.ivQrCode.drawable)

        // Restoring a username regenerates the QR image, and dismiss clears it
        userFlow.value =
            UserProfileModel(
                userId = 7L,
                firstName = "Jordan",
                lastName = "Lee",
                phoneNumber = "+15550100",
                username = "jordanlee",
            )
        waitForQrBitmap(dialog)
        assertNotNull(dialog.ivQrCode.drawable)

        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(dialog.ivQrCode.drawable)
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-ldpi")
    fun profileQrDialogFitsNarrowViewportAndScrollsWithDpad() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val userFlow =
            MutableStateFlow<UserProfileModel?>(
                UserProfileModel(
                    userId = 7L,
                    firstName = "Jordan",
                    lastName = "Lee",
                    phoneNumber = "+15550100",
                    username = "jordanlee",
                ),
            )
        `when`(manager.currentUser).thenReturn(userFlow)

        val dialog = ProfileQrDialog(activity, manager) {}
        dialog.show()
        waitForQrBitmap(dialog)

        val density = activity.resources.displayMetrics.density
        val widthPx = Math.round(240f * density)
        val heightPx = Math.round(320f * density)
        val root = dialog.window!!.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, widthPx, heightPx)

        val expectedQrSizePx = Math.round(160f * density)
        val frame = dialog.findViewById<View>(R.id.layout_profile_qr_frame)
        val scrollChild = dialog.scrollView.getChildAt(0)
        assertEquals(expectedQrSizePx, dialog.ivQrCode.width)
        assertEquals(expectedQrSizePx, dialog.ivQrCode.height)
        assertTrue(
            "Expected QR frame (${frame.width}px) to fit within 240dp viewport (${widthPx}px)",
            frame.width <= widthPx,
        )
        assertTrue("Expected QR frame left >= 0, was ${frame.left}", frame.left >= 0)
        assertTrue(
            "Expected QR frame right (${frame.right}px) <= scrollView width (${dialog.scrollView.width}px)",
            frame.right <= dialog.scrollView.width,
        )
        assertTrue(
            "Expected scroll content width (${scrollChild.width}px) <= viewport (${widthPx}px)",
            scrollChild.width <= widthPx,
        )
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, dialog.scrollView.descendantFocusability)
        assertTrue("Expected scroll_profile_qr to have focus in ready state", dialog.scrollView.isFocused)

        assertTrue(
            "Expected content height (${scrollChild.height}px) to exceed scroll viewport (${dialog.scrollView.height}px)",
            scrollChild.height > dialog.scrollView.height,
        )

        // Two rapid presses + advancing the paused looper past the
        // smooth-scroll animation: a single press only starts the
        // ScrollView scroller, and idle() alone does not run its
        // animation frames under Robolectric (scrollY stayed 0 in
        // CI #3188). Same pattern as DiagnosticsDialogTest.
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        val scrolledDownY = dialog.scrollView.scrollY
        assertTrue("Expected D-pad Down to scroll content down, scrollY=$scrolledDownY", scrolledDownY > 0)

        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_UP)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_UP)
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        assertTrue(
            "Expected D-pad Up to scroll content back up from $scrolledDownY, got ${dialog.scrollView.scrollY}",
            dialog.scrollView.scrollY < scrolledDownY,
        )
        dialog.dismiss()
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-ldpi")
    fun profileQrDialogEmptyStateFocusesEditButtonAndHandlesTransitions() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        val emptyProfile =
            UserProfileModel(
                userId = 7L,
                firstName = "Jordan",
                lastName = "Lee",
                phoneNumber = "+15550100",
                username = "",
            )
        val readyProfile =
            UserProfileModel(
                userId = 7L,
                firstName = "Jordan",
                lastName = "Lee",
                phoneNumber = "+15550100",
                username = "jordanlee",
            )
        val userFlow = MutableStateFlow<UserProfileModel?>(emptyProfile)
        `when`(manager.currentUser).thenReturn(userFlow)

        var editProfileOpened = false
        val dialog = ProfileQrDialog(activity, manager) { editProfileOpened = true }
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_profile_qr_empty).visibility)
        assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, dialog.scrollView.descendantFocusability)
        assertTrue("Expected Edit Profile button to have focus in empty state", dialog.btnEditProfile.isFocused)

        // Transition to ready state while dialog is open
        userFlow.value = readyProfile
        waitForQrBitmap(dialog)

        val density = activity.resources.displayMetrics.density
        val widthPx = Math.round(240f * density)
        val heightPx = Math.round(320f * density)
        val root = dialog.window!!.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, widthPx, heightPx)

        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, dialog.scrollView.descendantFocusability)
        assertTrue("Expected scroll_profile_qr to gain focus on ready transition", dialog.scrollView.isFocused)
        assertEquals(0, dialog.scrollView.scrollY)

        // Same smooth-scroll animation advance as the narrow-viewport
        // test above; a single press + idle() can leave scrollY at 0.
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_DOWN)
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        val scrolledReadyY = dialog.scrollView.scrollY
        assertTrue("Expected D-pad Down to scroll in ready state", scrolledReadyY > 0)

        // Transition back to empty state while dialog is open
        userFlow.value = emptyProfile
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(
            "Expected ready-state scroll ($scrolledReadyY) to reset on empty transition, got ${dialog.scrollView.scrollY}",
            dialog.scrollView.scrollY < scrolledReadyY,
        )
        assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, dialog.scrollView.descendantFocusability)
        assertTrue("Expected Edit Profile button to regain focus on empty transition", dialog.btnEditProfile.isFocused)

        dispatchKey(dialog, KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(editProfileOpened)
        assertFalse(dialog.isShowing)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun capturesVisualVerificationScreenshotsWhenRequested() {
        val activity = createActivity()
        val contactsDialog =
            ContactsDialog(
                context = activity,
                allContacts = sampleContacts,
                onAddContact = {},
                onMyQrCode = {},
                onContactSelected = { _, _ -> },
            )
        contactsDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        contactsDialog.etSearch.setText("Alex")
        shadowOf(Looper.getMainLooper()).idle()

        val contactsRoot = contactsDialog.window!!.decorView
        val widthSpec = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        contactsRoot.measure(widthSpec, heightSpec)
        contactsRoot.layout(0, 0, 480, 800)
        assertTrue(contactsDialog.rvContacts.height > 0)
        assertEquals(3, contactsDialog.rvContacts.adapter?.itemCount)
        if (System.getenv("TELEFLIP_CAPTURE_SCREENSHOTS") == "true") {
            contactsDialog.rvContacts.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            shadowOf(Looper.getMainLooper()).idle()
            renderViewToPng(contactsRoot, File("/tmp/contacts_dialog_verification.png"))
        }
        contactsDialog.dismiss()

        val manager = mock(TelegramManager::class.java)
        `when`(manager.currentUser).thenReturn(
            MutableStateFlow(
                UserProfileModel(
                    userId = 7L,
                    firstName = "Alex",
                    lastName = "Rivera",
                    phoneNumber = "+15550142",
                    username = "alexrivera",
                ),
            ),
        )
        val qrDialog = ProfileQrDialog(activity, manager) {}
        qrDialog.show()
        waitForQrBitmap(qrDialog)
        val qrRoot = qrDialog.window!!.decorView
        qrRoot.measure(widthSpec, heightSpec)
        qrRoot.layout(0, 0, 480, 800)
        assertTrue(qrDialog.ivQrCode.height > 0)
        if (System.getenv("TELEFLIP_CAPTURE_SCREENSHOTS") == "true") {
            renderViewToPng(qrRoot, File("/tmp/profile_qr_verification.png"))
        }
        qrDialog.dismiss()

        val targetQrDialog =
            ProfileQrDialog(
                context = activity,
                telegramManager = manager,
                targetProfile = ProfileQrDialog.Target("Alex Rivera", "https://t.me/alexrivera"),
            )
        targetQrDialog.show()
        waitForQrBitmap(targetQrDialog)
        val targetQrRoot = targetQrDialog.window!!.decorView
        targetQrRoot.measure(widthSpec, heightSpec)
        targetQrRoot.layout(0, 0, 480, 800)
        assertTrue(targetQrDialog.ivQrCode.height > 0)
        if (System.getenv("TELEFLIP_CAPTURE_SCREENSHOTS") == "true") {
            renderViewToPng(targetQrRoot, File("/tmp/profile_qr_target_verification.png"))
        }
        targetQrDialog.dismiss()
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-ldpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun capturesNarrowProfileQrVerificationScreenshotWhenRequested() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.currentUser).thenReturn(
            MutableStateFlow(
                UserProfileModel(
                    userId = 7L,
                    firstName = "Alex",
                    lastName = "Rivera",
                    phoneNumber = "+15550142",
                    username = "alexrivera",
                ),
            ),
        )
        val qrDialog = ProfileQrDialog(activity, manager) {}
        qrDialog.show()
        waitForQrBitmap(qrDialog)
        val density = activity.resources.displayMetrics.density
        val widthPx = Math.round(240f * density)
        val heightPx = Math.round(320f * density)
        val qrRoot = qrDialog.window!!.decorView
        qrRoot.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
        )
        qrRoot.layout(0, 0, widthPx, heightPx)
        assertTrue(qrDialog.ivQrCode.height > 0)
        assertTrue(qrDialog.findViewById<View>(R.id.layout_profile_qr_frame).width <= widthPx)
        if (System.getenv("TELEFLIP_CAPTURE_SCREENSHOTS") == "true") {
            renderViewToPng(qrRoot, File("/tmp/profile_qr_narrow_240x320.png"), widthPx, heightPx)
        }
        qrDialog.dismiss()
    }

    private fun waitForQrBitmap(dialog: ProfileQrDialog) {
        val deadline = System.currentTimeMillis() + 3000L
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if ((dialog.ivQrCode.drawable as? BitmapDrawable)?.bitmap != null) return
            Thread.sleep(15L)
        }
    }

    private fun renderViewToPng(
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
        val canvas = Canvas(bitmap)
        view.draw(canvas)
        FileOutputStream(output).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }
}
