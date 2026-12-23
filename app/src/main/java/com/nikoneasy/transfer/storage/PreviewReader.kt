package com.nikoneasy.transfer.storage

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.DefaultPtpIpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.sqrt

class PreviewReader(cacheDir: File) {
    private val directory = File(cacheDir, "viewer").apply {
        mkdirs()
        // A previous process may have stopped before running its finally block.
        listFiles()?.filter { it.name.startsWith("preview-") && it.extension == "tmp" }?.forEach { it.delete() }
    }

    suspend fun read(
        client: DefaultPtpIpClient,
        item: CameraObject,
        active: () -> Boolean,
        progress: (Int) -> Unit
    ): Bitmap? = withContext(Dispatchers.IO) {
        val file = File.createTempFile("preview-", ".tmp", directory)
        try {
            val orientation = file.outputStream().buffered().use {
                client.copyPreview(item, it, active, progress)
            } ?: return@withContext null
            if (!active()) return@withContext null
            // ImageDecoder applies JPEG EXIF. Some embedded JPEGs only have an outer NEF orientation.
            val rotate = orientation != 1 && runCatching {
                ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
            }.getOrDefault(1) == 1
            val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val pixels = minOf(8_000_000L, Runtime.getRuntime().maxMemory() / 32)
                val scale = sqrt(pixels.toDouble() / w / h).coerceAtMost(1.0)
                decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            if (!rotate) return@withContext bitmap
            val transform = Matrix().apply {
                when (orientation) {
                    2 -> setScale(-1f, 1f)
                    3 -> setRotate(180f)
                    4 -> setScale(1f, -1f)
                    5 -> { setRotate(90f); postScale(-1f, 1f) }
                    6 -> setRotate(90f)
                    7 -> { setRotate(-90f); postScale(-1f, 1f) }
                    8 -> setRotate(-90f)
                }
            }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, transform, true)
        } finally {
            file.delete()
        }
    }
}
