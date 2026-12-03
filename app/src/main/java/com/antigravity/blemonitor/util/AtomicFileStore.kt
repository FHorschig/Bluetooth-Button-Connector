package com.antigravity.blemonitor.util

import java.io.File
import java.io.IOException

/**
 * Atomic temp-file-and-rename UTF-8 persistence shared by local JSON stores.
 */
object AtomicFileStore {
    private const val TAG = "AtomicFileStore"

    fun writeUtf8(
        target: File,
        content: String
    ): Boolean {
        return try {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
            true
        } catch (error: IOException) {
            AppLogger.w(TAG, "Failed to persist ${target.name}", error)
            false
        }
    }

    fun readUtf8OrNull(file: File): String? {
        if (!file.exists()) return null
        return try {
            file.readText(Charsets.UTF_8)
        } catch (error: IOException) {
            AppLogger.w(TAG, "Failed to read ${file.name}", error)
            null
        }
    }

    fun deleteQuietly(file: File) {
        if (!file.exists()) return
        if (!file.delete()) {
            AppLogger.w(TAG, "Unable to delete ${file.name}")
        }
    }
}
