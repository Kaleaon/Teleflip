package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class VoiceOptionsMenuTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun visibleOptionTitles(dialog: OptionsMenuDialog): List<String> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        }
    }

    private fun createDialogs(
        activity: AppCompatActivity,
        voicePlayer: VoicePlayer,
        mediaHost: MessageMediaHost,
    ): MessageOptionsDialogs {
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) {}

                override fun showReactionPicker(msg: MessageModel) {}

                override fun startReply(msg: MessageModel) {}

                override fun jumpToQuotedMessage(quotedMessageId: Long) {}

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) {}

                override fun currentChat(): ChatModel? = null

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) {}
            }
        return MessageOptionsDialogs(
            activity = activity,
            telegramManager = mock(TelegramManager::class.java),
            notify = { _, _ -> },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = mock(TelegramFeatureMenus::class.java),
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { voicePlayer },
            hosts =
                MessageOptionsHosts(
                    compose = composeHost,
                    assist = mock(MessageAssistHost::class.java),
                    media = mediaHost,
                ),
        )
    }

    @Test
    fun playingVoiceNotePromotesPauseAndSpeedOptionsToPageOne() {
        val activity = createActivity()
        val voicePlayer = mock(VoicePlayer::class.java)
        val mediaHost = mock(MessageMediaHost::class.java)
        val path = "/tmp/voice.ogg"
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(true)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(false)

        val dialogs = createDialogs(activity, voicePlayer, mediaHost)
        val voiceMsg =
            MessageModel(
                id = 1L,
                chatId = 10L,
                senderName = "Alice",
                text = "",
                mediaCaption = "hello",
                mediaType = MediaType.VOICE,
                mediaFilePath = path,
                time = "10:00",
                isOutbound = false,
            )

        dialogs.showMessageOptionsMenu(voiceMsg)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val page1 = visibleOptionTitles(dialog)

        assertEquals(
            listOf("Pause Voice Note", "Speed 1.0x", "Speed 1.25x", "Speed 1.5x", "Speed 2.0x"),
            page1.take(5),
        )

        // Page 2 must not contain duplicate playback/speed entries.
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        ShadowLooper.idleMainLooper()
        val page2 = visibleOptionTitles(dialog)
        assertFalse(page2.contains("Pause Voice Note"))
        assertFalse(page2.contains("Speed 1.0x"))
        assertFalse(page2.contains("Speed 1.25x"))

        // Go back to page 1 and press '1' -> Pause Voice Note invokes playVoice.
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        ShadowLooper.idleMainLooper()
        dialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        verify(mediaHost).playVoice(voiceMsg)

        // Reopen and press '3' -> Speed 1.25x invokes setVoiceSpeed.
        dialogs.showMessageOptionsMenu(voiceMsg)
        ShadowLooper.idleMainLooper()
        val dialog2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog2.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()
        verify(mediaHost).setVoiceSpeed(voiceMsg, 1.25f)

        // Reopen and press '4' -> Speed 1.5x invokes setVoiceSpeed.
        dialogs.showMessageOptionsMenu(voiceMsg)
        ShadowLooper.idleMainLooper()
        val dialog3 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog3.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        ShadowLooper.idleMainLooper()
        verify(mediaHost).setVoiceSpeed(voiceMsg, 1.5f)
    }

    @Test
    fun pausedAudioNotePromotesResumeAndSpeedOptionsToPageOne() {
        val activity = createActivity()
        val voicePlayer = mock(VoicePlayer::class.java)
        val mediaHost = mock(MessageMediaHost::class.java)
        val path = "/tmp/audio.mp3"
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(true)

        val dialogs = createDialogs(activity, voicePlayer, mediaHost)
        val audioMsg =
            MessageModel(
                id = 2L,
                chatId = 10L,
                senderName = "Bob",
                text = "",
                mediaType = MediaType.AUDIO,
                mediaFilePath = path,
                time = "10:01",
                isOutbound = false,
            )

        dialogs.showMessageOptionsMenu(audioMsg)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val page1 = visibleOptionTitles(dialog)

        assertEquals(
            listOf("Resume Voice Note", "Speed 1.0x", "Speed 1.25x", "Speed 1.5x", "Speed 2.0x"),
            page1.take(5),
        )
        dialog.dismiss()
    }

    @Test
    fun idleVoiceNoteKeepsDefaultMenuOrder() {
        val activity = createActivity()
        val voicePlayer = mock(VoicePlayer::class.java)
        val mediaHost = mock(MessageMediaHost::class.java)
        val path = "/tmp/idle.ogg"
        `when`(voicePlayer.isPlayingPath(path)).thenReturn(false)
        `when`(voicePlayer.isPausedPath(path)).thenReturn(false)

        val dialogs = createDialogs(activity, voicePlayer, mediaHost)
        val voiceMsg =
            MessageModel(
                id = 3L,
                chatId = 10L,
                senderName = "Bob",
                text = "",
                mediaType = MediaType.VOICE,
                mediaFilePath = path,
                time = "10:02",
                isOutbound = false,
            )

        dialogs.showMessageOptionsMenu(voiceMsg)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val page1 = visibleOptionTitles(dialog)

        assertTrue(page1.first().contains("React with Emoji"))
        assertFalse(page1.take(4).contains("Play Voice Note"))
        dialog.dismiss()
    }
}
