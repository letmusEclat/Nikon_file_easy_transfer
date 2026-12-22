package com.nikoneasy.transfer.wifi

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Handler
import android.os.Looper
import com.nikoneasy.transfer.ConnectionLog
import kotlinx.coroutines.suspendCancellableCoroutine
import javax.net.SocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CameraWifiConnector(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var network: Network? = null
    val currentFactory: SocketFactory? get() = network?.socketFactory
    var onLost: (() -> Unit)? = null

    suspend fun connect(ssid: String, passphrase: String): SocketFactory = suspendCancellableCoroutine { continuation ->
        disconnect()
        val specifier = WifiNetworkSpecifier.Builder().setSsid(ssid).apply {
            if (passphrase.isNotBlank()) setWpa2Passphrase(passphrase)
        }.build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(specifier)
            .build()
        val newCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(value: Network) {
                if (callback !== this || !continuation.isActive) return
                network = value
                if (!manager.bindProcessToNetwork(value)) {
                    network = null
                    ConnectionLog.add("Wi-Fi: Android rechazó la vinculación del proceso")
                    continuation.resumeWithException(IllegalStateException("Android rechazó el enlace Wi-Fi"))
                    return
                }
                continuation.resume(value.socketFactory)
            }

            override fun onLinkPropertiesChanged(value: Network, link: android.net.LinkProperties) {
                if (callback !== this || network != value) return
                val gateway = link.routes.firstOrNull { it.isDefaultRoute && it.gateway is java.net.Inet4Address }?.gateway
                ConnectionLog.add("Wi-Fi ${link.interfaceName} · puerta de enlace ${gateway?.hostAddress ?: "sin datos"}")
            }

            override fun onUnavailable() {
                if (callback !== this) return
                ConnectionLog.add("Wi-Fi: solicitud no disponible o vencida")
                if (continuation.isActive) continuation.resumeWithException(IllegalStateException("No se pudo unir a la red de la cámara"))
            }

            override fun onLost(value: Network) {
                if (callback === this && network == value) {
                    network = null
                    manager.bindProcessToNetwork(null)
                    ConnectionLog.add("Wi-Fi: Android notificó pérdida del enlace")
                    onLost?.invoke()
                }
            }
        }
        callback = newCallback
        manager.requestNetwork(request, newCallback, main, 30_000)
        continuation.invokeOnCancellation { main.post { if (callback === newCallback) disconnect() } }
    }

    fun disconnect() {
        callback?.let { runCatching { manager.unregisterNetworkCallback(it) } }
        callback = null
        network = null
        manager.bindProcessToNetwork(null)
    }
}

