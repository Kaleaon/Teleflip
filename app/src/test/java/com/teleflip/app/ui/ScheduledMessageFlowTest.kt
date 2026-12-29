package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ScheduleSendPolicy
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class ScheduledMessageFlowTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var mockClient: Client
    private lateinit var sendOptionsDialogs: SendOptionsDialogs
    private lateinit var featureMenus: TelegramFeatureMenus
    private val notifications = mutableListOf<Pair<String, Boolean>>()
    private val sentRequests = mutableListOf<TdApi.Function<*>>()
    private var scheduledMessagesResponse: Array<TdApi.Message> = emptyArray()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = TelegramManager(activity)
        telegramManager.setConnectionStateForTesting("Ready")
        mockClient = mock(Client::class.java)
        sentRequests.clear()
        notifications.clear()
        scheduledMessagesResponse = emptyArray()

        doAnswer { invocation ->
            val req = invocation.getArgument<TdApi.Function<*>>(0)
            val handler = invocation.getArgument<Client.ResultHandler?>(1)
            sentRequests.add(req)
            val response: TdApi.Object =
                when (req) {
                    is TdApi.GetChatScheduledMessages ->
                        TdApi.Messages(scheduledMessagesResponse.size, scheduledMessagesResponse)
                    is TdApi.EditMessageSchedulingState -> TdApi.Ok()
                    is TdApi.EditMessageText ->
                        TdApi.Message().apply {
                            id = req.messageId
                            chatId = req.chatId
                            schedulingState = TdApi.MessageSchedulingStateSendAtDate(1_800_000_000, 0)
                            val inputText = req.inputMessageContent as? TdApi.InputMessageText
                            content = TdApi.MessageText(inputText?.text ?: TdApi.FormattedText("", emptyArray()), null, null)
                        }
                    is TdApi.EditMessageCaption ->
                        TdApi.Message().apply {
                            id = req.messageId
                            chatId = req.chatId
                            schedulingState = TdApi.MessageSchedulingStateSendAtDate(1_800_000_000, 0)
                            content = TdApi.MessagePhoto().apply { caption = req.caption }
                        }
                    else -> TdApi.Ok()
                }
            handler?.onResult(response)
            null
        }.`when`(mockClient).send(any(), any())
        telegramManager.setTdClientForTesting(mockClient)

        val host =
            object : SendOptionsHost {
                override fun dispatchOutbound(
                    chat: ChatModel,
                    disableNotification: Boolean,
                    schedulingState: TdApi.MessageSchedulingState?,
                    disableLinkPreview: Boolean,
                    effectId: Long,
                ) = Unit

                override fun draftText(): String = "Unsent compose draft"

                override fun isEditing(): Boolean = false

                override fun clearDraft() = Unit

                override fun launchVideoPicker() = Unit
            }
        sendOptionsDialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, isError -> notifications.add(msg to isError) },
                commitInputEngines = {},
                host = host,
            )
        featureMenus =
            TelegramFeatureMenus(
                activity = activity,
                manager = telegramManager,
                notify = { msg, isError -> notifications.add(msg to isError) },
                openChat = {},
                openMessage = { _, _ -> },
                shareLocation = {},
                openBrowserUrl = {},
            )
    }

    @After
    fun tearDown() {
        telegramManager.setTdClientForTesting(null)
        ShadowDialog.reset()
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun directChat(id: Long = 100L): ChatModel =
        ChatModel(
            id = id,
            title = "Alice",
            lastMessage = "Original last message",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "A",
            isSecretChat = false,
        )

    private fun visibleMenuLabels(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { idx ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(idx))
            adapter.onBindViewHolder(holder, idx)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label)?.text?.toString().orEmpty()
        }
    }

    private fun clickMenuOption(
        dialog: OptionsMenuDialog,
        index: Int,
    ) {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(480, 640)
        rv.layout(0, 0, 480, 640)
        val adapter = rv.adapter!!
        val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
        adapter.onBindViewHolder(holder, index)
        holder.itemView.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun enterDateTimeRowOpensNumericDialogWithFutureDefaultAndLivePreview() {
        var selectedState: TdApi.MessageSchedulingState? = null
        sendOptionsDialogs.showScheduleTimePickerMenu(directChat()) { selectedState = it }
        shadowOf(Looper.getMainLooper()).idle()

        val pickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val labels = visibleMenuLabels(pickerDialog)
        val dateTimeIdx = labels.indexOf("Enter date & time...")
        assertTrue("Expected Enter date & time... row in schedule picker", dateTimeIdx >= 0)
        assertTrue("Expected Custom delay (minutes) row to remain", labels.contains("Custom delay (minutes)"))

        clickMenuOption(pickerDialog, dateTimeIdx)
        val dtDialog = ShadowDialog.getLatestDialog() as ScheduleDateTimeDialog
        assertTrue(dtDialog.isShowing)
        assertEquals(InputMode.NUMERIC, dtDialog.dateEngine?.currentMode)
        assertEquals(InputMode.NUMERIC, dtDialog.timeEngine?.currentMode)
        assertFalse(dtDialog.dateEngine?.isModeSwitchingEnabled ?: true)
        assertFalse(dtDialog.timeEngine?.isModeSwitchingEnabled ?: true)

        val previewText = dtDialog.findViewById<TextView>(R.id.tv_schedule_preview).text.toString()
        assertTrue("Preview should start with Scheduled:", previewText.startsWith("Scheduled:"))
        assertFalse("Default preview should be valid", previewText.contains("YYYY-MM-DD"))

        // Submitting the prefilled valid future default succeeds and closes dialog.
        dtDialog.findViewById<Button>(R.id.btn_schedule_ok).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dtDialog.isShowing)
        assertTrue(selectedState is TdApi.MessageSchedulingStateSendAtDate)
    }

    @Test
    fun invalidDateOrPastTimeShowsErrorAndKeepsDialogOpen() {
        val utc = TimeZone.getTimeZone("UTC")
        // 2026-12-10 17:30:00 UTC
        val fixedNowMillis = 1_796_923_800_000L
        val errors = mutableListOf<String>()
        var selectedState: TdApi.MessageSchedulingState? = null

        val dialog =
            ScheduleDateTimeDialog(
                context = activity,
                nowMillisProvider = { fixedNowMillis },
                timeZoneProvider = { utc },
                onError = { errors.add(it) },
                onScheduleSelected = { selectedState = it },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val livDate = dialog.findViewById<LabeledInputView>(R.id.liv_schedule_date)
        val livTime = dialog.findViewById<LabeledInputView>(R.id.liv_schedule_time)
        val btnOk = dialog.findViewById<Button>(R.id.btn_schedule_ok)

        // Invalid calendar date 20260230 keeps dialog open.
        livDate.text = "20260230"
        livTime.text = "0830"
        btnOk.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        assertEquals(1, errors.size)
        assertEquals(null, selectedState)

        // Past time keeps dialog open.
        livDate.text = "20261209"
        livTime.text = "0830"
        btnOk.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(dialog.isShowing)
        assertEquals(2, errors.size)
        assertEquals(null, selectedState)

        // Valid future date/time submits and closes.
        livDate.text = "20261222"
        livTime.text = "0830"
        btnOk.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertTrue(selectedState is TdApi.MessageSchedulingStateSendAtDate)
        val expected =
            (ScheduleSendPolicy.parseDateTime("20261222", "0830", fixedNowMillis, utc) as ScheduleSendPolicy.DateTimeParseResult.Valid).epochSec
        assertEquals(expected, (selectedState as TdApi.MessageSchedulingStateSendAtDate).sendDate)
    }

    @Test
    fun editableFormSoftkeysClearPrefilledInputAndAcceptKeypadDigits() {
        val utc = TimeZone.getTimeZone("UTC")
        // 2026-12-10 17:30:00 UTC
        val fixedNowMillis = 1_796_923_800_000L
        var selectedState: TdApi.MessageSchedulingState? = null
        val dialog =
            ScheduleDateTimeDialog(
                context = activity,
                nowMillisProvider = { fixedNowMillis },
                timeZoneProvider = { utc },
                onError = {},
                onScheduleSelected = { selectedState = it },
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val livDate = dialog.findViewById<LabeledInputView>(R.id.liv_schedule_date)
        val livTime = dialog.findViewById<LabeledInputView>(R.id.liv_schedule_time)
        val tvPreview = dialog.findViewById<TextView>(R.id.tv_schedule_preview)
        val tvHint = dialog.findViewById<TextView>(R.id.tv_schedule_hint)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertTrue(tvHint.text.toString().contains("LSK: Clear"))
        assertTrue(tvHint.text.toString().contains("RSK: Cancel"))
        assertFalse(tvHint.text.toString().contains("RSK: Back"))

        // Initial focus is on dateInput: Clear / Save / Cancel.
        assertTrue(livDate.editText.hasFocus())
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Save", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        // LSK clears pre-filled dateInput, keeps focus, updates preview, and allows typing new digits.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", livDate.text)
        assertTrue(livDate.editText.hasFocus())
        assertTrue("Clearing date should update preview immediately", tvPreview.text.toString().contains("YYYY-MM-DD"))

        listOf(
            KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_0,
            KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_6,
            KeyEvent.KEYCODE_1,
            KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_5,
        ).forEach { code ->
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("20261225", livDate.text)

        // Move focus to timeInput: Clear / Save / Cancel, clear and type new digits via keypad.
        livTime.editText.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(livTime.editText.hasFocus())
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Save", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", livTime.text)
        assertTrue(livTime.editText.hasFocus())
        assertEquals("20261225", livDate.text)

        listOf(
            KeyEvent.KEYCODE_0,
            KeyEvent.KEYCODE_9,
            KeyEvent.KEYCODE_4,
            KeyEvent.KEYCODE_5,
        ).forEach { code ->
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("0945", livTime.text)

        // Center softkey submits from timeInput.
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
        assertTrue(selectedState is TdApi.MessageSchedulingStateSendAtDate)
        val expected =
            (ScheduleSendPolicy.parseDateTime("20261225", "0945", fixedNowMillis, utc) as ScheduleSendPolicy.DateTimeParseResult.Valid).epochSec
        assertEquals(expected, (selectedState as TdApi.MessageSchedulingStateSendAtDate).sendDate)
    }

    @Test
    fun editableFormCenterSubmitsFromDateInputAndButtonFocusUsesSelectCancel() {
        val utc = TimeZone.getTimeZone("UTC")
        val fixedNowMillis = 1_796_923_800_000L
        var dateSubmittedState: TdApi.MessageSchedulingState? = null
        val submitDialog =
            ScheduleDateTimeDialog(
                context = activity,
                nowMillisProvider = { fixedNowMillis },
                timeZoneProvider = { utc },
                onError = {},
                onScheduleSelected = { dateSubmittedState = it },
            )
        submitDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        // Center softkey submits directly from dateInput.
        assertTrue(submitDialog.findViewById<LabeledInputView>(R.id.liv_schedule_date).editText.hasFocus())
        submitDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(submitDialog.isShowing)
        assertTrue(dateSubmittedState is TdApi.MessageSchedulingStateSendAtDate)

        // Verify button focus labels, LSK no-op on buttons, and RSK cancel.
        var cancelled = false
        val buttonDialog =
            ScheduleDateTimeDialog(
                context = activity,
                nowMillisProvider = { fixedNowMillis },
                timeZoneProvider = { utc },
                onError = {},
                onCancel = { cancelled = true },
                onScheduleSelected = {},
            )
        buttonDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val livDate = buttonDialog.findViewById<LabeledInputView>(R.id.liv_schedule_date)
        val initialDate = livDate.text
        val btnOk = buttonDialog.findViewById<Button>(R.id.btn_schedule_ok)
        val btnCancel = buttonDialog.findViewById<Button>(R.id.btn_schedule_cancel)
        val tvLeft = buttonDialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = buttonDialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = buttonDialog.findViewById<TextView>(R.id.tv_softkey_right)

        btnOk.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        // LSK while button is focused is a safe no-op.
        buttonDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(buttonDialog.isShowing)
        assertEquals(initialDate, livDate.text)

        btnCancel.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        // RSK cancels the dialog and invokes onCancel.
        buttonDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(buttonDialog.isShowing)
        assertTrue(cancelled)
    }

    @Test
    fun scheduledListShowsMediaCaptionAndSupportsEditCaption() {
        val chat = directChat()
        val photoMsg =
            TdApi.Message().apply {
                id = 501L
                chatId = chat.id
                schedulingState = TdApi.MessageSchedulingStateSendAtDate(1_800_000_000, 0)
                content = TdApi.MessagePhoto().apply { caption = TdApi.FormattedText("Sunset photo", emptyArray()) }
            }
        scheduledMessagesResponse = arrayOf(photoMsg)

        featureMenus.scheduled(chat)
        shadowOf(Looper.getMainLooper()).idle()

        val listDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val listLabels = visibleMenuLabels(listDialog)
        assertEquals(1, listLabels.size)
        assertTrue("Expected media caption in scheduled list row", listLabels[0].contains("Sunset photo"))

        clickMenuOption(listDialog, 0)
        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val actionLabels = visibleMenuLabels(actionsDialog)
        val editCaptionIdx = actionLabels.indexOf("Edit caption")
        assertTrue("Expected Edit caption row", editCaptionIdx >= 0)
        assertFalse("Should not show Edit text for photo", actionLabels.contains("Edit text"))

        clickMenuOption(actionsDialog, editCaptionIdx)
        val editDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val livInput = editDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertEquals("Sunset photo", livInput.text)

        livInput.text = "Updated sunset"
        editDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val editCaptionReq = sentRequests.filterIsInstance<TdApi.EditMessageCaption>().firstOrNull()
        assertNotNull("Expected EditMessageCaption request", editCaptionReq)
        assertEquals(501L, editCaptionReq!!.messageId)
        assertEquals("Updated sunset", editCaptionReq.caption.text)
        assertTrue(
            "Expected scheduled list refresh after caption edit",
            sentRequests.count { it is TdApi.GetChatScheduledMessages } >= 2,
        )
    }

    @Test
    fun scheduledActionsSupportsEditTextAndSharedChangeTimePicker() {
        val chat = directChat()
        val textMsg =
            TdApi.Message().apply {
                id = 502L
                chatId = chat.id
                schedulingState = TdApi.MessageSchedulingStateSendAtDate(1_800_000_000, 0)
                content = TdApi.MessageText(TdApi.FormattedText("Original reminder", emptyArray()), null, null)
            }
        scheduledMessagesResponse = arrayOf(textMsg)

        featureMenus.scheduled(chat)
        shadowOf(Looper.getMainLooper()).idle()

        val listDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(listDialog, 0)

        val actionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val actionLabels = visibleMenuLabels(actionsDialog)
        val changeTimeIdx = actionLabels.indexOf("Change time")
        val editTextIdx = actionLabels.indexOf("Edit text")
        assertTrue("Expected Change time row", changeTimeIdx >= 0)
        assertTrue("Expected Edit text row", editTextIdx >= 0)

        // Test Edit text flow.
        clickMenuOption(actionsDialog, editTextIdx)
        val editDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val livInput = editDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertEquals("Original reminder", livInput.text)
        livInput.text = "Updated reminder"
        editDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val editTextReq = sentRequests.filterIsInstance<TdApi.EditMessageText>().firstOrNull()
        assertNotNull("Expected EditMessageText request", editTextReq)
        assertEquals(502L, editTextReq!!.messageId)
        assertEquals("Updated reminder", (editTextReq.inputMessageContent as TdApi.InputMessageText).text.text)

        // Now test Change time -> shared schedule picker -> Send when online -> EditMessageSchedulingState.
        val refreshedListDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(refreshedListDialog, 0)
        val refreshedActionsDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clickMenuOption(refreshedActionsDialog, visibleMenuLabels(refreshedActionsDialog).indexOf("Change time"))

        val schedulePicker = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val pickerLabels = visibleMenuLabels(schedulePicker)
        assertTrue("Shared picker should offer Enter date & time...", pickerLabels.contains("Enter date & time..."))
        val onlineIdx = pickerLabels.indexOfFirst { it.contains("Send when online") }
        assertTrue("Shared picker should offer Send when online for direct chat", onlineIdx >= 0)

        clickMenuOption(schedulePicker, onlineIdx)
        val rescheduleReq = sentRequests.filterIsInstance<TdApi.EditMessageSchedulingState>().firstOrNull()
        assertNotNull("Expected EditMessageSchedulingState request", rescheduleReq)
        assertEquals(502L, rescheduleReq!!.messageId)
        assertTrue(rescheduleReq.schedulingState is TdApi.MessageSchedulingStateSendWhenOnline)
    }
}
