package com.teleflip.app

import android.content.Context
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import org.drinkless.tdlib.Client
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

/**
 * Robolectric (Gradle-only): the "Describe image" menu item is present
 * only for a PHOTO whose file is already on the device — never a dead
 * entry, never for other media.
 */
@RunWith(RobolectricTestRunner::class)
class MainActivityVisionMenuTest {
    private lateinit var activity: MainActivity

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        resetMcpStorage()
        McpStorage.saveConfig(activity, McpConfig("https://speech.example.com", "token", enabled = true))
        val mockClient = mock(Client::class.java)
        val tgField = MainActivity::class.java.getDeclaredField("telegramManager")
        tgField.isAccessible = true
        val telegramManager = tgField.get(activity) as TelegramManager
        telegramManager.setTdClientForTesting(mockClient)
    }

    @After
    fun tearDown() {
        resetMcpStorage()
    }

    private fun resetMcpStorage() {
        McpStorage.clearCache()
        activity.getSharedPreferences("teleflip_mcp_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        McpStorage.clearCache()
    }

    private fun openOptionsMenu(msg: MessageModel): List<MenuOption> {
        val method = MainActivity::class.java.getDeclaredMethod("showMessageOptionsMenu", MessageModel::class.java)
        method.isAccessible = true
        method.invoke(activity, msg)
        // A configured-MCP photo menu opens only after the async
        // hasLocalPhotoFileAsync check (Dispatchers.IO) resolves, so
        // poll for the dialog instead of casting immediately — the
        // immediate cast NPE'd on the two photo cases (CI #3188).
        var dialog: OptionsMenuDialog? = null
        var attempts = 0
        while (dialog == null && attempts < 40) {
            ShadowLooper.idleMainLooper()
            val latest = ShadowAlertDialog.getLatestDialog() as? OptionsMenuDialog
            if (latest != null && latest.isShowing) {
                dialog = latest
            } else {
                Thread.sleep(25)
                attempts++
            }
        }
        ShadowLooper.idleMainLooper()
        val optionsDialog = dialog ?: ShadowAlertDialog.getLatestDialog() as OptionsMenuDialog
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return optionsField.get(optionsDialog) as List<MenuOption>
    }

    private fun photoMessage(
        mediaFilePath: String?,
        mediaType: MediaType = MediaType.PHOTO,
    ): MessageModel =
        MessageModel(
            id = 401L,
            chatId = 1001L,
            senderName = "Alice",
            text = "",
            time = "10:30",
            isOutbound = false,
            status = MessageStatus.SENT,
            mediaType = mediaType,
            mediaFilePath = mediaFilePath,
        )

    private fun describeOption(options: List<MenuOption>): MenuOption? = options.find { it.title == activity.getString(R.string.mcp_describe_image) }

    @Test
    fun testDescribeImagePresentForDownloadedPhoto() {
        val file = tempFolder.newFile("photo.jpg")
        file.writeBytes("fake-jpeg".toByteArray())
        val options = openOptionsMenu(photoMessage(file.absolutePath))
        assertNotNull("Describe image should be offered for a downloaded photo", describeOption(options))
    }

    @Test
    fun testDescribeImageAbsentWhenMcpNotConfigured() {
        resetMcpStorage()
        val file = tempFolder.newFile("photo-unconfigured.jpg")
        file.writeBytes("fake-jpeg".toByteArray())
        val options = openOptionsMenu(photoMessage(file.absolutePath))
        assertNull("Describe image must not be offered when MCP is unconfigured", describeOption(options))
    }

    @Test
    fun testDescribeImageAbsentWhenPhotoNotDownloaded() {
        val options = openOptionsMenu(photoMessage("/no/such/photo.jpg"))
        assertNull("Describe image must not be offered when the file is missing", describeOption(options))
    }

    @Test
    fun testDescribeImageAbsentForVideo() {
        val file = tempFolder.newFile("video.mp4")
        file.writeBytes("fake-video".toByteArray())
        val options = openOptionsMenu(photoMessage(file.absolutePath, MediaType.VIDEO))
        assertNull("Describe image is PHOTO-only in v1", describeOption(options))
    }

    @Test
    fun testDescribeImageAbsentForTextMessage() {
        val msg = MessageModel(402L, 1001L, "Alice", "Hello", "10:30", false, MessageStatus.SENT, MediaType.NONE)
        val options = openOptionsMenu(msg)
        assertNull("Describe image must not be offered for text", describeOption(options))
    }
}
