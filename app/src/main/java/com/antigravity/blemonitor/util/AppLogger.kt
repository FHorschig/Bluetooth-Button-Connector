package com.antigravity.blemonitor.util

import android.util.Log

/**
 * Thin logging facade over [Log] that degrades safely in pure JVM unit tests where
 * Android's stubbed [Log] throws [RuntimeException].
 */
object AppLogger {
    @Volatile
    internal var testSink: ((level: String, tag: String, message: String) -> Unit)? = null

    fun d(
        tag: String,
        message: String
    ) {
        log("D", tag, message, null) { Log.d(tag, message) }
    }

    fun w(
        tag: String,
        message: String,
        error: Throwable? = null
    ) {
        log("W", tag, message, error) {
            if (error != null) Log.w(tag, message, error) else Log.w(tag, message)
        }
    }

    fun e(
        tag: String,
        message: String,
        error: Throwable? = null
    ) {
        log("E", tag, message, error) {
            if (error != null) Log.e(tag, message, error) else Log.e(tag, message)
        }
    }

    private fun log(
        level: String,
        tag: String,
        message: String,
        error: Throwable?,
        androidCall: () -> Int
    ) {
        val sink = testSink
        if (sink != null) {
            val detail = error?.message?.let { "$message: $it" } ?: message
            sink(level, tag, detail)
            return
        }
        runCatching { androidCall() }
    }
}
