package com.nikoneasy.transfer

import android.os.SystemClock
import com.nikoneasy.ptpip.CameraEvent
import com.nikoneasy.ptpip.DefaultPtpIpClient
import com.nikoneasy.ptpip.DeviceSummary
import com.nikoneasy.ptpip.PtpException
import com.nikoneasy.ptpip.isSessionFailure
import com.nikoneasy.transfer.wifi.CameraWifiConnector
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

enum class ConnectionStatus { IDLE, SEARCHING_WIFI, HANDSHAKING, CONNECTED, RECONNECTING, DISCONNECTED, ERROR }

internal val ConnectionStatus.connecting: Boolean
    get() = this == ConnectionStatus.SEARCHING_WIFI || this == ConnectionStatus.HANDSHAKING ||
        this == ConnectionStatus.RECONNECTING

data class Link(
    val status: ConnectionStatus = ConnectionStatus.IDLE,
    val message: String = "Configura la red Wi-Fi de tu cámara",
    val device: DeviceSummary? = null,
    val generation: Long = 0
)

/** One owner on Main for both the gallery and the foreground download queue. */
class CameraSession(private val wifi: CameraWifiConnector, private val client: DefaultPtpIpClient) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val link = MutableStateFlow(Link())
    val state = link.asStateFlow()
    private var connection: Job? = null
    private var cleanup: Job? = null
    private var settings = CameraSettings()
    private var retries = 0
    private var connectedAt = 0L
    var appVisible = false

    init {
        wifi.onLost = {
            client.cancelCurrentTransfer()
            recover(link.value.generation)
        }
        // The D5600 closed the event socket ~30 s after the last reply.
        scope.launch {
            link.collectLatest { current ->
                if (current.status != ConnectionStatus.CONNECTED) return@collectLatest
                while (isActive) {
                    delay(5_000)
                    if (!appVisible) continue
                    try {
                        if (client.keepAliveIfIdle()) ConnectionLog.add("Sesión activa · consulta de mantenimiento")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ConnectionLog.failure("Mantenimiento de sesión", e)
                        if (e.isSessionFailure) {
                            recover(current.generation)
                            break
                        }
                    }
                }
            }
        }
        scope.launch {
            client.events.collect {
                if (it == CameraEvent.ConnectionLost && !client.hasEventChannel) {
                    recover(link.value.generation)
                }
            }
        }
    }

    fun updatePolicy(value: CameraSettings) {
        settings = settings.copy(autoReconnect = value.autoReconnect, reconnectAttempts = value.reconnectAttempts)
    }

    fun connect(value: CameraSettings) {
        if (connection?.isActive == true || link.value.status == ConnectionStatus.CONNECTED) return
        if (value.ssid.isBlank()) {
            link.value = Link(ConnectionStatus.ERROR, "Escribe el nombre de la red de la cámara")
            return
        }
        settings = value
        retries = 0
        ConnectionLog.add("Nuevo intento de conexión")
        begin(false)
    }

    fun recover(generation: Long) {
        if (link.value.status != ConnectionStatus.CONNECTED || generation != link.value.generation) return
        if (SystemClock.elapsedRealtime() - connectedAt > 60_000) retries = 0
        client.cancelCurrentTransfer()
        begin(true)
    }

    private fun begin(recovering: Boolean) {
        val generation = link.value.generation + 1
        val previous = link.value.device
        val pendingCleanup = cleanup
        link.value = Link(if (recovering) ConnectionStatus.RECONNECTING else ConnectionStatus.SEARCHING_WIFI,
            if (recovering) "Restableciendo la conexión…" else "Buscando la cámara…", previous, generation)
        // A coroutine timeout alone cannot interrupt a socket blocked inside connect/read.
        val deadline = scope.launch {
            delay(60_000)
            val current = link.value
            if (current.generation == generation && current.status.connecting) {
                ConnectionLog.add("Tiempo de conexión agotado · ${current.status}")
                stop(ConnectionStatus.ERROR, "La cámara no respondió en 60 s. Reactiva su Wi-Fi y vuelve a buscar.")
            }
        }
        connection = scope.launch {
            pendingCleanup?.join()
            var retry = recovering
            var message = "Se perdió la conexión"
            while (isActive) {
                if (retry) {
                    client.disconnect()
                    if (!settings.autoReconnect || retries >= settings.reconnectAttempts) break
                    retries++
                    val stage = if (wifi.currentFactory != null) "sesión PTP" else "red Wi-Fi"
                    val progress = "Recuperando $stage ($retries/${settings.reconnectAttempts})"
                    ConnectionLog.add(progress)
                    link.value = link.value.copy(status = ConnectionStatus.RECONNECTING, message = progress)
                    delay(1500L * retries)
                }
                var requestingWifi = false
                try {
                    val sockets = wifi.currentFactory ?: run {
                        requestingWifi = true
                        ConnectionLog.add("Solicitando Wi-Fi")
                        wifi.connect(settings.ssid, settings.password).also { requestingWifi = false }
                    }
                    ConnectionLog.add(if (retry) "Reinicio PTP con red disponible" else "Red Wi-Fi disponible")
                    link.value = link.value.copy(status = ConnectionStatus.HANDSHAKING, message = "Iniciando sesión PTP/IP…")
                    val device = client.connect(socketFactory = sockets)
                    ensureActive()
                    if (wifi.currentFactory == null || !client.hasEventChannel) throw java.io.EOFException()
                    connectedAt = SystemClock.elapsedRealtime()
                    ConnectionLog.add("Sesión PTP establecida")
                    link.value = Link(ConnectionStatus.CONNECTED, "${device.manufacturer} ${device.model}".trim(), device, generation)
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ensureActive()
                    ConnectionLog.failure(if (requestingWifi) "Solicitud Wi-Fi" else "Inicio PTP", e)
                    message = if (requestingWifi) "No se pudo unir a la red de la cámara"
                        else "No se pudo abrir la sesión PTP (${e.javaClass.simpleName})"
                    // Android also reports an unavailable network when its dialog is dismissed.
                    // Never reopen that prompt without another explicit request from the user.
                    if (requestingWifi) break
                    if (!e.isSessionFailure && (e as? PtpException)?.responseCode != 0x2019) break
                    retry = true
                }
            }
            ensureActive()
            wifi.disconnect()
            client.disconnect()
            link.value = link.value.copy(status = ConnectionStatus.ERROR, message = message)
        }.also { job -> job.invokeOnCompletion { deadline.cancel() } }
    }

    fun disconnect() {
        ConnectionLog.add(if (link.value.status.connecting) "Búsqueda cancelada" else "Desconexión manual")
        stop(ConnectionStatus.DISCONNECTED, "Desconectada")
    }

    private fun stop(status: ConnectionStatus, message: String) {
        val previous = connection
        val interrupt = previous?.isActive == true || client.busy
        connection = null
        link.value = Link(status, message, generation = link.value.generation + 1)
        previous?.cancel()
        // Allow Back immediately. A new attempt will wait for these sockets only,
        // without being silently discarded while the old session is closing.
        val pendingCleanup = cleanup
        cleanup = scope.launch(Dispatchers.Main) {
            pendingCleanup?.join()
            if (interrupt) {
                wifi.disconnect()
                withContext(Dispatchers.IO) { client.cancelCurrentTransfer() }
            }
            previous?.join()
            client.disconnect()
            if (!interrupt) wifi.disconnect()
        }
    }

    suspend fun disconnectAndWait() {
        disconnect()
        cleanup?.join()
    }
}
