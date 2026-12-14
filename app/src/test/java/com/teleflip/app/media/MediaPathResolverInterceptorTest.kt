package com.teleflip.app.media

import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Size
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class MediaPathResolverInterceptorTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        StorageManager.invalidateCache()
        FallbackMediaResolver.applicationContext = context
        FallbackMediaResolver.onResolvePathInvoked = null
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.onResolvePathInvoked = null
        StorageManager.invalidateCache()
    }

    @Test
    fun interceptResolvesPathOffCallingThreadAndForwardsResolvedFile() =
        runBlocking {
            val activeDir = StorageManager.getFilesDirectory(context)
            val activeFile =
                File(activeDir, "photos/interceptor_test.jpg").apply {
                    parentFile?.mkdirs()
                    writeText("valid photo bytes")
                }
            val rawOldPath = "/storage/old/Telegram/photos/interceptor_test.jpg"

            val callingThread = Thread.currentThread().name
            val resolveThread = AtomicReference<String?>()
            FallbackMediaResolver.onResolvePathInvoked = {
                resolveThread.compareAndSet(null, Thread.currentThread().name)
            }

            val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "test-coil-io") }
            val dispatcher = executor.asCoroutineDispatcher()
            try {
                val interceptor = MediaPathResolverInterceptor(resolveDispatcher = dispatcher)
                val request = ImageRequest.Builder(context).data(File(rawOldPath)).build()
                var forwardedRequest: ImageRequest? = null
                val chain =
                    FakeChain(request) { next ->
                        forwardedRequest = next
                        SuccessResult(
                            drawable = ColorDrawable(),
                            request = next,
                            dataSource = coil.decode.DataSource.DISK,
                        )
                    }

                val result = interceptor.intercept(chain)
                assertTrue(result is SuccessResult)
                assertEquals(activeFile.absolutePath, (forwardedRequest?.data as? File)?.absolutePath)
                assertNotEquals(callingThread, resolveThread.get())
                assertTrue(
                    "Expected resolve to run on test-coil-io, got ${resolveThread.get()}",
                    resolveThread.get()?.startsWith("test-coil-io") == true,
                )
            } finally {
                dispatcher.close()
                executor.shutdownNow()
                activeFile.delete()
            }
        }

    @Test
    fun interceptEvictsStaleCacheEntryOnErrorResult() =
        runBlocking {
            val activeDir = StorageManager.getFilesDirectory(context)
            val activeFile =
                File(activeDir, "photos/evict_on_error.jpg").apply {
                    parentFile?.mkdirs()
                    writeText("stale bytes")
                }

            // Populate positive cache
            assertEquals(
                activeFile.absolutePath,
                FallbackMediaResolver.resolvePath(context, activeFile.absolutePath),
            )
            // Delete file while still cached
            assertTrue(activeFile.delete())

            val interceptor = MediaPathResolverInterceptor()
            val request = ImageRequest.Builder(context).data(MediaPath(activeFile.absolutePath)).build()
            val chain =
                FakeChain(request) { next ->
                    ErrorResult(
                        drawable = null,
                        request = next,
                        throwable = IOException("File not found"),
                    )
                }

            val result = interceptor.intercept(chain)
            assertTrue(result is ErrorResult)

            // Verify stale positive cache entry was evicted: creating a fallback file now resolves to it
            val fallbackDir = File(context.cacheDir, "evict_fallback/Telegram").apply { mkdirs() }
            val fallbackFile =
                File(fallbackDir, "photos/evict_on_error.jpg").apply {
                    parentFile?.mkdirs()
                    writeText("recovered bytes")
                }
            try {
                assertEquals(
                    fallbackFile.absolutePath,
                    FallbackMediaResolver.resolvePath(context, fallbackFile.absolutePath),
                )
            } finally {
                fallbackDir.parentFile?.deleteRecursively()
            }
        }

    private class FakeChain(
        override val request: ImageRequest,
        private val onProceed: (ImageRequest) -> ImageResult,
    ) : Interceptor.Chain {
        override val size: Size = Size.ORIGINAL

        override fun withRequest(request: ImageRequest): Interceptor.Chain = FakeChain(request, onProceed)

        override fun withSize(size: Size): Interceptor.Chain = this

        override suspend fun proceed(request: ImageRequest): ImageResult = onProceed(request)
    }
}
