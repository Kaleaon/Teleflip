package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.FakeMcpTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpHttpResponse
import com.teleflip.app.mcp.VisionOutcome
import com.teleflip.app.mcp.describeSuccessResponse
import com.teleflip.app.mcp.initializeResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VisionToolTest {
    private val config = McpConfig("https://example.com", "", true)

    @Test
    fun testRoundTripThroughFakeTransport() {
        runBlocking {
            val file = File.createTempFile("photo_test", ".jpg")
            file.deleteOnExit()
            file.writeBytes("fake-jpeg".toByteArray())
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> describeSuccessResponse("a red house under a yellow sun")
                    }
                }
            val outcome = describeImageFile(McpClient(transport, config), file) { it.readBytes() }
            assertEquals("a red house under a yellow sun", (outcome as VisionOutcome.Success).result.description)
            assertTrue(transport.requests[2].body.contains("ZmFrZS1qcGVn"))
            assertTrue(transport.requests[2].body.contains("\"mime_type\":\"image/jpeg\""))
        }
    }

    @Test
    fun testMissingFileIsToolError() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> describeSuccessResponse()
                    }
                }
            val outcome = describeImageFile(McpClient(transport, config), File("/no/such/photo.jpg"))
            assertEquals(
                VisionOutcome.Failure(McpFailure.ToolError("Photo not found — it may still be downloading")),
                outcome,
            )
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testUndecodableFileIsToolError() {
        runBlocking {
            val file = File.createTempFile("photo_bad", ".jpg")
            file.deleteOnExit()
            file.writeBytes("not-a-photo".toByteArray())
            val outcome = describeImageFile(McpClient(FakeMcpTransport { initializeResponse() }, config), file) { null }
            assertEquals(
                VisionOutcome.Failure(McpFailure.ToolError("Could not read this photo")),
                outcome,
            )
        }
    }

    @Test
    fun testOversizedPreparedImageIsRefusedBeforeUpload() {
        runBlocking {
            val file = File.createTempFile("photo_big", ".jpg")
            file.deleteOnExit()
            file.writeBytes("small-file".toByteArray())
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> describeSuccessResponse()
                    }
                }
            val outcome =
                describeImageFile(McpClient(transport, config), file) {
                    ByteArray((MAX_IMAGE_BYTES + 1).toInt())
                }
            assertEquals(
                VisionOutcome.Failure(McpFailure.ToolError("Photo too large to send")),
                outcome,
            )
            assertTrue(transport.requests.isEmpty())
        }
    }
}
