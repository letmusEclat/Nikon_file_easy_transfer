package com.nikoneasy.ptpip

import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class MockPtpIpServerTest {
    @Test
    fun deviceInfoTimeoutAfterOpenSession() = runBlocking {
        MockServer(byteArrayOf(), silentInfo = true).use { server ->
            val logs = mutableListOf<String>()
            val client = DefaultPtpIpClient(readTimeoutMs = 750, report = { logs.add(it) })
            assertFailsWith<java.net.SocketTimeoutException> {
                client.connect("127.0.0.1", server.port, "test")
            }
            assertTrue(logs.any { "Leyendo información" in it })
            assertEquals(1, server.infoPhase)
            assertTrue(logs.any { "0x1001 tx=1 dataPhase=1" in it })
        }
    }

    @Test
    fun `connects lists metadata thumbnail and streams object`() = runBlocking {
        val objectBytes = ByteArray(512 * 1024) { (it % 251).toByte() }
        MockServer(objectBytes).use { server ->
            val logs = mutableListOf<String>()
            val client = DefaultPtpIpClient(readTimeoutMs = 3_000, report = { logs.add(it) })
            val info = client.connect("127.0.0.1", server.port, "test")
            assertTrue(logs.any { "0x1001 tx=1 respuesta=0x2001" in it })
            assertEquals("Nikon", info.manufacturer)
            assertEquals("D5600", info.model)
            assertEquals(listOf(1u), client.storageIds())
            val objects = client.listObjects(1u)
            assertEquals("DSC_0001.JPG", objects.single().fileName)
            assertEquals(objectBytes.size.toLong(), objects.single().size)
            assertContentEquals(byteArrayOf(1, 2, 3, 4), client.getThumbnail(42u))
            val output = ByteArrayOutputStream()
            client.downloadObject(42u, output, objectBytes.size.toLong())
            assertContentEquals(objectBytes, output.toByteArray())
            client.disconnect()
        }
    }

    @Test
    fun `surfaces access denied response`() = runBlocking {
        MockServer(byteArrayOf(), denyObject = true).use { server ->
            val client = DefaultPtpIpClient(readTimeoutMs = 3_000)
            client.connect("127.0.0.1", server.port, "test")
            val error = runCatching { client.downloadObject(42u, ByteArrayOutputStream()) }.exceptionOrNull() as PtpException
            assertEquals(ResponseCode.ACCESS_DENIED, error.responseCode)
            client.disconnect()
        }
    }
}

private class MockServer(private val objectBytes: ByteArray, private val denyObject: Boolean = false,
                         private val silentInfo: Boolean = false) : AutoCloseable {
    @Volatile var infoPhase = -1
    private val server = ServerSocket(0)
    val port: Int = server.localPort
    private val worker = thread(name = "mock-ptpip") { serve() }

    private fun serve() {
        val command = server.accept()
        Wire.read(command.getInputStream()).also { require(it.type == PacketType.INIT_COMMAND_REQUEST) }
        Wire.write(command.getOutputStream(), PacketType.INIT_COMMAND_ACK, Wire.le(7) + Wire.utf16z("Mock Nikon") + Wire.le(0x10000))
        val event = server.accept()
        Wire.read(event.getInputStream()).also { require(it.type == PacketType.INIT_EVENT_REQUEST) }
        Wire.write(event.getOutputStream(), PacketType.INIT_EVENT_ACK)
        try {
            while (!command.isClosed) {
                val request = Wire.read(command.getInputStream())
                if (request.type != PacketType.OPERATION_REQUEST) continue
                val p = ByteBuffer.wrap(request.payload).order(ByteOrder.LITTLE_ENDIAN)
                val phase = p.int
                val operation = p.short.toInt() and 0xFFFF
                val transaction = p.int
                if (operation == OperationCode.GET_DEVICE_INFO) {
                    infoPhase = phase
                    if (silentInfo || phase != 1) continue
                }
                require(phase == 1)
                when (operation) {
                    OperationCode.GET_DEVICE_INFO -> data(command.getOutputStream(), transaction, deviceInfo())
                    OperationCode.GET_STORAGE_IDS -> data(command.getOutputStream(), transaction, u32Array(1))
                    OperationCode.GET_OBJECT_HANDLES -> data(command.getOutputStream(), transaction, u32Array(42))
                    OperationCode.GET_OBJECT_INFO -> data(command.getOutputStream(), transaction, objectInfo(objectBytes.size))
                    OperationCode.GET_THUMB -> data(command.getOutputStream(), transaction, byteArrayOf(1, 2, 3, 4))
                    OperationCode.GET_OBJECT -> if (denyObject) response(command.getOutputStream(), transaction, ResponseCode.ACCESS_DENIED) else data(command.getOutputStream(), transaction, objectBytes, 16 * 1024)
                    else -> response(command.getOutputStream(), transaction, ResponseCode.OK)
                }
            }
        } catch (_: Exception) {
            event.close()
            command.close()
        }
    }

    private fun data(output: java.io.OutputStream, transaction: Int, bytes: ByteArray, chunkSize: Int = Int.MAX_VALUE) {
        Wire.write(output, PacketType.START_DATA, ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putInt(transaction).putLong(bytes.size.toLong()).array())
        if (bytes.isEmpty()) Wire.write(output, PacketType.END_DATA, Wire.le(transaction))
        else {
            var offset = 0
            while (offset < bytes.size) {
                val count = minOf(chunkSize, bytes.size - offset)
                val type = if (offset + count == bytes.size) PacketType.END_DATA else PacketType.DATA
                Wire.write(output, type, Wire.le(transaction) + bytes.copyOfRange(offset, offset + count))
                offset += count
            }
        }
        response(output, transaction, ResponseCode.OK)
    }

    private fun response(output: java.io.OutputStream, transaction: Int, code: Int) {
        Wire.write(output, PacketType.OPERATION_RESPONSE, ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN).putShort(code.toShort()).putInt(transaction).array())
    }

    private fun deviceInfo(): ByteArray = ByteArrayOutputStream().apply {
        le16(100); le32(6); le16(100); ptpString(""); le16(0)
        repeat(5) { le32(0) }
        ptpString("Nikon"); ptpString("D5600"); ptpString("1.0"); ptpString("MOCK-001")
    }.toByteArray()

    private fun objectInfo(size: Int): ByteArray = ByteArrayOutputStream().apply {
        le32(1); le16(0x3801); le16(0); le32(size)
        le16(0); repeat(7) { le32(0) }; le16(0); le32(0); le32(0)
        ptpString("DSC_0001.JPG"); ptpString("20261220T120000"); ptpString(""); ptpString("")
    }.toByteArray()

    private fun u32Array(vararg values: Int) = ByteArrayOutputStream().apply { le32(values.size); values.forEach { le32(it) } }.toByteArray()
    private fun ByteArrayOutputStream.le16(value: Int) = write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(value.toShort()).array())
    private fun ByteArrayOutputStream.le32(value: Int) = write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
    private fun ByteArrayOutputStream.ptpString(value: String) {
        if (value.isEmpty()) write(0) else {
            write(value.length + 1)
            write(value.toByteArray(Charsets.UTF_16LE))
            write(byteArrayOf(0, 0))
        }
    }

    override fun close() {
        server.close()
        worker.join(2_000)
    }
}

