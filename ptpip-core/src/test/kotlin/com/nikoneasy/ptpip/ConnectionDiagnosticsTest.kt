package com.nikoneasy.ptpip

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable

// Independent loopback peer. Do not reuse the production frame reader or writer.
private fun words(vararg values: Int) = ByteBuffer.allocate(4 * values.size)
    .order(LITTLE_ENDIAN).apply { values.forEach { putInt(it) } }.array()

private fun shortLE(value: Int) = byteArrayOf(value.toByte(), (value shr 8).toByte())

private fun Socket.readFrame(type: Int): ByteBuffer {
    val input = DataInputStream(getInputStream())
    val size = Integer.reverseBytes(input.readInt())
    assertEquals(type, Integer.reverseBytes(input.readInt()))
    require(size in 8..4096)
    return ByteBuffer.wrap(ByteArray(size - 8).also { input.readFully(it) }).order(LITTLE_ENDIAN)
}

private fun Socket.send(type: Int, body: ByteArray = byteArrayOf()) {
    getOutputStream().write(words(8 + body.size, type) + body)
}

private class Peer(val cmd: Socket, val events: Socket) {
    fun request(op: Int, tx: Int) {
        val payload = cmd.readFrame(6)
        assertEquals(1, payload.int)
        assertEquals(op, payload.short.toInt() and 65535)
        assertEquals(tx, payload.int)
        if (op == 0x1002) assertEquals(1, payload.int)
    }

    fun response(tx: Int, code: Int = 0x2001) = cmd.send(7, shortLE(code) + words(tx))

    fun data(tx: Int, bytes: ByteArray, size: Int = bytes.size) {
        cmd.send(9, words(tx, size, 0))
        cmd.send(12, words(tx) + bytes)
        response(tx)
    }

    fun session() {
        request(0x1002, 0)
        response(0)
        request(0x1001, 1)
        // Minimal DeviceInfo including five empty capability arrays and four strings.
        data(1, shortLE(100) + words(6) + shortLE(100) + ByteArray(27))
    }
}

private fun exchange(
    timeout: Int = 2000,
    script: suspend Peer.() -> Unit,
    checkClient: suspend (DefaultPtpIpClient, Int) -> Unit
) = runBlocking {
    val client = DefaultPtpIpClient(readTimeoutMs = timeout)
    ServerSocket(0, 2, InetAddress.getByName("127.0.0.1")).use { server ->
        server.soTimeout = 4000
        val peer = async(Dispatchers.IO) {
            server.accept().use { cmd ->
                cmd.soTimeout = maxOf(5000, timeout + 3000)
                cmd.readFrame(1)
                cmd.send(2, words(7) + ByteArray(18) + words(0x10000))
                server.accept().use { events ->
                    events.soTimeout = 3000
                    assertEquals(7, events.readFrame(3).int)
                    events.send(4)
                    Peer(cmd, events).script()
                }
            }
        }
        try {
            checkClient(client, server.localPort)
            peer.await()
        } finally {
            client.cancelCurrentTransfer()
            withContext(NonCancellable) { client.disconnect() }
        }
    }
}

class ConnectionDiagnosticsTest {
    @Test fun eofAtOpenSession() = exchange(script = {
        request(0x1002, 0)
        cmd.shutdownOutput()
    }) { client, port ->
        assertFailsWith<EOFException> { client.connect("127.0.0.1", port) }
        Unit
    }

    @Test fun alreadyOpenIsDifferentFromEof() = exchange(script = {
        request(0x1002, 0)
        response(0, 0x201e)
    }) { client, port ->
        val e = assertFailsWith<PtpException> { client.connect("127.0.0.1", port) }
        assertEquals(0x201e, e.responseCode)
    }

    @Test fun mismatchedTransaction() = exchange(script = {
        request(0x1002, 0)
        response(42)
    }) { client, port ->
        val e = assertFailsWith<PtpException> { client.connect("127.0.0.1", port) }
        assertTrue(e.message.orEmpty().contains("transaction 42"))
    }

    @Test fun deviceBusyOnCardRead() = exchange(script = {
        session()
        request(0x1004, 2)
        response(2, 0x2019)
    }) { client, port ->
        client.connect("127.0.0.1", port)
        val e = assertFailsWith<PtpException> { client.storageIds() }
        assertEquals(0x2019, e.responseCode)
    }

    @Test fun allMetadataButMissingFinalResponse() = exchange(script = {
        session()
        request(0x1008, 2)
        cmd.send(9, words(2, 146, 0))
        cmd.send(12, words(2) + ByteArray(146))
        cmd.shutdownOutput()
    }) { client, port ->
        client.connect("127.0.0.1", port)
        assertFailsWith<EOFException> { client.metadata(13u) }
        Unit
    }

    @Test fun interruptedObject() = exchange(script = {
        session()
        request(0x1009, 2)
        cmd.send(9, words(2, 1024, 0))
        cmd.getOutputStream().write(words(1036, 12, 2) + ByteArray(512))
        cmd.shutdownOutput()
    }) { client, port ->
        client.connect("127.0.0.1", port)
        val sink = ByteArrayOutputStream()
        assertFailsWith<PtpException> { client.downloadObject(42u, sink, 1024) }
        assertEquals(512, sink.size())
    }

    @Test fun wrongExpectedSize() = exchange(script = {
        session()
        request(0x1009, 2)
        data(2, ByteArray(512))
    }) { client, port ->
        client.connect("127.0.0.1", port)
        val e = assertFailsWith<PtpException> {
            client.downloadObject(42u, OutputStream.nullOutputStream(), 1024)
        }
        assertTrue(e.message.orEmpty().contains("512 of 1024"))
    }

    @Test fun rawSizedSinglePacket() = exchange(script = {
        session()
        request(0x1009, 2)
        val block = ByteArray(65536)
        val length = 512 * block.size
        cmd.send(9, words(2, length, 0))
        cmd.getOutputStream().write(words(12 + length, 12, 2))
        repeat(512) { cmd.getOutputStream().write(block) }
        response(2)
    }) { client, port ->
        client.connect("127.0.0.1", port)
        var sum = 0L
        val sink = object : OutputStream() {
            override fun write(b: Int) = error("unexpected single byte")
            override fun write(b: ByteArray, off: Int, len: Int) {
                assertTrue(len in 1..65536)
                sum += len
            }
        }
        client.downloadObject(42u, sink, 33554432)
        assertEquals(33554432L, sum)
    }

    @Test fun delayedOpenStillSucceeds() = exchange(timeout = 15000, script = {
        request(0x1002, 0)
        delay(10070)
        response(0)
        request(0x1001, 1)
        data(1, shortLE(100) + words(6) + shortLE(100) + ByteArray(27))
    }) { client, port ->
        client.connect("127.0.0.1", port)
        Unit
    }

    @Test fun cardIndexWith6030Handles() = exchange(script = {
        session()
        request(0x1007, 2)
        val payload = words(6030, *(1..6030).toList().toIntArray())
        cmd.send(9, words(2, payload.size, 0))
        cmd.send(10, words(2) + payload.copyOfRange(0, 777))
        cmd.send(12, words(2) + payload.copyOfRange(777, payload.size))
        response(2)
    }) { client, port ->
        client.connect("127.0.0.1", port)
        assertEquals((1u..6030u).toList(), client.handles(1u))
    }

    @Test fun idleCommandChannelStillWorks() = exchange(timeout = 500, script = {
        session()
        request(0x1004, 2)
        data(2, words(1, 1))
    }) { client, port ->
        client.connect("127.0.0.1", port)
        delay(900)
        assertEquals(listOf(1u), client.storageIds())
    }

    @Test fun eventsArriveWhileCommandsRun() = exchange(script = {
        session()
        request(0x1004, 2)
        events.send(8, shortLE(0x4002) + words(-1, 42))
        data(2, words(1, 1))
    }) { client, port ->
        client.connect("127.0.0.1", port)
        coroutineScope {
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                withTimeout(2000) { client.events.first() }
            }
            assertEquals(listOf(1u), client.storageIds())
            assertEquals(CameraEvent.ObjectAdded(42u), first.await())
        }
    }

    @Test fun pauseDuringCardRead() = exchange(timeout = 500, script = {
        session()
        request(0x1004, 2)
        cmd.send(9, words(2, 8, 0))
        delay(900)
    }) { client, port ->
        client.connect("127.0.0.1", port)
        assertFailsWith<SocketTimeoutException> { client.storageIds() }
        Unit
    }
}

// Explicit diagnostic run: check unresolved hypotheses against the current client.
// These tests express the desired behavior, not a requirement to preserve a bug.
@EnabledIfEnvironmentVariable(named = "NIKON_DIAGNOSTICS", matches = "1")
class SessionProbesTest {
    @Test fun quietEventChannelShouldNotReportConnectionLost() = exchange(timeout = 15000, script = {
        session()
        request(0x1004, 2)
        data(2, words(1, 1))
    }) { client, port ->
        client.connect("127.0.0.1", port)
        val event = withTimeoutOrNull(16500) { client.events.first() }
        assertEquals(listOf(1u), client.storageIds())
        assertNull(event, "Command channel still answers after event inactivity")
    }

    @Test fun probeWhileOpeningSession() = probe(true)
    @Test fun probeAfterSession() = probe(false)

    private fun probe(duringOpen: Boolean) {
        var reply: Int? = null
        exchange(script = {
            if (!duringOpen) session()
            events.soTimeout = 600
            events.send(13)
            reply = try {
                val input = DataInputStream(events.getInputStream())
                assertEquals(8, Integer.reverseBytes(input.readInt()))
                Integer.reverseBytes(input.readInt())
            } catch (_: SocketTimeoutException) {
                null
            }
            if (duringOpen) session()
            request(0x1004, 2)
            data(2, words(1, 1))
        }) { client, port ->
            client.connect("127.0.0.1", port)
            assertEquals(listOf(1u), client.storageIds())
        }
        assertEquals(14, reply, "Expected ProbeResponse on event channel")
    }

    @Test fun inconsistentDeclaredSizeWithoutExternalSize() = exchange(script = {
        session()
        request(0x1009, 2)
        data(2, ByteArray(512), size = 1024)
    }) { client, port ->
        client.connect("127.0.0.1", port)
        assertFailsWith<PtpException> { client.downloadObject(42u, OutputStream.nullOutputStream()) }
        Unit
    }
}
