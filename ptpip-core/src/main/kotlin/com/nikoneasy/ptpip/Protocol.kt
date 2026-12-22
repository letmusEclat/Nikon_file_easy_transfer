package com.nikoneasy.ptpip

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object PacketType {
    const val INIT_COMMAND_REQUEST = 1
    const val INIT_COMMAND_ACK = 2
    const val INIT_EVENT_REQUEST = 3
    const val INIT_EVENT_ACK = 4
    const val INIT_FAIL = 5
    const val OPERATION_REQUEST = 6
    const val OPERATION_RESPONSE = 7
    const val EVENT = 8
    const val START_DATA = 9
    const val DATA = 10
    const val CANCEL = 11
    const val END_DATA = 12
    const val PING = 13
    const val PONG = 14
}

object OperationCode {
    const val GET_DEVICE_INFO = 0x1001
    const val OPEN_SESSION = 0x1002
    const val CLOSE_SESSION = 0x1003
    const val GET_STORAGE_IDS = 0x1004
    const val GET_OBJECT_HANDLES = 0x1007
    const val GET_OBJECT_INFO = 0x1008
    const val GET_OBJECT = 0x1009
    const val GET_THUMB = 0x100A
    const val GET_PARTIAL_OBJECT = 0x101B
    const val GET_OBJECT_PROPS_SUPPORTED = 0x9801
    const val GET_OBJECT_PROP_VALUE = 0x9803
    const val ADVANCED_TRANSFER = 0x9010
}

object ResponseCode {
    const val OK = 0x2001
    const val ACCESS_DENIED = 0x200F
}

internal data class Packet(val type: Int, val payload: ByteArray)
internal data class PacketHeader(val length: Int, val type: Int)

private const val MAX_CONTROL = 64 * 1024

internal object Wire {

    fun write(output: OutputStream, type: Int, payload: ByteArray = byteArrayOf()) {
        // A Nikon request is one short write. Incoming media never goes through write().
        val frame = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(payload.size + 8).putInt(type).put(payload)
        output.write(frame.array())
        output.flush()
    }

    fun read(input: InputStream): Packet {
        val header = readHeader(input)
        if (header.length > MAX_CONTROL) throw PtpException("Oversized control packet")
        return Packet(header.type, input.readExact(header.length - 8))
    }

    fun readHeader(input: InputStream): PacketHeader {
        val buffer = ByteBuffer.wrap(input.readExact(8)).order(ByteOrder.LITTLE_ENDIAN)
        val length = buffer.int
        val type = buffer.int
        val valid = when (type) {
            PacketType.START_DATA -> length == 20
            PacketType.DATA, PacketType.END_DATA -> length >= 12
            PacketType.OPERATION_RESPONSE -> length in 14..34 && (length - 14) % 4 == 0
            PacketType.PING, PacketType.PONG -> length == 8
            PacketType.EVENT -> length in 14..26
            in PacketType.INIT_COMMAND_REQUEST..PacketType.OPERATION_REQUEST, PacketType.CANCEL ->
                length in 8..MAX_CONTROL
            else -> false
        }
        if (!valid) throw PtpException("Invalid header type=$type bytes=$length")
        return PacketHeader(length, type)
    }

    fun le(vararg values: Int): ByteArray = ByteBuffer.allocate(values.size * 4)
        .order(ByteOrder.LITTLE_ENDIAN).apply { values.forEach(::putInt) }.array()

    fun utf16z(value: String): ByteArray = value.toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)
}

internal fun InputStream.readExact(count: Int): ByteArray {
    if (count !in 0..MAX_CONTROL) throw PtpException("Invalid control read size: $count")
    val result = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = read(result, offset, count - offset)
        if (read < 0) throw EOFException("Socket closed after $offset of $count bytes")
        offset += read
    }
    return result
}

internal class LeReader(private val data: ByteArray) {
    private val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    fun u16(): Int = buffer.short.toInt() and 0xFFFF
    fun i32(): Int = buffer.int
    fun u32(): UInt = buffer.int.toUInt()
    fun u64(): Long = buffer.long
    fun skip(bytes: Int) { buffer.position(buffer.position() + bytes) }
    fun ptpString(): String {
        val chars = if (buffer.hasRemaining()) buffer.get().toInt() and 0xFF else 0
        if (chars == 0) return ""
        val bytes = ByteArray((chars - 1).coerceAtLeast(0) * 2)
        buffer.get(bytes)
        if (buffer.remaining() >= 2) buffer.short
        return bytes.toString(Charsets.UTF_16LE)
    }
}

