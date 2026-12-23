package com.nikoneasy.ptpip

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.SocketFactory

class DefaultPtpIpClient(
    private val connectTimeoutMs: Int = 8_000,
    private val readTimeoutMs: Int = 15_000,
    private val transferBufferSize: Int = 64 * 1024,
    private val report: (String) -> Unit = {}
) : PtpIpClient {
    private val mutex = Mutex()
    private val mutableEvents = MutableSharedFlow<CameraEvent>(extraBufferCapacity = 16)
    override val events: SharedFlow<CameraEvent> = mutableEvents
    @Volatile private var command: Socket? = null
    @Volatile private var event: Socket? = null
    @Volatile private var opening: Socket? = null
    val hasEventChannel get() = event?.isClosed == false
    val busy get() = mutex.isLocked
    private val guid = uuidBytes(UUID.randomUUID())
    private var scope: CoroutineScope? = null
    private var transactionId = 0
    private var lastResponseNs = 0L
    private var operations = emptySet<Int>()
    private var imageFormats = emptySet<Int>()
    private val ratingProperties = mutableMapOf<Int, Boolean>()
    private val ratings = mutableMapOf<UInt, Int?>()
    private val cancelled = AtomicBoolean(false)

    override suspend fun connect(host: String, port: Int, clientName: String, socketFactory: SocketFactory): DeviceSummary = mutex.withLock {
        disconnectInternal()
        withContext(Dispatchers.IO) {
            try {
                cancelled.set(false)
                ratingProperties.clear()
                ratings.clear()
                val cmd = openSocket(socketFactory, host, port, "Comandos")
                command = cmd
                currentCoroutineContext().ensureActive()
                report("Comandos TCP conectado. Esperando InitCommandAck")
                Wire.write(cmd.getOutputStream(), PacketType.INIT_COMMAND_REQUEST, guid + Wire.utf16z(clientName) + Wire.le(0x00010000))
                val ack = Wire.read(cmd.getInputStream())
                if (ack.type != PacketType.INIT_COMMAND_ACK || ack.payload.size < 4) throw PtpException("Camera rejected command channel")
                val connectionNumber = ByteBuffer.wrap(ack.payload).order(ByteOrder.LITTLE_ENDIAN).int

                val evt = openSocket(socketFactory, host, port, "Eventos")
                event = evt
                currentCoroutineContext().ensureActive()
                report("Eventos TCP conectado. Esperando InitEventAck")
                Wire.write(evt.getOutputStream(), PacketType.INIT_EVENT_REQUEST, Wire.le(connectionNumber))
                if (Wire.read(evt.getInputStream()).type != PacketType.INIT_EVENT_ACK) throw PtpException("Camera rejected event channel")

                // A quiet event channel is normal. Closing the socket wakes the reader.
                evt.soTimeout = 0
                startEventReader()
                transactionId = -1
                report("Abriendo sesión PTP")
                operation(OperationCode.OPEN_SESSION, listOf(1u), null)
                report("Leyendo información de la cámara")
                val info = parseDeviceInfo(operation(OperationCode.GET_DEVICE_INFO, emptyList(), ByteArrayOutputStream()).data)
                info
            } catch (error: Exception) {
                disconnectInternal()
                throw error
            }
        }
    }

    override suspend fun storageIds(): List<UInt> = mutex.withLock {
        parseU32Array(operation(OperationCode.GET_STORAGE_IDS, emptyList(), ByteArrayOutputStream()).data)
    }

    /** Never queue a heartbeat behind a photo, or write to a busy command socket. */
    suspend fun keepAliveIfIdle(): Boolean {
        if (!mutex.tryLock()) return false
        try {
            if (System.nanoTime() - lastResponseNs < 10_000_000_000L) return false
            parseU32Array(operation(OperationCode.GET_STORAGE_IDS, emptyList(), ByteArrayOutputStream()).data)
            return true
        } finally {
            mutex.unlock()
        }
    }

    suspend fun handles(storageId: UInt, kind: ObjectKind? = null) = mutex.withLock {
        suspend fun query(format: UInt) = parseU32Array(operation(OperationCode.GET_OBJECT_HANDLES,
            listOf(storageId, format, 0u), ByteArrayOutputStream()).data)
        // D5600 reports QuickTime for MOV and Undefined for NEF. Validate names again in the catalog.
        val formats = when (kind) {
            ObjectKind.JPEG -> listOf(0x3801)
            ObjectKind.VIDEO -> listOf(0x300d, 0xb982, 0x300b, 0xb980).filter { it in imageFormats }
            ObjectKind.RAW -> listOf(0x3000, 0x3800).filter { it in imageFormats }
            else -> emptyList()
        }
        if (formats.isEmpty()) return@withLock query(0u)
        try {
            val groups = formats.map { format ->
                query(format.toUInt()).also {
                    report("Índice PTP · formato 0x${format.toString(16)} · ${it.size} identificadores")
                }
            }.filter { it.isNotEmpty() }
            when (groups.size) {
                0 -> emptyList()
                1 -> groups.first()
                else -> {
                    // Reuse card order across formats without fetching each object's metadata.
                    val candidates = groups.flatten().toHashSet()
                    query(0u).filter { it in candidates }
                }
            }
        } catch (e: PtpException) {
            if (e.isSessionFailure || e.responseCode == 0x2019) throw e
            report("Índice $kind no disponible · filtrado local por bloques")
            query(0u)
        }
    }

    suspend fun metadata(handle: UInt) = mutex.withLock {
        parseObjectInfo(handle, operation(OperationCode.GET_OBJECT_INFO, listOf(handle), ByteArrayOutputStream()).data)
    }

    val canReadRatings get() = OperationCode.GET_PARTIAL_OBJECT in operations ||
        OperationCode.GET_OBJECT_PROP_VALUE in operations

    suspend fun rating(item: CameraObject): Int? = mutex.withLock {
        if (item.handle in ratings) return@withLock ratings[item.handle]
        suspend fun optional(block: suspend () -> Int?): Int? = try {
            block()
        } catch (e: PtpException) {
            if (e.isSessionFailure) throw e
            null
        }
        var result: Int? = null
        if (OperationCode.GET_PARTIAL_OBJECT in operations && item.kind != ObjectKind.VIDEO) {
            result = optional {
                withContext(Dispatchers.IO) {
                    PhotoRating(item.size) { offset, count ->
                        operation(OperationCode.GET_PARTIAL_OBJECT,
                            listOf(item.handle, offset.toUInt(), count.toUInt()), ByteArrayOutputStream()).data
                    }.value()
                }
            }
        }
        if (result == null && OperationCode.GET_OBJECT_PROP_VALUE in operations) {
            result = optional { propertyRating(item) }
        }
        ratings[item.handle] = result
        result
    }

    private suspend fun propertyRating(item: CameraObject): Int? {
        val property = 0xdc8a
        val format = item.formatCode
        if (format !in ratingProperties && OperationCode.GET_OBJECT_PROPS_SUPPORTED in operations) {
            val values = operation(OperationCode.GET_OBJECT_PROPS_SUPPORTED, listOf(format.toUInt()), ByteArrayOutputStream()).data
            if (values.size < 4) return null
            val reader = LeReader(values)
            val count = reader.i32()
            if (count !in 0..(values.size - 4) / 2) return null
            ratingProperties[format] = (0 until count).any { reader.u16() == property }
        }
        if (ratingProperties[format] == false) return null
        val data = operation(OperationCode.GET_OBJECT_PROP_VALUE, listOf(item.handle, property.toUInt()), ByteArrayOutputStream()).data
        return if (data.size == 2) PhotoRating.percent(LeReader(data).u16()) else null
    }

    override suspend fun listObjects(storageId: UInt, offset: Int, limit: Int) =
        handles(storageId).drop(offset).take(limit).map { metadata(it) }.filter { it.isMedia }

    override suspend fun getThumbnail(handle: UInt): ByteArray = mutex.withLock {
        val output = ByteArrayOutputStream()
        operation(OperationCode.GET_THUMB, listOf(handle), output).data
    }

    /** Return the outer TIFF orientation, or null when the user has closed the viewer. */
    suspend fun copyPreview(
        item: CameraObject, output: OutputStream, active: () -> Boolean, progress: (Int) -> Unit
    ): Int? {
        require(item.kind == ObjectKind.JPEG || item.kind == ObjectKind.RAW)
        if (!active()) return null
        check(metadata(item.handle) == item) { "El archivo cambió" }
        if (OperationCode.GET_PARTIAL_OBJECT !in operations) {
            check(item.kind == ObjectKind.JPEG && active())
            downloadObject(item.handle, output, item.size) { done, total -> progress((done * 100 / total).toInt()) }
            return 1
        }
        val frame = if (item.kind == ObjectKind.RAW) {
            findNefPreview(item.size) { offset, count ->
                mutex.withLock {
                    if (!active()) return@withLock byteArrayOf()
                    operation(OperationCode.GET_PARTIAL_OBJECT,
                        listOf(item.handle, offset.toUInt(), count.toUInt()), ByteArrayOutputStream()).data
                }
            } ?: error("El NEF no ofrece una vista previa JPEG")
        } else NefPreview(0, item.size, 1)
        var copied = 0L
        while (copied < frame.size) {
            // Finish one packet before honoring a close. The PTP stream stays synchronized.
            val length = minOf(512L * 1024, frame.size - copied)
            val result = mutex.withLock {
                if (!active()) return null
                operation(OperationCode.GET_PARTIAL_OBJECT,
                    listOf(item.handle, (frame.offset + copied).toUInt(), length.toUInt()), output)
            }
            check(result.bytesWritten in 1..length) { "Vista previa incompleta" }
            copied += result.bytesWritten
            progress((copied * 100 / frame.size).toInt())
        }
        return frame.orientation
    }

    override suspend fun downloadObject(handle: UInt, output: OutputStream, expectedSize: Long?, onProgress: (Long, Long) -> Unit) = mutex.withLock {
        cancelled.set(false)
        val result = operation(OperationCode.GET_OBJECT, listOf(handle), output, expectedSize, onProgress)
        if (expectedSize != null && result.bytesWritten != expectedSize) {
            throw PtpException("Incomplete object: ${result.bytesWritten} of $expectedSize bytes")
        }
    }

    override fun cancelCurrentTransfer() {
        cancelled.set(true)
        runCatching { opening?.close() }
        runCatching { command?.close() }
        runCatching { event?.close() }
    }

    override suspend fun disconnect() = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (command?.isConnected == true && !command!!.isClosed) {
                runCatching {
                    command?.soTimeout = 2000
                    operation(OperationCode.CLOSE_SESSION, emptyList(), null)
                }
            }
            disconnectInternal()
        }
    }

    private suspend fun openSocket(factory: SocketFactory, host: String, port: Int, channel: String): Socket {
        // The owner retries the whole session, including both channels.
        currentCoroutineContext().ensureActive()
        report("$channel TCP $host:$port")
        val socket = factory.createSocket()
        opening = socket
        try {
            currentCoroutineContext().ensureActive()
            if (cancelled.get()) throw java.net.SocketException("Socket closed")
            socket.soTimeout = readTimeoutMs
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            currentCoroutineContext().ensureActive()
            return socket
        } catch (e: Exception) {
            runCatching { socket.close() }
            report("$channel: ${e.javaClass.simpleName} · origen ${socket.localAddress?.hostAddress ?: "sin asignar"}")
            throw e
        } finally {
            opening = null
        }
    }

    private data class OperationResult(val data: ByteArray = byteArrayOf(), val bytesWritten: Long = 0)

    private suspend fun operation(
        code: Int,
        params: List<UInt>,
        output: OutputStream?,
        expectedSize: Long? = null,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): OperationResult = try {
        withContext(Dispatchers.IO) { exchange(code, params, output, expectedSize, onProgress) }
    } catch (e: Exception) {
        // An interrupted frame cannot be reused for a subsequent transaction.
        if (e !is PtpException || e.responseCode == null) disconnectInternal()
        if (e is PtpException && e.responseCode == null) report("PTP: ${e.message}")
        throw e
    }

    private suspend fun exchange(
        code: Int, params: List<UInt>, output: OutputStream?, expectedSize: Long?,
        onProgress: (Long, Long) -> Unit
    ): OperationResult {
        val socket = command ?: throw PtpException("Not connected")
        if (code == OperationCode.GET_OBJECT_INFO || code == OperationCode.GET_THUMB) {
            kotlinx.coroutines.delay(45)
        }
        val id = ++transactionId
        // None of our operations sends an outbound data payload. Nikon reads use phase 1.
        val dataPhase = 1
        val tag = "PTP 0x${code.toString(16)} tx=$id"
        val payload = ByteBuffer.allocate(10 + params.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(dataPhase).putShort(code.toShort()).putInt(id).apply { params.forEach { putInt(it.toInt()) } }.array()
        Wire.write(socket.getOutputStream(), PacketType.OPERATION_REQUEST, payload)
        report("→ $tag dataPhase=$dataPhase bytes=${payload.size + 8}")
        val limit = when (code) {
            OperationCode.GET_OBJECT -> expectedSize ?: 0xffffffffL
            OperationCode.GET_THUMB -> 2L * 1024 * 1024
            OperationCode.GET_PARTIAL_OBJECT -> minOf(512L * 1024, params.last().toLong())
            OperationCode.GET_OBJECT_HANDLES -> 4L + 4L * 250_000
            else -> 64L * 1024
        }
        var written = 0L
        var packets = 0
        val buffer by lazy { ByteArray(transferBufferSize) }
        var total = -1L
        var started = false
        var ended = false
        while (true) {
            currentCoroutineContext().ensureActive()
            if (cancelled.get()) throw java.net.SocketException("Socket closed")
            val input = socket.getInputStream()
            val header = Wire.readHeader(input)
            if (header.type != PacketType.DATA || packets == 0) {
                report("← $tag tipo=${header.type} bytes=${header.length}")
            }
            when (header.type) {
                PacketType.START_DATA -> {
                    if (started || output == null) throw PtpException("Unexpected StartData")
                    started = true
                    val body = input.readExact(12)
                    val p = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                    if (p.int != id) throw PtpException("Unexpected StartData transaction")
                    total = p.long
                    if (total >= 0 && expectedSize != null && total != expectedSize) {
                        throw PtpException("Unexpected object length: $total of $expectedSize bytes")
                    }
                    if (total !in -1L..limit) {
                        throw PtpException("Invalid StartData size $total, limit $limit")
                    }
                    report("← $tag StartData total=$total")
                }
                PacketType.DATA, PacketType.END_DATA -> {
                    var remaining = header.length - 12
                    if (!started || ended || output == null || written + remaining > limit ||
                        (total >= 0 && written + remaining > total)) throw PtpException("Invalid data sequence or size")
                    ended = header.type == PacketType.END_DATA
                    if (LeReader(input.readExact(4)).i32() != id) throw PtpException("Unexpected data transaction")
                    packets++
                    while (remaining > 0) {
                        currentCoroutineContext().ensureActive()
                        if (cancelled.get()) throw java.net.SocketException("Socket closed")
                        val count = input.read(buffer, 0, minOf(buffer.size, remaining))
                        if (count < 0) throw PtpException("Connection closed during transfer")
                        output.write(buffer, 0, count)
                        remaining -= count
                        written += count
                        onProgress(written, if (total < 0) expectedSize ?: -1L else total)
                    }
                }
                PacketType.OPERATION_RESPONSE -> {
                    val response = ByteBuffer.wrap(input.readExact(header.length - 8)).order(ByteOrder.LITTLE_ENDIAN)
                    val responseCode = response.short.toInt() and 0xFFFF
                    val responseTransaction = response.int
                    report("← $tag respuesta=0x${responseCode.toString(16)} txRecibida=$responseTransaction paquetes=$packets datos=$written")
                    if (responseTransaction != id) throw PtpException("Unexpected PTP transaction $responseTransaction (expected $id)")
                    lastResponseNs = System.nanoTime()
                    if (responseCode != ResponseCode.OK) throw PtpException("PTP operation 0x${code.toString(16)} failed: 0x${responseCode.toString(16)}", responseCode)
                    if (output != null && (!ended || (total >= 0 && total != written))) {
                        throw PtpException("Incomplete data: $written of $total bytes")
                    }
                    val data = if (code == OperationCode.GET_OBJECT) byteArrayOf()
                        else (output as? ByteArrayOutputStream)?.toByteArray() ?: byteArrayOf()
                    return OperationResult(data, written)
                }
                PacketType.PING -> Wire.write(socket.getOutputStream(), PacketType.PONG)
                PacketType.PONG -> Unit
                else -> throw PtpException("Unexpected packet type ${header.type}")
            }
        }
    }

    private fun startEventReader() {
        val eventSocket = event ?: return
        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = readerScope
        readerScope.launch {
            try {
                while (isActive) {
                    val packet = Wire.read(eventSocket.getInputStream())
                    if (packet.type == PacketType.PING) {
                        Wire.write(eventSocket.getOutputStream(), PacketType.PONG)
                        report("Eventos: ProbeResponse enviado")
                    }
                    if (packet.type == PacketType.EVENT && packet.payload.size >= 10) {
                        val p = ByteBuffer.wrap(packet.payload).order(ByteOrder.LITTLE_ENDIAN)
                        val code = p.short.toInt() and 0xFFFF
                        p.int
                        if (code == 0x4002 && p.remaining() >= 4) mutableEvents.tryEmit(CameraEvent.ObjectAdded(p.int.toUInt()))
                    }
                }
            } catch (e: Exception) {
                if (isActive && !cancelled.get() && eventSocket === event) {
                    runCatching { eventSocket.close() }
                    report("Canal de eventos cerrado · ${e.javaClass.simpleName}")
                    mutableEvents.emit(CameraEvent.ConnectionLost)
                }
            }
        }
    }

    private fun disconnectInternal() {
        scope?.cancel()
        scope = null
        event?.runCatching { close() }
        command?.runCatching { close() }
        event = null
        command = null
    }

    private fun parseDeviceInfo(data: ByteArray): DeviceSummary {
        val r = LeReader(data)
        r.u16(); r.i32(); r.u16(); r.ptpString(); r.u16()
        repeat(5) { section ->
            val count = r.i32()
            if (count !in 0..data.size / 2) throw PtpException("Invalid capability count")
            when (section) {
                0 -> operations = List(count) { r.u16() }.toSet()
                3 -> imageFormats = List(count) { r.u16() }.toSet()
                4 -> imageFormats = imageFormats + List(count) { r.u16() }
                else -> r.skip(count * 2)
            }
        }
        report("Lectura de estrellas · parcial=${OperationCode.GET_PARTIAL_OBJECT in operations} · propiedad=${OperationCode.GET_OBJECT_PROP_VALUE in operations}")
        return DeviceSummary(r.ptpString(), r.ptpString(), r.ptpString(), r.ptpString())
    }

    private fun parseU32Array(data: ByteArray): List<UInt> {
        if (data.size < 4) throw PtpException("Missing array count")
        val r = LeReader(data)
        val n = r.i32()
        if (n !in 0..250_000 || data.size != 4 + 4 * n) throw PtpException("Invalid array size: $n")
        return List(n) { r.u32() }
    }

    private fun parseObjectInfo(handle: UInt, data: ByteArray): CameraObject {
        val r = LeReader(data)
        val storage = r.u32()
        val format = r.u16()
        r.u16()
        val size = r.u32().toLong()
        r.skip(2 + 4 + 4 + 4 + 4 + 4 + 4 + 4 + 2 + 4 + 4)
        val fileName = r.ptpString()
        val captured = r.ptpString().ifBlank { r.ptpString() }
        return CameraObject(handle, storage, format, size, fileName, captured, kindFor(fileName, format))
    }

    private fun kindFor(name: String, format: Int): ObjectKind = when {
        format == 0x3801 || name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) -> ObjectKind.JPEG
        name.endsWith(".nef", true) -> ObjectKind.RAW
        name.endsWith(".mov", true) || name.endsWith(".mp4", true) -> ObjectKind.VIDEO
        else -> ObjectKind.OTHER
    }

    private fun uuidBytes(uuid: UUID): ByteArray = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
        .putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array()
}
