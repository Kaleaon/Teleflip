package com.teleflip.app.accessibility

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Switch
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.CallAudioRouteType
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.ProxyStorage
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.CallsScreen
import com.teleflip.app.ui.ChatExportDialog
import com.teleflip.app.ui.ChatFolderTabs
import com.teleflip.app.ui.ChatFoldersDialog
import com.teleflip.app.ui.ChatNotificationSettingsDialog
import com.teleflip.app.ui.ChecklistDialog
import com.teleflip.app.ui.InCallScreen
import com.teleflip.app.ui.PollDialog
import com.teleflip.app.ui.ProxySettingsDialog
import com.teleflip.app.ui.SearchDialog
import com.teleflip.app.ui.SettingsCategory
import com.teleflip.app.ui.SoftkeyManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper

private data class NodeSnapshot(
    val className: String?,
    val roleDescription: String?,
    val isCheckable: Boolean,
    val isChecked: Boolean,
    val isSelected: Boolean,
    val isClickable: Boolean,
    val isEnabled: Boolean,
    val stateDescription: String?,
    val contentDescription: String?,
    val collectionRowCount: Int?,
    val collectionColumnCount: Int?,
    val collectionSelectionMode: Int?,
    val collectionItemRowIndex: Int?,
    val collectionItemColumnIndex: Int?,
    val collectionItemSelected: Boolean?,
)

private fun inspectNode(view: View): NodeSnapshot {
    val nodeInfo = view.createAccessibilityNodeInfo()
    try {
        val compat = AccessibilityNodeInfoCompat.wrap(nodeInfo)
        return NodeSnapshot(
            className = compat.className?.toString(),
            roleDescription = compat.roleDescription?.toString(),
            isCheckable = compat.isCheckable,
            isChecked = compat.isChecked,
            isSelected = compat.isSelected,
            isClickable = compat.isClickable,
            isEnabled = compat.isEnabled,
            stateDescription = ViewCompat.getStateDescription(view)?.toString() ?: compat.stateDescription?.toString(),
            contentDescription = view.contentDescription?.toString(),
            collectionRowCount = compat.collectionInfo?.rowCount,
            collectionColumnCount = compat.collectionInfo?.columnCount,
            collectionSelectionMode = compat.collectionInfo?.selectionMode,
            collectionItemRowIndex = compat.collectionItemInfo?.rowIndex,
            collectionItemColumnIndex = compat.collectionItemInfo?.columnIndex,
            collectionItemSelected = compat.collectionItemInfo?.isSelected,
        )
    } finally {
        @Suppress("DEPRECATION")
        nodeInfo.recycle()
    }
}

@RunWith(RobolectricTestRunner::class)
class AccessibilitySemanticsTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        PasscodeManager.disablePasscode(context)
    }

    private fun isBoldText(view: TextView): Boolean = (view.typeface?.style?.and(Typeface.BOLD) ?: 0) != 0 || view.paint.isFakeBoldText

    @Test
    fun applyToggle_setsCheckBoxAndSwitchSemanticsAndReusesDelegate() {
        val button = Button(context)
        AccessibilitySemantics.applyToggle(
            view = button,
            checked = true,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = "Photos & Images",
        )
        val firstDelegate = ViewCompat.getAccessibilityDelegate(button)
        assertNotNull(firstDelegate)

        val checkedNode = inspectNode(button)
        assertEquals(CheckBox::class.java.name, checkedNode.className)
        assertTrue(checkedNode.isCheckable)
        assertTrue(checkedNode.isChecked)
        assertEquals("Checked", checkedNode.stateDescription)
        assertEquals("Photos & Images", checkedNode.contentDescription)

        AccessibilitySemantics.applyToggle(
            view = button,
            checked = false,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = "Auto Failover",
        )
        assertSame(
            "Re-applying semantics must reuse the existing delegate",
            firstDelegate,
            ViewCompat.getAccessibilityDelegate(button),
        )

        val switchNode = inspectNode(button)
        assertEquals(Switch::class.java.name, switchNode.className)
        assertTrue(switchNode.isCheckable)
        assertFalse(switchNode.isChecked)
        assertEquals("Off", switchNode.stateDescription)
        assertEquals("Auto Failover", switchNode.contentDescription)

        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_CLICKED)
        try {
            button.onInitializeAccessibilityEvent(event)
            assertEquals(Switch::class.java.name, event.className.toString())
            assertFalse(event.isChecked)
        } finally {
            @Suppress("DEPRECATION")
            event.recycle()
        }
    }

    @Test
    fun applyToggle_sendsStateChangeNotificationWhenStateChanges() {
        val accessibilityManager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(accessibilityManager).setEnabled(true)

        val button = Button(context)
        AccessibilitySemantics.applyToggle(
            view = button,
            checked = false,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = "Sync Contacts",
        )
        assertEquals("Off", ViewCompat.getStateDescription(button)?.toString())

        AccessibilitySemantics.applyToggle(
            view = button,
            checked = true,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = "Sync Contacts",
        )
        assertEquals("On", ViewCompat.getStateDescription(button)?.toString())
        assertTrue(inspectNode(button).isChecked)
    }

    @Test
    fun applyTabSelection_setsSelectedAndTogglesBoldTypeface() {
        val tab = TextView(context).apply { text = "Unread" }

        AccessibilitySemantics.applyTabSelection(tab, selected = true)
        assertTrue(tab.isSelected)
        assertTrue("Selected tab must use bold typeface", isBoldText(tab))

        AccessibilitySemantics.applyTabSelection(tab, selected = false)
        assertFalse(tab.isSelected)
        assertFalse("Unselected tab must use normal typeface", isBoldText(tab))

        // Null target must be a safe no-op
        AccessibilitySemantics.applyTabSelection(null, selected = true)
    }

    @Test
    fun applyRadioOption_setsRadioButtonRoleCheckedSelectedAndStateDescription() {
        val button = Button(context).apply { text = "SOCKS5" }

        AccessibilitySemantics.applyRadioOption(button, selected = true)
        val selectedNode = inspectNode(button)
        assertEquals(RadioButton::class.java.name, selectedNode.className)
        assertTrue(selectedNode.isCheckable)
        assertTrue(selectedNode.isChecked)
        assertTrue(selectedNode.isSelected)
        assertTrue(button.isSelected)
        assertTrue("Selected radio option must use bold typeface", isBoldText(button))
        assertNotNull("Selected radio option must attach start checkmark drawable", button.compoundDrawablesRelative[0])
        assertEquals(
            "Selected radio option must use 4dp compound drawable padding",
            (4 * button.resources.displayMetrics.density).toInt(),
            button.compoundDrawablePadding,
        )
        assertEquals("Selected", selectedNode.stateDescription)
        assertNull("Checkmark drawable must not alter contentDescription", selectedNode.contentDescription)

        AccessibilitySemantics.applyRadioOption(button, selected = false)
        val unselectedNode = inspectNode(button)
        assertEquals(RadioButton::class.java.name, unselectedNode.className)
        assertTrue(unselectedNode.isCheckable)
        assertFalse(unselectedNode.isChecked)
        assertFalse(unselectedNode.isSelected)
        assertFalse(button.isSelected)
        assertFalse("Unselected radio option must use normal typeface", isBoldText(button))
        assertNull("Unselected radio option must clear start checkmark drawable", button.compoundDrawablesRelative[0])
        assertEquals("Not selected", unselectedNode.stateDescription)
        assertNull("Clearing checkmark drawable must not alter contentDescription", unselectedNode.contentDescription)
    }

    @Test
    fun applyButtonRole_setsButtonClassNameAndClearsPriorToggleState() {
        val textView = TextView(context).apply { text = "Audio" }
        AccessibilitySemantics.applyToggle(textView, checked = true, role = AccessibilitySemantics.ToggleRole.SWITCH)
        assertTrue(inspectNode(textView).isCheckable)

        AccessibilitySemantics.applyButtonRole(textView, label = "Audio Output")
        val node = inspectNode(textView)
        assertEquals(Button::class.java.name, node.className)
        assertFalse(node.isCheckable)
        assertFalse(node.isChecked)
        assertNull(node.stateDescription)
        assertEquals("Audio Output", node.contentDescription)
    }

    @Test
    fun applyTabContainer_setsTabWidgetClassNameCollectionInfoAndReusesDelegate() {
        val container = LinearLayout(context)
        AccessibilitySemantics.applyTabContainer(container, tabCount = 3)
        val firstDelegate = ViewCompat.getAccessibilityDelegate(container)
        assertNotNull(firstDelegate)

        val initialNode = inspectNode(container)
        assertEquals(AccessibilitySemantics.TAB_WIDGET_CLASS_NAME, initialNode.className)
        assertEquals(1, initialNode.collectionRowCount)
        assertEquals(3, initialNode.collectionColumnCount)
        assertEquals(
            AccessibilityNodeInfoCompat.CollectionInfoCompat.SELECTION_MODE_SINGLE,
            initialNode.collectionSelectionMode,
        )

        AccessibilitySemantics.applyTabContainer(container, tabCount = 8)
        assertSame(
            "Re-applying tab container semantics must reuse the existing delegate",
            firstDelegate,
            ViewCompat.getAccessibilityDelegate(container),
        )
        assertEquals(8, inspectNode(container).collectionColumnCount)
    }

    @Test
    fun applyTabRole_setsTabRoleDescriptionSelectionPositionAndReusesDelegate() {
        val tab = TextView(context).apply { text = "Unread" }
        AccessibilitySemantics.applyTabRole(
            view = tab,
            selected = true,
            index = 1,
            label = "Unread, 2 unread chats",
        )
        val firstDelegate = ViewCompat.getAccessibilityDelegate(tab)
        assertNotNull(firstDelegate)

        val selectedNode = inspectNode(tab)
        assertEquals(Button::class.java.name, selectedNode.className)
        assertEquals("Tab", selectedNode.roleDescription)
        assertTrue(selectedNode.isSelected)
        assertTrue(tab.isSelected)
        assertEquals("Selected", selectedNode.stateDescription)
        assertEquals("Unread, 2 unread chats", selectedNode.contentDescription)
        assertEquals(0, selectedNode.collectionItemRowIndex)
        assertEquals(1, selectedNode.collectionItemColumnIndex)
        assertEquals(true, selectedNode.collectionItemSelected)

        AccessibilitySemantics.applyTabRole(
            view = tab,
            selected = false,
            index = 1,
        )
        assertSame(
            "Re-applying tab role semantics must reuse the existing delegate",
            firstDelegate,
            ViewCompat.getAccessibilityDelegate(tab),
        )
        val unselectedNode = inspectNode(tab)
        assertEquals("Tab", unselectedNode.roleDescription)
        assertFalse(unselectedNode.isSelected)
        assertFalse(tab.isSelected)
        assertEquals("Not selected", unselectedNode.stateDescription)
        assertEquals(false, unselectedNode.collectionItemSelected)
        assertEquals("Unread, 2 unread chats", unselectedNode.contentDescription)
    }

    @Test
    fun applyFilterChipRole_setsButtonRoleActiveStateAndReusesDelegate() {
        val chip = TextView(context).apply { text = "Type: Photos" }
        AccessibilitySemantics.applyFilterChipRole(
            view = chip,
            active = true,
            label = "Attachment filter: Photos",
        )
        val firstDelegate = ViewCompat.getAccessibilityDelegate(chip)
        assertNotNull(firstDelegate)

        val activeNode = inspectNode(chip)
        assertEquals(Button::class.java.name, activeNode.className)
        assertTrue(activeNode.isSelected)
        assertTrue(chip.isSelected)
        assertFalse(activeNode.isCheckable)
        assertEquals("Active", activeNode.stateDescription)
        assertEquals("Attachment filter: Photos", activeNode.contentDescription)

        AccessibilitySemantics.applyFilterChipRole(
            view = chip,
            active = false,
            label = "Attachment filter: All",
        )
        assertSame(
            "Re-applying filter chip semantics must reuse the existing delegate",
            firstDelegate,
            ViewCompat.getAccessibilityDelegate(chip),
        )
        val inactiveNode = inspectNode(chip)
        assertEquals(Button::class.java.name, inactiveNode.className)
        assertFalse(inactiveNode.isSelected)
        assertFalse(chip.isSelected)
        assertEquals("Inactive", inactiveNode.stateDescription)
        assertEquals("Attachment filter: All", inactiveNode.contentDescription)
    }

    @Test
    fun softkeyManager_exposesButtonRoleForActiveSlotsAndDisablesBlankSlots() {
        val bar = LayoutInflater.from(context).inflate(R.layout.layout_softkeys, null)
        val tvLeft = bar.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = bar.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = bar.findViewById<TextView>(R.id.tv_softkey_right)

        val manager = SoftkeyManager(bar, tvLeft, tvCenter, tvRight)
        manager.update(
            left = "",
            center = "Select",
            right = "Back",
            onLeft = null,
            onCenter = {},
            onRight = {},
        )

        assertFalse("Softkeys must keep focusable=false", tvLeft.isFocusable)
        assertFalse("Softkeys must keep focusable=false", tvCenter.isFocusable)
        assertFalse("Softkeys must keep focusable=false", tvRight.isFocusable)

        // Blank left slot
        assertFalse(tvLeft.isClickable)
        assertFalse(tvLeft.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, tvLeft.importantForAccessibility)
        assertEquals(Button::class.java.name, inspectNode(tvLeft).className)

        // Active center and right slots
        val centerNode = inspectNode(tvCenter)
        assertEquals(Button::class.java.name, centerNode.className)
        assertTrue(tvCenter.isClickable)
        assertTrue(tvCenter.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, tvCenter.importantForAccessibility)

        val rightNode = inspectNode(tvRight)
        assertEquals(Button::class.java.name, rightNode.className)
        assertTrue(tvRight.isClickable)
        assertTrue(tvRight.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, tvRight.importantForAccessibility)

        // Non-blank label without callback is inactive
        manager.update(left = "Disabled", center = "", right = "", onLeft = null, onCenter = null, onRight = null)
        assertFalse(tvLeft.isClickable)
        assertFalse(tvLeft.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, tvLeft.importantForAccessibility)

        // Right override activates right slot; clearing restores inactive blank right slot
        manager.setRightOverride("Undo") {}
        assertTrue(tvRight.isClickable)
        assertTrue(tvRight.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, tvRight.importantForAccessibility)

        manager.clearRightOverride()
        assertFalse(tvRight.isClickable)
        assertFalse(tvRight.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, tvRight.importantForAccessibility)
    }

    @Test
    fun chatNotificationSettingsDialog_exposesRadioOptionsAndSoundSwitch() {
        val mockTm = mock(TelegramManager::class.java)
        `when`(mockTm.isChatMuted(1L)).thenReturn(false)
        `when`(mockTm.isChatSoundMuted(1L)).thenReturn(false)

        val dialog = ChatNotificationSettingsDialog(context, mockTm, 1L, "Alice")
        dialog.show()

        val btnUnmute = dialog.findViewById<Button>(R.id.btn_mute_preset_unmute)
        val btn1h = dialog.findViewById<Button>(R.id.btn_mute_preset_1h)
        val btnMinutes = dialog.findViewById<Button>(R.id.btn_unit_minutes)
        val btnHours = dialog.findViewById<Button>(R.id.btn_unit_hours)
        val btnSound = dialog.findViewById<Button>(R.id.btn_toggle_sound_mute)

        val unmuteInitial = inspectNode(btnUnmute)
        assertEquals(RadioButton::class.java.name, unmuteInitial.className)
        assertTrue(unmuteInitial.isCheckable)
        assertTrue(unmuteInitial.isChecked)
        assertTrue(unmuteInitial.isSelected)
        assertEquals("Selected", unmuteInitial.stateDescription)
        assertTrue(isBoldText(btnUnmute))
        assertNotNull(btnUnmute.compoundDrawablesRelative[0])

        assertFalse(inspectNode(btn1h).isChecked)
        assertFalse(isBoldText(btn1h))
        assertNull(btn1h.compoundDrawablesRelative[0])
        btn1h.performClick()
        assertFalse(inspectNode(btnUnmute).isChecked)
        assertFalse(isBoldText(btnUnmute))
        assertNull(btnUnmute.compoundDrawablesRelative[0])
        assertTrue(inspectNode(btn1h).isChecked)
        assertTrue(isBoldText(btn1h))
        assertNotNull(btn1h.compoundDrawablesRelative[0])
        assertEquals("Selected", inspectNode(btn1h).stateDescription)

        assertTrue(inspectNode(btnMinutes).isChecked)
        assertEquals(RadioButton::class.java.name, inspectNode(btnHours).className)
        btnHours.performClick()
        assertFalse(inspectNode(btnMinutes).isChecked)
        assertTrue(inspectNode(btnHours).isChecked)

        val soundInitial = inspectNode(btnSound)
        assertEquals(Switch::class.java.name, soundInitial.className)
        assertTrue(soundInitial.isCheckable)
        assertTrue(soundInitial.isChecked)
        assertEquals("On", soundInitial.stateDescription)

        btnSound.performClick()
        val soundMuted = inspectNode(btnSound)
        assertFalse(soundMuted.isChecked)
        assertEquals("Muted", soundMuted.stateDescription)
        dialog.dismiss()
    }

    @Test
    fun proxySettingsDialog_exposesProtocolRadioButtonsAndFailoverSwitch() {
        val mockTm = mock(TelegramManager::class.java)
        `when`(mockTm.getProxies()).thenReturn(emptyList())
        ProxyStorage.setAutoProxyFailoverEnabled(context, true)

        val dialog = ProxySettingsDialog(context, mockTm)
        dialog.show()

        val btnSocks5 = dialog.findViewById<Button>(R.id.btn_proxy_type_socks5)
        val btnMtproto = dialog.findViewById<Button>(R.id.btn_proxy_type_mtproto)
        val btnFailover = dialog.findViewById<Button>(R.id.btn_auto_failover_toggle)

        assertEquals(RadioButton::class.java.name, inspectNode(btnSocks5).className)
        assertTrue(inspectNode(btnSocks5).isChecked)
        assertTrue(isBoldText(btnSocks5))
        assertNotNull(btnSocks5.compoundDrawablesRelative[0])
        assertFalse(inspectNode(btnMtproto).isChecked)
        assertFalse(isBoldText(btnMtproto))
        assertNull(btnMtproto.compoundDrawablesRelative[0])

        btnMtproto.performClick()
        assertFalse(inspectNode(btnSocks5).isChecked)
        assertFalse(isBoldText(btnSocks5))
        assertNull(btnSocks5.compoundDrawablesRelative[0])
        assertTrue(inspectNode(btnMtproto).isChecked)
        assertTrue(btnMtproto.isSelected)
        assertTrue(isBoldText(btnMtproto))
        assertNotNull(btnMtproto.compoundDrawablesRelative[0])

        val failoverInitial = inspectNode(btnFailover)
        assertEquals(Switch::class.java.name, failoverInitial.className)
        assertTrue(failoverInitial.isCheckable)
        assertTrue(failoverInitial.isChecked)
        assertEquals("Auto Failover", failoverInitial.contentDescription)

        btnFailover.performClick()
        assertFalse(inspectNode(btnFailover).isChecked)
        assertEquals("Disabled", inspectNode(btnFailover).stateDescription)
        dialog.dismiss()
    }

    @Test
    fun chatExportDialog_exposesCheckboxesWithCleanContentDescriptions() {
        val dialog = ChatExportDialog(context, 42L, "Team") {}
        dialog.show()

        val btnText = dialog.findViewById<Button>(R.id.btn_toggle_text)
        val btnPhotos = dialog.findViewById<Button>(R.id.btn_toggle_photos)

        assertTrue(btnText.text.toString().contains("☑"))
        val textNode = inspectNode(btnText)
        assertEquals(CheckBox::class.java.name, textNode.className)
        assertTrue(textNode.isCheckable)
        assertTrue(textNode.isChecked)
        assertEquals("Text Messages (HTML, TXT)", textNode.contentDescription)
        assertFalse(textNode.contentDescription.orEmpty().contains("☑"))

        btnText.performClick()
        assertTrue(btnText.text.toString().contains("☐"))
        val toggledNode = inspectNode(btnText)
        assertFalse(toggledNode.isChecked)
        assertEquals("Not checked", toggledNode.stateDescription)
        assertFalse(toggledNode.contentDescription.orEmpty().contains("☐"))

        assertEquals(CheckBox::class.java.name, inspectNode(btnPhotos).className)
        assertEquals("Photos & Images", inspectNode(btnPhotos).contentDescription)
        dialog.dismiss()
    }

    @Test
    fun chatFoldersDialog_exposesFolderRuleCheckboxesWithCleanLabels() {
        val mockTm = mock(TelegramManager::class.java)
        `when`(mockTm.chatFolders).thenReturn(MutableStateFlow(emptyList<ChatFolderModel>()))
        `when`(mockTm.chats).thenReturn(MutableStateFlow(emptyList<ChatModel>()))

        val dialog = ChatFoldersDialog(context, mockTm, startInCreateMode = true)
        dialog.show()

        val ruleIds =
            listOf(
                R.id.btn_rule_contacts,
                R.id.btn_rule_non_contacts,
                R.id.btn_rule_groups,
                R.id.btn_rule_channels,
                R.id.btn_rule_bots,
                R.id.btn_rule_exclude_muted,
                R.id.btn_rule_exclude_read,
                R.id.btn_rule_exclude_archived,
            )
        ruleIds.forEach { id ->
            val btn = dialog.findViewById<Button>(id)
            val node = inspectNode(btn)
            assertEquals(CheckBox::class.java.name, node.className)
            assertTrue(node.isCheckable)
            assertFalse(node.isChecked)
            assertFalse(node.contentDescription.orEmpty().contains("☐"))
            assertFalse(node.contentDescription.orEmpty().contains("☑"))
        }

        val btnContacts = dialog.findViewById<Button>(R.id.btn_rule_contacts)
        btnContacts.performClick()
        assertTrue(inspectNode(btnContacts).isChecked)
        assertEquals("Contacts", inspectNode(btnContacts).contentDescription)
        dialog.dismiss()
    }

    @Test
    fun checklistDialog_exposesPermissionCheckboxesOnInitAndToggle() {
        val dialog = ChecklistDialog(context) { _, _, _, _ -> }
        dialog.show()

        val btnMark = dialog.findViewById<Button>(R.id.btn_checklist_others_mark_toggle)
        val btnAdd = dialog.findViewById<Button>(R.id.btn_checklist_others_add_toggle)

        assertEquals(CheckBox::class.java.name, inspectNode(btnMark).className)
        assertTrue(inspectNode(btnMark).isChecked)
        assertEquals("Others Can Mark Done", inspectNode(btnMark).contentDescription)

        assertEquals(CheckBox::class.java.name, inspectNode(btnAdd).className)
        assertTrue(inspectNode(btnAdd).isChecked)
        assertEquals("Others Can Add Tasks", inspectNode(btnAdd).contentDescription)

        btnMark.performClick()
        assertFalse(inspectNode(btnMark).isChecked)
        assertTrue(btnMark.text.toString().contains("OFF"))
        dialog.dismiss()
    }

    @Test
    fun pollDialog_exposesToggleSemanticsForAnonymousModeAndMultipleAnswers() {
        val dialog = PollDialog(context) { _, _, _, _, _, _, _, _ -> }
        dialog.show()

        val btnAnon = dialog.findViewById<Button>(R.id.btn_poll_anonymous_toggle)
        val btnMode = dialog.findViewById<Button>(R.id.btn_poll_mode_toggle)
        val btnMulti = dialog.findViewById<Button>(R.id.btn_poll_multiple_answers_toggle)

        assertEquals(CheckBox::class.java.name, inspectNode(btnAnon).className)
        assertTrue(inspectNode(btnAnon).isChecked)
        assertEquals("Anonymous Voting", inspectNode(btnAnon).contentDescription)

        assertEquals(Switch::class.java.name, inspectNode(btnMode).className)
        assertFalse(inspectNode(btnMode).isChecked)
        assertEquals("Regular Survey", inspectNode(btnMode).stateDescription)

        assertEquals(CheckBox::class.java.name, inspectNode(btnMulti).className)
        assertFalse(inspectNode(btnMulti).isChecked)
        assertEquals("Multiple Answers", inspectNode(btnMulti).contentDescription)

        btnAnon.performClick()
        assertFalse(inspectNode(btnAnon).isChecked)

        btnMode.performClick()
        assertTrue(inspectNode(btnMode).isChecked)
        assertEquals("Trivia Quiz", inspectNode(btnMode).stateDescription)

        btnMulti.performClick()
        assertTrue(inspectNode(btnMulti).isChecked)
        dialog.dismiss()
    }

    @Test
    fun inCallScreen_exposesMuteSwitchAndAdaptiveSpeakerRole() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            val twoRouteCall =
                ActiveCall(
                    callId = 10,
                    userId = 20L,
                    userName = "Bob",
                    isOutgoing = true,
                    state = CallState.READY,
                    isMuted = false,
                    isSpeakerOn = false,
                    audioRoute = CallAudioRoute.EARPIECE,
                    availableAudioRoutes = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
                )
            val inCallScreen = getInCallScreen(activity)
            inCallScreen.renderInCallScreen(twoRouteCall)
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

            val btnMute = activity.findViewById<Button>(R.id.btn_call_mute)
            val btnSpeaker = activity.findViewById<Button>(R.id.btn_call_speaker)

            assertEquals(Switch::class.java.name, inspectNode(btnMute).className)
            assertFalse(inspectNode(btnMute).isChecked)
            assertEquals("Unmuted", inspectNode(btnMute).stateDescription)

            assertEquals(Switch::class.java.name, inspectNode(btnSpeaker).className)
            assertTrue(inspectNode(btnSpeaker).isCheckable)
            assertFalse(inspectNode(btnSpeaker).isChecked)

            val pickerCall =
                twoRouteCall.copy(
                    isMuted = true,
                    availableAudioRoutes =
                        listOf(
                            CallAudioRoute.EARPIECE,
                            CallAudioRoute.SPEAKER,
                            CallAudioRoute(
                                id = "bt_1",
                                type = CallAudioRouteType.BLUETOOTH,
                                label = "Headset",
                            ),
                        ),
                )
            inCallScreen.updateInCallUI(pickerCall)
            assertTrue(inspectNode(btnMute).isChecked)
            assertEquals("Muted", inspectNode(btnMute).stateDescription)

            val speakerPickerNode = inspectNode(btnSpeaker)
            assertEquals(Button::class.java.name, speakerPickerNode.className)
            assertFalse(speakerPickerNode.isCheckable)
            assertNull(speakerPickerNode.stateDescription)
        } finally {
            controller.pause().stop().destroy()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
    }

    @Test
    fun settingsRenderFlow_exposesSwitchSemanticsForSettingsToggles() {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        val activity = controller.get()
        try {
            activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
            activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0, 0))
            activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0, 0))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Screen.SETTINGS, activity.currentScreen)

            activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2, 0))
            activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2, 0))
            shadowOf(Looper.getMainLooper()).idle()

            val btnBgPush = activity.findViewById<Button>(R.id.btn_toggle_bg_notifications)
            val btnSyncContacts = activity.findViewById<Button>(R.id.btn_sync_contacts)

            val initialBg = activity.telegramManager.backgroundPushEnabled
            assertEquals(Switch::class.java.name, inspectNode(btnBgPush).className)
            assertTrue(inspectNode(btnBgPush).isCheckable)
            assertEquals(initialBg, inspectNode(btnBgPush).isChecked)

            btnBgPush.performClick()
            assertEquals(!initialBg, inspectNode(btnBgPush).isChecked)

            val initialSync = activity.telegramManager.syncContactsEnabled
            assertEquals(Switch::class.java.name, inspectNode(btnSyncContacts).className)
            assertTrue(inspectNode(btnSyncContacts).isCheckable)
            assertEquals(initialSync, inspectNode(btnSyncContacts).isChecked)
        } finally {
            controller.pause().stop().destroy()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
    }

    private fun getInCallScreen(activity: MainActivity): InCallScreen {
        val field = MainActivity::class.java.getDeclaredField("inCallScreen\$delegate")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val lazy = field.get(activity) as Lazy<InCallScreen>
        return lazy.value
    }
}

@RunWith(RobolectricTestRunner::class)
class AccessibilitySemanticsNavigationTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        PasscodeManager.disablePasscode(context)
    }

    @Test
    fun chatListTabs_exposeTabWidgetAndTabRolesForStaticAndDynamicFolderTabs() {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        val activity = controller.get()
        try {
            activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Screen.CHAT_LIST, activity.currentScreen)

            val layoutTabs = activity.findViewById<LinearLayout>(R.id.layout_tabs)
            val tabAll = activity.findViewById<TextView>(R.id.tab_all)
            val tabUnread = activity.findViewById<TextView>(R.id.tab_unread)
            val tabFolders = activity.findViewById<TextView>(R.id.tab_folders)
            val tabArchived = activity.findViewById<TextView>(R.id.tab_archived)

            val containerNode = inspectNode(layoutTabs)
            assertEquals(AccessibilitySemantics.TAB_WIDGET_CLASS_NAME, containerNode.className)
            assertEquals(8, containerNode.collectionColumnCount)

            val allNode = inspectNode(tabAll)
            assertEquals(Button::class.java.name, allNode.className)
            assertEquals("Tab", allNode.roleDescription)
            assertTrue(allNode.isSelected)
            assertEquals("Selected", allNode.stateDescription)
            assertEquals(0, allNode.collectionItemColumnIndex)

            val unreadNode = inspectNode(tabUnread)
            assertEquals("Tab", unreadNode.roleDescription)
            assertFalse(unreadNode.isSelected)
            assertEquals("Not selected", unreadNode.stateDescription)
            assertEquals(1, unreadNode.collectionItemColumnIndex)

            val foldersNode = inspectNode(tabFolders)
            assertEquals("Tab", foldersNode.roleDescription)
            assertEquals("Folders", foldersNode.contentDescription)
            assertFalse(foldersNode.contentDescription.orEmpty().contains("📁"))

            val archivedNode = inspectNode(tabArchived)
            assertEquals("Tab", archivedNode.roleDescription)
            assertEquals("Archive", archivedNode.contentDescription)
            assertFalse(archivedNode.contentDescription.orEmpty().contains("📦"))

            val allDelegate = ViewCompat.getAccessibilityDelegate(tabAll)
            tabArchived.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertSame(allDelegate, ViewCompat.getAccessibilityDelegate(tabAll))
            assertFalse(inspectNode(tabAll).isSelected)
            assertEquals("Not selected", inspectNode(tabAll).stateDescription)
            assertTrue(inspectNode(tabArchived).isSelected)
            assertEquals("Selected", inspectNode(tabArchived).stateDescription)

            val chatFolderTabs = getChatFolderTabs(activity)
            val rootView = activity.findViewById<View>(android.R.id.content)
            chatFolderTabs.renderChatFolderTabs(
                rootView = rootView,
                folders =
                    listOf(
                        ChatFolderModel(id = 101, title = "Work"),
                        ChatFolderModel(id = 102, title = "News"),
                    ),
            )

            assertEquals(View.GONE, tabFolders.visibility)
            assertEquals(9, inspectNode(layoutTabs).collectionColumnCount)
            val dynamicTabs =
                (0 until layoutTabs.childCount)
                    .map { layoutTabs.getChildAt(it) }
                    .filter { it.tag == ChatFolderTabs.DYNAMIC_FOLDER_TAB_TAG }
            assertEquals(2, dynamicTabs.size)
            val workNode = inspectNode(dynamicTabs[0])
            assertEquals(Button::class.java.name, workNode.className)
            assertEquals("Tab", workNode.roleDescription)
            assertEquals("Work folder", workNode.contentDescription)
            assertEquals(6, workNode.collectionItemColumnIndex)
            assertEquals(7, inspectNode(dynamicTabs[1]).collectionItemColumnIndex)
            assertEquals(8, inspectNode(tabArchived).collectionItemColumnIndex)
        } finally {
            controller.pause().stop().destroy()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
    }

    @Test
    fun searchDialog_exposesTabFilterChipErrorAndRecentQuerySemantics() {
        val mockTm = mock(TelegramManager::class.java)
        val dialog =
            SearchDialog(
                context = context,
                telegramManager = mockTm,
                onChatSelected = {},
                onMessageSelected = { _, _ -> },
            )
        dialog.show()
        try {
            val layoutTabs = dialog.findViewById<View>(R.id.layout_search_tabs)
            val tabChats = dialog.findViewById<TextView>(R.id.tab_search_chats)
            val tabContacts = dialog.findViewById<TextView>(R.id.tab_search_contacts)
            val tabMessages = dialog.findViewById<TextView>(R.id.tab_search_messages)
            val btnType = dialog.findViewById<TextView>(R.id.btn_search_filter_type)
            val btnDate = dialog.findViewById<TextView>(R.id.btn_search_filter_date)
            val btnSender = dialog.findViewById<TextView>(R.id.btn_search_filter_sender)
            val btnRetry = dialog.findViewById<TextView>(R.id.btn_search_retry)
            val bannerPartial = dialog.findViewById<TextView>(R.id.banner_search_partial_error)
            val recentsRow = dialog.findViewById<LinearLayout>(R.id.layout_search_recent_query_chips)

            assertEquals(AccessibilitySemantics.TAB_WIDGET_CLASS_NAME, inspectNode(layoutTabs).className)
            assertEquals(3, inspectNode(layoutTabs).collectionColumnCount)

            assertEquals("Tab", inspectNode(tabChats).roleDescription)
            assertTrue(inspectNode(tabChats).isSelected)
            assertEquals("Selected", inspectNode(tabChats).stateDescription)
            assertEquals(0, inspectNode(tabChats).collectionItemColumnIndex)

            assertEquals("Tab", inspectNode(tabContacts).roleDescription)
            assertFalse(inspectNode(tabContacts).isSelected)
            assertEquals(1, inspectNode(tabContacts).collectionItemColumnIndex)

            assertEquals("Tab", inspectNode(tabMessages).roleDescription)
            assertFalse(inspectNode(tabMessages).isSelected)
            assertEquals(2, inspectNode(tabMessages).collectionItemColumnIndex)

            dialog.selectTab(SearchDialog.SearchTab.MESSAGES)
            assertFalse(inspectNode(tabChats).isSelected)
            assertTrue(inspectNode(tabMessages).isSelected)
            assertEquals("Selected", inspectNode(tabMessages).stateDescription)

            assertEquals(Button::class.java.name, inspectNode(btnType).className)
            assertEquals("Inactive", inspectNode(btnType).stateDescription)
            assertEquals("Inactive", inspectNode(btnDate).stateDescription)
            assertEquals("Inactive", inspectNode(btnSender).stateDescription)

            dialog.setAttachmentFilter(SearchFilterPolicy.AttachmentFilter.MEDIA)
            dialog.setDateBounds(SearchFilterPolicy.DateBounds(minDateSec = 1_700_000_000))
            dialog.setSenderFilter(userId = 7L, displayName = "Alice")

            assertTrue(inspectNode(btnType).isSelected)
            assertEquals("Active", inspectNode(btnType).stateDescription)
            assertTrue(inspectNode(btnDate).isSelected)
            assertEquals("Active", inspectNode(btnDate).stateDescription)
            assertTrue(inspectNode(btnSender).isSelected)
            assertEquals("Active", inspectNode(btnSender).stateDescription)

            assertEquals(Button::class.java.name, inspectNode(btnRetry).className)
            assertEquals(Button::class.java.name, inspectNode(bannerPartial).className)

            assertTrue(dialog.recentsHelper.renderQueries(listOf("invoice", "design")))
            assertEquals(2, recentsRow.childCount)
            val firstChipNode = inspectNode(recentsRow.getChildAt(0))
            assertEquals(Button::class.java.name, firstChipNode.className)
            assertEquals("Recent search: invoice", firstChipNode.contentDescription)
            assertFalse(firstChipNode.contentDescription.orEmpty().contains("🕒"))
        } finally {
            dialog.dismiss()
        }
    }

    @Test
    fun callsScreen_exposesTabContainerAndTabRolesForAllAndMissedTabs() {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        val activity = controller.get()
        try {
            activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
            shadowOf(Looper.getMainLooper()).idle()

            getCallsScreen(activity).renderCallsScreen(onlyMissed = false)
            shadowOf(Looper.getMainLooper()).idle()

            val layoutTabs = activity.findViewById<View>(R.id.layout_calls_tabs)
            val tabAll = activity.findViewById<TextView>(R.id.tab_calls_all)
            val tabMissed = activity.findViewById<TextView>(R.id.tab_calls_missed)

            assertEquals(AccessibilitySemantics.TAB_WIDGET_CLASS_NAME, inspectNode(layoutTabs).className)
            assertEquals(2, inspectNode(layoutTabs).collectionColumnCount)

            val allNode = inspectNode(tabAll)
            assertEquals(Button::class.java.name, allNode.className)
            assertEquals("Tab", allNode.roleDescription)
            assertTrue(allNode.isSelected)
            assertEquals("Selected", allNode.stateDescription)
            assertEquals(0, allNode.collectionItemColumnIndex)

            val missedNode = inspectNode(tabMissed)
            assertEquals(Button::class.java.name, missedNode.className)
            assertEquals("Tab", missedNode.roleDescription)
            assertFalse(missedNode.isSelected)
            assertEquals("Not selected", missedNode.stateDescription)
            assertEquals(1, missedNode.collectionItemColumnIndex)

            tabMissed.performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(inspectNode(tabAll).isSelected)
            assertEquals("Not selected", inspectNode(tabAll).stateDescription)
            assertTrue(inspectNode(tabMissed).isSelected)
            assertEquals("Selected", inspectNode(tabMissed).stateDescription)
        } finally {
            controller.pause().stop().destroy()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
    }

    @Test
    fun settingsHub_exposesButtonRoleForProfileCardAndAllSevenCategoryRows() {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        val activity = controller.get()
        try {
            activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
            activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0, 0))
            activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0, 0))
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(Screen.SETTINGS, activity.currentScreen)

            val profileCard = activity.findViewById<View>(R.id.layout_settings_profile_card)
            assertEquals(Button::class.java.name, inspectNode(profileCard).className)

            SettingsCategory.values().forEach { category ->
                val row = activity.findViewById<View>(category.hubRowId)
                assertNotNull("Expected hub row for ${category.name}", row)
                assertEquals(
                    "Settings Hub row ${category.name} must expose Button role",
                    Button::class.java.name,
                    inspectNode(row).className,
                )
            }
        } finally {
            controller.pause().stop().destroy()
            ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        }
    }

    private fun getCallsScreen(activity: MainActivity): CallsScreen {
        val field = MainActivity::class.java.getDeclaredField("callsScreen\$delegate")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val lazy = field.get(activity) as Lazy<CallsScreen>
        return lazy.value
    }

    private fun getChatFolderTabs(activity: MainActivity): ChatFolderTabs {
        val field = MainActivity::class.java.getDeclaredField("chatFolderTabs\$delegate")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val lazy = field.get(activity) as Lazy<ChatFolderTabs>
        return lazy.value
    }
}
