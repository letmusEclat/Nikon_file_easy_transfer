package com.nikoneasy.transfer.storage

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ThumbnailCache(context: Context, private val maxBytes: Long = 100L * 1024 * 1024) {
    private val directory = File(context.cacheDir, "camera_thumbnails").apply { mkdirs() }

    suspend fun get(handle: UInt): ByteArray? = withContext(Dispatchers.IO) {
        file(handle).takeIf { it.isFile && it.length() in 1L..2_097_152L }
            ?.also { it.setLastModified(System.currentTimeMillis()) }?.readBytes()
    }

    suspend fun put(handle: UInt, bytes: ByteArray) = withContext(Dispatchers.IO) {
        file(handle).writeBytes(bytes)
        trim()
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        directory.listFiles()?.forEach(File::delete)
    }

    private fun file(handle: UInt) = File(directory, "${handle.toString(16)}.thumb")

    private fun trim() {
        val files = directory.listFiles()?.sortedBy(File::lastModified).orEmpty()
        var size = files.sumOf(File::length)
        for (entry in files) {
            if (size <= maxBytes) break
            size -= entry.length()
            entry.delete()
        }
    }
}
