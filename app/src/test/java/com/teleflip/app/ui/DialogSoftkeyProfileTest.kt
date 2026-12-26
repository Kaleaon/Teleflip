package com.teleflip.app.ui

import android.app.Application
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
class DialogSoftkeyProfileTest {
    private lateinit var context: Application
    private lateinit var mockTelegramManager: TelegramManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        mockTelegramManager = mock(TelegramManager::class.java)
        `when`(mockTelegramManager.currentUser).thenReturn(MutableStateFlow<UserProfileModel?>(null))
        `when`(mockTelegramManager.chatFolders).thenReturn(MutableStateFlow(emptyList<ChatFolderModel>()))
        `when`(mockTelegramManager.chats).thenReturn(MutableStateFlow(emptyList()))
        `when`(mockTelegramManager.getProxies()).thenReturn(emptyList())
        `when`(mockTelegramManager.getEnabledProxy()).thenReturn(null)
    }

    @Test
    fun testForgotPasscodeDestructiveProfileContract() {
        var confirmed = false
        val dialog =
            DestructiveActionDialog(
                context = context,
                spec = buildPasscodeResetSpec(),
                onConfirm = { confirmed = true },
            )
        dialog.show()

        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, dialog.window?.attributes?.height)

        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = dialog.findViewById<Button>(R.id.btn_destructive_confirm)
        assertEquals("Cancel", btnCancel.text.toString())
        assertEquals("Log Out & Reset", btnConfirm.text.toString())
        assertTrue("Initial focus must be on Cancel", btnCancel.hasFocus())
        assertEquals(Typeface.BOLD, btnConfirm.typeface?.style)

        assertSoftkeys(dialog, left = "", center = "Select", right = "Cancel")

        // Left softkey must be a no-op and keep dialog open
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue("Dialog must stay open on LSK press", dialog.isShowing)
        assertFalse("Confirm callback must not fire on LSK press", confirmed)

        // Moving focus to Log Out & Reset and pressing Center confirms
        btnConfirm.requestFocus()
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse("Dialog should dismiss after confirming", dialog.isShowing)
        assertTrue("Confirm callback should fire", confirmed)
    }

    @Test
    fun testDestructivePromptDialogUsesDestructiveProfile() {
        var confirmed = false
        val dialog =
            PromptDialog(
                context = context,
                spec =
                    PromptSpec(
                        title = "Reset?",
                        message = "This cannot be undone.",
                        positive = PromptAction("Reset") { confirmed = true },
                        negative = PromptAction("Cancel"),
                        destructive = true,
                    ),
            )
        dialog.show()

        assertSoftkeys(dialog, left = "", center = "Select", right = "Cancel")
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue("Destructive prompt must stay open on LSK press", dialog.isShowing)
        assertFalse("Destructive prompt must not confirm on LSK press", confirmed)
        dialog.dismiss()
    }

    @Test
    fun testEditableFormDialogsFollowContractAcrossInputAndButtonFocus() {
        // 1. AddContactDialog
        val addContact = AddContactDialog(context) { _, _, _ -> }
        addContact.show()
        assertSoftkeys(addContact, left = "Clear", center = "Save", right = "Cancel")
        addContact.findViewById<Button>(R.id.btn_contact_save).requestFocus()
        assertSoftkeys(addContact, left = "", center = "Select", right = "Cancel")
        addContact.dismiss()

        // 2. EditProfileDialog
        val editProfile = EditProfileDialog(context, mockTelegramManager)
        editProfile.show()
        assertSoftkeys(editProfile, left = "Clear", center = "Save", right = "Cancel")
        editProfile.findViewById<Button>(R.id.btn_edit_profile_save).requestFocus()
        assertSoftkeys(editProfile, left = "", center = "Select", right = "Cancel")
        editProfile.dismiss()

        // 3. McpSettingsDialog
        val mcpDialog = McpSettingsDialog(context)
        mcpDialog.show()
        mcpDialog.findViewById<LabeledInputView>(R.id.liv_mcp_server).editText.requestFocus()
        assertSoftkeys(mcpDialog, left = "Clear", center = "Save", right = "Cancel")
        mcpDialog.findViewById<Button>(R.id.btn_mcp_save).requestFocus()
        assertSoftkeys(mcpDialog, left = "", center = "Select", right = "Cancel")
        mcpDialog.dismiss()

        // 4. ProxySettingsDialog
        val proxyDialog = ProxySettingsDialog(context, mockTelegramManager)
        proxyDialog.show()
        proxyDialog.findViewById<LabeledInputView>(R.id.liv_proxy_server).editText.requestFocus()
        assertSoftkeys(proxyDialog, left = "Clear", center = "Save", right = "Cancel")
        proxyDialog.findViewById<Button>(R.id.btn_proxy_save_enable).requestFocus()
        assertSoftkeys(proxyDialog, left = "", center = "Select", right = "Cancel")
        proxyDialog.dismiss()

        // 5. ChatNotificationSettingsDialog
        val notifDialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 1L, "Test")
        notifDialog.show()
        assertSoftkeys(notifDialog, left = "", center = "Select", right = "Cancel")
        notifDialog.findViewById<Button>(R.id.btn_mute_preset_custom).performClick()
        assertSoftkeys(notifDialog, left = "Clear", center = "Save", right = "Cancel")
        notifDialog.dismiss()

        // 6. ChatExportDialog
        val exportDialog = ChatExportDialog(context, 1L, "Test") {}
        exportDialog.show()
        assertSoftkeys(exportDialog, left = "", center = "Select", right = "Cancel")
        exportDialog.dismiss()

        // 7. ChatFoldersDialog editor mode
        val foldersEditor = ChatFoldersDialog(context, mockTelegramManager, startInCreateMode = true)
        foldersEditor.show()
        val etTitle = foldersEditor.findViewById<LabeledInputView>(R.id.liv_folder_title).editText
        etTitle.requestFocus()
        assertSoftkeys(foldersEditor, left = "Clear", center = "Save", right = "Cancel")
        foldersEditor.findViewById<Button>(R.id.btn_folder_save).requestFocus()
        assertSoftkeys(foldersEditor, left = "", center = "Select", right = "Cancel")
        foldersEditor.dismiss()
    }

    @Test
    fun testNavigationDialogsFollowContractWithBackOnRight() {
        // 1. NewChatDialog
        val newChat = NewChatDialog(context, onStartChatByQuery = {}, onOpenSavedMessages = {}, onCreateGroup = {}, onCreateChannel = {})
        newChat.show()
        assertSoftkeys(newChat, left = "", center = "Select", right = "Back")
        val etNewChat = newChat.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText
        etNewChat.setText("alice")
        assertSoftkeys(newChat, left = "Clear", center = "Select", right = "Back")
        etNewChat.requestFocus()
        assertSoftkeys(newChat, left = "Clear", center = "Start", right = "Back")
        newChat.dismiss()

        // 2. SearchDialog
        val searchDialog = SearchDialog(context, mockTelegramManager, {}, { _, _ -> })
        searchDialog.show()
        assertSoftkeys(searchDialog, left = "Clear", center = "Select", right = "Back")
        searchDialog.dismiss()

        // 3. ChatFoldersDialog list mode
        val foldersList = ChatFoldersDialog(context, mockTelegramManager, startInCreateMode = false)
        foldersList.show()
        assertSoftkeys(foldersList, left = "New", center = "Select", right = "Back")
        foldersList.dismiss()
    }

    @Test(expected = IllegalArgumentException::class)
    fun testNavigationProfileRejectsLabelsOverEightCharactersInDebug() {
        val dialog = SearchDialog(context, mockTelegramManager, {}, { _, _ -> })
        dialog.show()
        try {
            dialog.applySoftkeyProfile(
                DialogSoftkeyProfile.Navigation(
                    leftLabel = "Clear Input",
                    centerLabel = "Select",
                    onBack = {},
                ),
            )
        } finally {
            dialog.dismiss()
        }
    }

    private fun assertSoftkeys(
        dialog: BaseDialog,
        left: String,
        center: String,
        right: String,
    ) {
        val actualLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString()
        val actualCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString()
        val actualRight = dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString()

        assertEquals(left, actualLeft)
        assertEquals(center, actualCenter)
        assertEquals(right, actualRight)
        assertTrue("Left label '$actualLeft' exceeds 8 chars", actualLeft.length <= SoftkeyManager.MAX_LABEL_LENGTH)
        assertTrue("Center label '$actualCenter' exceeds 8 chars", actualCenter.length <= SoftkeyManager.MAX_LABEL_LENGTH)
        assertTrue("Right label '$actualRight' exceeds 8 chars", actualRight.length <= SoftkeyManager.MAX_LABEL_LENGTH)
    }
}
