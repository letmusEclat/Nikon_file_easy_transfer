package com.nikoneasy.ptpip

import kotlinx.coroutines.flow.SharedFlow
import java.io.OutputStream
import javax.net.SocketFactory

interface PtpIpClient {
    val events: SharedFlow<CameraEvent>
    suspend fun connect(
        host: String = "192.168.1.1",
        port: Int = 15740,
        clientName: String = "Nikon Easy Transfer",
        socketFactory: SocketFactory = SocketFactory.getDefault()
    ): DeviceSummary
    suspend fun storageIds(): List<UInt>
    suspend fun listObjects(storageId: UInt, offset: Int = 0, limit: Int = Int.MAX_VALUE): List<CameraObject>
    suspend fun getThumbnail(handle: UInt): ByteArray
    suspend fun downloadObject(handle: UInt, output: OutputStream, expectedSize: Long? = null, onProgress: (Long, Long) -> Unit = { _, _ -> })
    fun cancelCurrentTransfer()
    suspend fun disconnect()
}

