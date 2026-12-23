package com.nikoneasy.ptpip

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal data class NefPreview(val offset: Long, val size: Long, val orientation: Int)

/** Nikon stores a large JPEG in a TIFF SubIFD. Ignore raw sensor strips and tiny thumbnails. */
internal suspend fun findNefPreview(
    size: Long,
    read: suspend (offset: Long, count: Int) -> ByteArray
): NefPreview? {
    val header = ByteBuffer.wrap(read(0, 8))
    if (header.remaining() < 8) return null
    val order = when (header.short.toInt()) {
        0x4949 -> ByteOrder.LITTLE_ENDIAN
        0x4d4d -> ByteOrder.BIG_ENDIAN
        else -> return null
    }
    if (header.order(order).short.toInt() != 42) return null
    val pending = ArrayDeque<Long>()
    val seen = mutableSetOf<Long>()
    pending.add(header.int.toUInt().toLong())
    var orientation = 1
    val candidates = mutableListOf<Pair<Long, Long>>()
    while (pending.isNotEmpty() && seen.size < 12) {
        val offset = pending.removeFirst()
        if (offset !in 8..(size - 6) || !seen.add(offset)) continue
        val dir = ByteBuffer.wrap(read(offset, minOf(12294L, size - offset).toInt())).order(order)
        if (dir.remaining() < 2) continue
        val count = dir.short.toInt() and 65535
        if (count !in 1..1024 || dir.remaining() < count * 12 + 4) continue
        var start = 0L
        var length = 0L
        repeat(count) {
            val tag = dir.short.toInt() and 65535
            val type = dir.short.toInt()
            val entries = dir.int
            val short = dir.getShort(dir.position()).toInt() and 65535
            val value = dir.int.toUInt().toLong()
            when {
                tag == 0x112 && seen.size == 1 && type == 3 && short in 1..8 -> orientation = short
                tag == 0x14a && (type == 4 || type == 13) -> {
                    if (entries == 1) pending.add(value)
                    else if (entries in 2..12 && value + entries * 4 <= size) {
                        val offsets = ByteBuffer.wrap(read(value, entries * 4)).order(order)
                        while (offsets.remaining() >= 4) pending.add(offsets.int.toUInt().toLong())
                    }
                }
                entries == 1 && (tag == 0x201 || tag == 0x111) -> start = value
                entries == 1 && (tag == 0x202 || tag == 0x117) -> length = value
            }
        }
        pending.add(dir.int.toUInt().toLong())
        if (start > 0 && length in 16_384L..67_108_864L && start + length <= size) {
            candidates.add(start to length)
        }
    }
    for ((start, length) in candidates.sortedByDescending { it.second }) {
        val marker = read(start, 3)
        if (marker.size == 3 && marker[0] == 0xff.toByte() && marker[1] == 0xd8.toByte() &&
            marker[2] == 0xff.toByte()) return NefPreview(start, length, orientation)
    }
    return null
}
