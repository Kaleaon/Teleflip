package com.teleflip.app

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Factory for single-threaded daemon executors whose core worker thread exits
 * after a period of inactivity while preserving strict serial FIFO execution.
 */
object IdleTimeoutExecutors {
    const val DEFAULT_KEEP_ALIVE_SECONDS: Long = 30L

    fun newSingleThreadExecutor(
        threadName: String,
        keepAliveSeconds: Long = DEFAULT_KEEP_ALIVE_SECONDS,
    ): ThreadPoolExecutor = newSingleThreadExecutor(threadName, keepAliveSeconds, TimeUnit.SECONDS)

    internal fun newSingleThreadExecutor(
        threadName: String,
        keepAliveTime: Long,
        unit: TimeUnit,
    ): ThreadPoolExecutor {
        require(keepAliveTime > 0L) { "keepAliveTime must be > 0 for core thread timeout" }
        return ThreadPoolExecutor(
            1,
            1,
            keepAliveTime,
            unit,
            LinkedBlockingQueue(),
            daemonThreadFactory(threadName),
        ).apply {
            allowCoreThreadTimeOut(true)
        }
    }

    fun newSingleThreadScheduledExecutor(
        threadName: String,
        keepAliveSeconds: Long = DEFAULT_KEEP_ALIVE_SECONDS,
    ): ScheduledThreadPoolExecutor = newSingleThreadScheduledExecutor(threadName, keepAliveSeconds, TimeUnit.SECONDS)

    internal fun newSingleThreadScheduledExecutor(
        threadName: String,
        keepAliveTime: Long,
        unit: TimeUnit,
    ): ScheduledThreadPoolExecutor {
        require(keepAliveTime > 0L) { "keepAliveTime must be > 0 for core thread timeout" }
        return ScheduledThreadPoolExecutor(1, daemonThreadFactory(threadName)).apply {
            // Set a non-zero keep-alive before enabling core-thread timeout;
            // ScheduledThreadPoolExecutor throws IllegalArgumentException otherwise.
            setKeepAliveTime(keepAliveTime, unit)
            allowCoreThreadTimeOut(true)
        }
    }

    private fun daemonThreadFactory(threadName: String): ThreadFactory =
        ThreadFactory { runnable ->
            Thread(runnable, threadName).apply {
                isDaemon = true
            }
        }
}
