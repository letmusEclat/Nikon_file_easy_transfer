package com.nikoneasy.ptpip

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Read only bounded metadata ranges. null = unreadable, 0 = unrated, -1 = rejected. */
internal class PhotoRating(
    private val size: Long,
    private val read: suspend (offset: Long, length: Int) -> ByteArray
) {
    private var base = -1L
    private var buffer = ByteArray(0)

    private suspend fun range(offset: Long, count: Int): ByteArray? {
        if (offset < 0 || count !in 1..65536 || offset + count > size) return null
        if (offset < base || offset + count > base + buffer.size) {
            base = offset
            buffer = read(offset, minOf(size - offset, maxOf(4096, count).toLong()).toInt())
        }
        val start = (offset - base).toInt()
        if (start + count > buffer.size) return null
        return buffer.copyOfRange(start, start + count)
    }

    suspend fun value(): Int? {
        val prefix = range(0, 4) ?: return null
        if (prefix[0] != 0xff.toByte() || prefix[1] != 0xd8.toByte()) return tiff(0, size)
        var offset = 2L
        var exif: Int? = null
        repeat(32) {
            val marker = range(offset, 4) ?: return null
            if (marker[0] != 0xff.toByte()) return null
            val type = marker[1].toInt() and 255
            if (type == 0xda || type == 0xd9) return exif ?: 0
            val length = ((marker[2].toInt() and 255) shl 8) + (marker[3].toInt() and 255)
            if (length < 2 || offset + length + 2 > size) return null
            if (type == 0xe1) {
                val body = offset + 4
                val signature = range(body, minOf(32, length - 2))?.toString(Charsets.US_ASCII) ?: return null
                when {
                    signature.startsWith("Exif\u0000\u0000") -> {
                        exif = tiff(body + 6, length - 8L) ?: return null
                    }
                    signature.startsWith("http://ns.adobe.com/xap/1.0/") -> {
                        val packet = range(body, length - 2) ?: return null
                        return xmp(packet) ?: exif ?: 0
                    }
                }
            } else if (type !in 0xe0..0xef && type != 0xfe) {
                // JPEG tables and the image stream are not metadata.
                return exif ?: 0
            }
            offset += length + 2
        }
        return null
    }

    private suspend fun tiff(start: Long, length: Long): Int? {
        if (length < 8) return null
        val header = ByteBuffer.wrap(range(start, 8) ?: return null)
        val order = when (header.short.toInt()) {
            0x4949 -> ByteOrder.LITTLE_ENDIAN
            0x4d4d -> ByteOrder.BIG_ENDIAN
            else -> return null
        }
        if (header.order(order).short.toInt() != 42) return null
        val directory = header.int.toUInt().toLong()
        if (directory !in 8..(length - 2)) return null
        val count = ByteBuffer.wrap(range(start + directory, 2) ?: return null)
            .order(order).short.toInt() and 65535
        if (count !in 1..1024 || directory + 2 + 12 * count > length) return null
        val tags = ByteBuffer.wrap(range(start + directory + 2, count * 12) ?: return null).order(order)
        var rating: Int? = null
        repeat(count) {
            val tag = tags.short.toInt() and 65535
            val type = tags.short.toInt()
            val n = tags.int
            val short = tags.getShort(tags.position()).toInt() and 65535
            val value = tags.int.toUInt().toLong()
            when {
                tag == 700 && n > 4 -> {
                    if (value + n > length) return null
                    val result = xmp(range(start + value, minOf(n, 65536)) ?: return null)
                    if (result != null) return result
                    if (n > 65536) return null
                }
                n == 1 && type == 3 && tag == 0x4746 -> {
                    rating = if (short == 65535) -1 else short.takeIf { it <= 5 } ?: return null
                }
                n == 1 && type == 3 && tag == 0x4749 && rating == null -> rating = percent(short)
            }
        }
        return rating ?: 0
    }

    companion object {
        private val attribute = Regex("""\b(?:xmp|xap):Rating\s*=\s*["']\s*(-?1|[02-5])(?:\.0+)?\s*["']""")
        private val element = Regex("""<(?:xmp|xap):Rating\s*>\s*(-?1|[02-5])(?:\.0+)?\s*</(?:xmp|xap):Rating\s*>""")

        private fun xmp(data: ByteArray): Int? {
            val text = data.toString(Charsets.UTF_8)
            return (attribute.find(text) ?: element.find(text))?.groupValues?.get(1)?.toIntOrNull()
        }

        fun percent(value: Int): Int? = when (value) {
            0 -> 0
            in 1..12 -> 1
            in 13..37 -> 2
            in 38..62 -> 3
            in 63..87 -> 4
            in 88..100 -> 5
            else -> null
        }
    }
}
