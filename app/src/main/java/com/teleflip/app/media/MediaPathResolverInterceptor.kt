package com.teleflip.app.media

import coil.ComponentRegistry
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageResult
import com.teleflip.app.storage.FallbackMediaResolver
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Optional wrapper for raw local media paths passed to Coil.
 */
data class MediaPath(val path: String)

/**
 * Coil [Interceptor] that resolves local media paths off the main thread via
 * [FallbackMediaResolver.resolvePath] and evicts stale cache entries on load error.
 */
class MediaPathResolverInterceptor(
    private val resolveDispatcher: CoroutineDispatcher? = null,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val rawPath =
            when (val data = request.data) {
                is MediaPath -> data.path
                is File -> data.path
                else -> return chain.proceed(request)
            }

        if (rawPath.isBlank()) {
            return chain.proceed(request)
        }

        val dispatcher = resolveDispatcher ?: request.fetcherDispatcher
        val resolvedPath =
            withContext(dispatcher) {
                FallbackMediaResolver.resolvePath(request.context, rawPath)
            } ?: rawPath

        val nextRequest =
            if (request.data is MediaPath || resolvedPath != rawPath) {
                request.newBuilder().data(File(resolvedPath)).build()
            } else {
                request
            }

        val result = chain.proceed(nextRequest)
        if (result is ErrorResult) {
            FallbackMediaResolver.invalidatePath(rawPath)
            if (resolvedPath != rawPath) {
                FallbackMediaResolver.invalidatePath(resolvedPath)
            }
        }
        return result
    }
}

/**
 * Registers TeleFlip's off-main-thread media path resolver interceptor on a Coil [ComponentRegistry.Builder].
 * Shared between [com.teleflip.app.TeleFlipApp] and Robolectric tests.
 */
fun ComponentRegistry.Builder.addTeleFlipMediaResolver(dispatcher: CoroutineDispatcher? = null) {
    add(MediaPathResolverInterceptor(dispatcher))
}
