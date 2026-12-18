package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class InviteJoinDialogsTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun sampleGroup() =
        ChatModel(
            id = -10099L,
            title = "Weekend Hikers",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "WH",
        )

    private fun latestMenu(): OptionsMenuDialog {
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected OptionsMenuDialog", dialog)
        return dialog!!
    }

    private fun latestKeypadDialog(): KeypadTextDialog {
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("Expected KeypadTextDialog", dialog)
        return dialog!!
    }

    private fun dialogTitle(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    private fun dialogOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        }
    }

    private fun pressDigit(
        dialog: OptionsMenuDialog,
        digit: Int,
    ) {
        val keyCode = KeyEvent.KEYCODE_0 + digit
        dialog.onKeyDown(keyCode, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ShadowLooper.idleMainLooper()
    }

    private fun submitKeypadText(
        dialog: KeypadTextDialog,
        text: String,
    ) {
        dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.setText(text)
        dialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
    }

    @Suppress("UNCHECKED_CAST")
    private fun stubLoadInviteLinks(
        manager: TelegramManager,
        chatId: Long,
        links: List<InviteLinkPolicy.InviteLinkInfo>,
    ) {
        doAnswer { invocation ->
            val cb =
                invocation.arguments[1] as (List<InviteLinkPolicy.InviteLinkInfo>, String?) -> Unit
            cb(links, null)
            null
        }.`when`(manager).loadInviteLinks(
            org.mockito.ArgumentMatchers.eq(chatId),
            anyKotlin(),
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    @Test
    fun createInviteLink_configuratorTogglesApprovalClearsLimitAndSubmits() {
        val activity = createActivity()
        val chat = sampleGroup()
        val manager = mock(TelegramManager::class.java)
        stubLoadInviteLinks(manager, chat.id, emptyList())

        var capturedName: String? = null
        var capturedExpiry = -1
        var capturedLimit = -1
        var capturedApproval = false
        @Suppress("UNCHECKED_CAST")
        doAnswer { invocation ->
            capturedName = invocation.arguments[1] as String
            capturedExpiry = invocation.arguments[2] as Int
            capturedLimit = invocation.arguments[3] as Int
            capturedApproval = invocation.arguments[4] as Boolean
            val cb = invocation.arguments[5] as (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit
            cb(
                InviteLinkPolicy.InviteLinkInfo(
                    link = "https://t.me/+hike",
                    name = capturedName.orEmpty(),
                    expirationDate = capturedExpiry,
                    memberLimit = capturedLimit,
                    createsJoinRequest = capturedApproval,
                ),
                null,
            )
            null
        }.`when`(manager).createInviteLink(
            org.mockito.ArgumentMatchers.eq(chat.id),
            anyKotlin(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyBoolean(),
            anyKotlin(),
        )

        val notifications = mutableListOf<Pair<String, Boolean>>()
        val dialogs = InviteJoinDialogs(activity, manager, { m, e -> notifications.add(m to e) }, {})

        dialogs.showInviteLinksMenu(chat)
        val linksMenu = latestMenu()
        pressDigit(linksMenu, 1) // Create Invite Link...

        val configMenu = latestMenu()
        assertEquals("Configure Invite Link", dialogTitle(configMenu))
        assertEquals(
            listOf(
                "Name: (none)",
                "Approval: Off",
                "Expires: Never",
                "Member Limit: Unlimited",
                "Create Link",
                "Back",
            ),
            dialogOptionTitles(configMenu),
        )

        // Pick member limit 10 first
        pressDigit(configMenu, 4)
        val limitMenu = latestMenu()
        assertEquals("Member Limit", dialogTitle(limitMenu))
        pressDigit(limitMenu, 3) // 10

        val afterLimit = latestMenu()
        assertTrue(dialogOptionTitles(afterLimit).contains("Member Limit: 10"))

        // Toggle Approval On -> clears member limit & disables Member Limit row
        pressDigit(afterLimit, 2)
        val afterApproval = latestMenu()
        assertEquals(
            listOf(
                "Name: (none)",
                "Approval: On",
                "Expires: Never",
                "Member Limit: Off (approval on)",
                "Create Link",
                "Back",
            ),
            dialogOptionTitles(afterApproval),
        )
        assertTrue(notifications.any { it.first.contains("member limit cleared") })

        // Selecting row 4 while approval is On notifies and stays in configurator
        pressDigit(afterApproval, 4)
        val stillConfig = latestMenu()
        assertEquals("Configure Invite Link", dialogTitle(stillConfig))
        assertTrue(
            notifications.any {
                it.first.contains("Member limits do not apply when approval is enabled")
            },
        )

        // Pick Expires -> 1 day
        pressDigit(stillConfig, 3)
        val expiryMenu = latestMenu()
        pressDigit(expiryMenu, 3) // 1 day

        val readyToCreate = latestMenu()
        assertTrue(dialogOptionTitles(readyToCreate).contains("Expires: 1 day"))

        // Press 5 -> Create Link
        pressDigit(readyToCreate, 5)

        assertEquals("", capturedName)
        assertTrue(capturedExpiry > 0)
        assertEquals(0, capturedLimit)
        assertTrue(capturedApproval)
        assertTrue(notifications.any { it.first == "Invite link created and copied" })
    }

    @Test
    fun primaryLink_omitsEditLinkInActionsMenu() {
        val activity = createActivity()
        val chat = sampleGroup()
        val manager = mock(TelegramManager::class.java)
        val primary =
            InviteLinkPolicy.InviteLinkInfo(
                link = "https://t.me/+primary",
                isPrimary = true,
            )
        stubLoadInviteLinks(manager, chat.id, listOf(primary))

        val dialogs = InviteJoinDialogs(activity, manager, { _, _ -> }, {})
        dialogs.showInviteLinksMenu(chat)
        pressDigit(latestMenu(), 2) // Open primary link actions

        val actionsMenu = latestMenu()
        val titles = dialogOptionTitles(actionsMenu)
        assertFalse(titles.any { it.contains("Edit Link") })
        assertTrue(titles.any { it.contains("Copy Link") })
        assertTrue(titles.any { it.contains("Revoke Link") })
    }

    @Test
    fun secondaryLink_editLinkPrefillsAndRefreshesActionsMenu() {
        val activity = createActivity()
        val chat = sampleGroup()
        val manager = mock(TelegramManager::class.java)
        val secondary =
            InviteLinkPolicy.InviteLinkInfo(
                link = "https://t.me/+sec",
                name = "Hike Crew",
                isPrimary = false,
                memberCount = 2,
                memberLimit = 10,
                expirationDate = 0,
                createsJoinRequest = false,
            )
        stubLoadInviteLinks(manager, chat.id, listOf(secondary))

        var editedLink: String? = null
        var editedName: String? = null
        var editedLimit = -1
        @Suppress("UNCHECKED_CAST")
        doAnswer { invocation ->
            editedLink = invocation.arguments[1] as String
            editedName = invocation.arguments[2] as String
            editedLimit = invocation.arguments[4] as Int
            val cb = invocation.arguments[6] as (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit
            cb(
                secondary.copy(
                    name = editedName.orEmpty(),
                    memberLimit = editedLimit,
                ),
                null,
            )
            null
        }.`when`(manager).editInviteLink(
            org.mockito.ArgumentMatchers.eq(chat.id),
            anyKotlin(),
            anyKotlin(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyInt(),
            org.mockito.ArgumentMatchers.anyBoolean(),
            anyKotlin(),
        )

        val dialogs = InviteJoinDialogs(activity, manager, { _, _ -> }, {})
        dialogs.showInviteLinksMenu(chat)
        pressDigit(latestMenu(), 2) // Open secondary link actions

        val actionsMenu = latestMenu()
        val actionTitles = dialogOptionTitles(actionsMenu)
        assertTrue(actionTitles.any { it.contains("Edit Link") })
        pressDigit(actionsMenu, 2) // Edit Link...

        val editMenu = latestMenu()
        assertEquals("Edit Invite Link", dialogTitle(editMenu))
        assertEquals(
            listOf(
                "Name: Hike Crew",
                "Approval: Off",
                "Expires: Never",
                "Member Limit: 10",
                "Save Changes",
                "Back",
            ),
            dialogOptionTitles(editMenu),
        )

        // Update name via KeypadTextDialog
        pressDigit(editMenu, 1)
        submitKeypadText(latestKeypadDialog(), "Trail Leaders")

        val afterName = latestMenu()
        assertTrue(dialogOptionTitles(afterName).contains("Name: Trail Leaders"))

        // Update member limit via Custom count...
        pressDigit(afterName, 4)
        pressDigit(latestMenu(), 6) // Custom count...
        val customLimitDialog = latestKeypadDialog()
        val editText: EditText =
            customLimitDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        assertEquals("10", editText.text.toString())
        submitKeypadText(customLimitDialog, "25")

        val readyToSave = latestMenu()
        assertTrue(dialogOptionTitles(readyToSave).contains("Member Limit: 25"))
        pressDigit(readyToSave, 5) // Save Changes

        assertEquals("https://t.me/+sec", editedLink)
        assertEquals("Trail Leaders", editedName)
        assertEquals(25, editedLimit)

        val refreshedActions = latestMenu()
        assertEquals("Trail Leaders • 2/25 joined", dialogTitle(refreshedActions))
    }
}
