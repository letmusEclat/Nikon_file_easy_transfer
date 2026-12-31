package com.nikoneasy.transfer

import com.nikoneasy.transfer.nfc.ScanResult
import com.nikoneasy.transfer.service.TransferStage

internal enum class NfcStage(val message: String) {
    WAITING("Acércame a tu Nikon…"),
    DISABLED("¡Activa el NFC de tu celular!"),
    DETECTED("¡Encontré tu Nikon!"),
    CONNECTING("Estamos estableciendo la conexión…"),
    UNKNOWN("Esta etiqueta no parece ser de tu Nikon."),
    READ_ERROR("No pude leer tu Nikon. ¿Lo intentamos otra vez?"),
    TIMEOUT("No encontré tu cámara.");

    companion object {
        fun forScan(result: ScanResult?) = when (result) {
            null -> WAITING
            ScanResult.Disabled -> DISABLED
            is ScanResult.Found -> DETECTED
            is ScanResult.Unknown -> UNKNOWN
            ScanResult.Error -> READ_ERROR
            ScanResult.Timeout -> TIMEOUT
        }

        fun forConnection(connection: ConnectionStatus, fromNfc: Boolean): NfcStage? {
            val starting = connection == ConnectionStatus.SEARCHING_WIFI || connection == ConnectionStatus.HANDSHAKING
            return if (fromNfc && starting) CONNECTING else null
        }
    }
}

/** Only meaningful transitions change the message. File names and percentages stay in Downloads. */
internal data class ChirpStatus(
    val connection: ConnectionStatus,
    val transfer: TransferStage,
    val nfc: NfcStage? = null
) {
    val showFullAvatar: Boolean get() = connection == ConnectionStatus.SEARCHING_WIFI || nfc != null

    val message: String
        get() = nfc?.message ?: when (connection) {
            ConnectionStatus.IDLE, ConnectionStatus.DISCONNECTED -> "Estamos sin conexión."
            ConnectionStatus.SEARCHING_WIFI -> "Estoy buscando tu Nikon…"
            ConnectionStatus.HANDSHAKING -> "Ya encontré tu Nikon. Conectando…"
            ConnectionStatus.RECONNECTING -> "Se perdió la conexión. Estoy reconectando…"
            ConnectionStatus.ERROR -> "No pude conectar con tu Nikon. ¿Lo intentamos de nuevo?"
            ConnectionStatus.CONNECTED -> when (transfer) {
                TransferStage.PREPARING -> "Preparando tus descargas…"
                TransferStage.CHECKING -> "Buscando archivos en tu Nikon…"
                TransferStage.PHOTO -> "Descargando foticos…"
                TransferStage.VIDEO -> "Descargando vídeo…"
                else -> "¡Estamos conectados!"
            }
        }

    /** A finished transfer stays in the service until dismissed, but Chirp announces it only once. */
    fun announcementAfter(previous: ChirpStatus): String? {
        if (transfer != previous.transfer) {
            when (transfer) {
                TransferStage.COMPLETE -> return "¡Listo! Tus archivos están en el celular."
                TransferStage.EMPTY -> return "No encontré archivos con esos filtros."
                TransferStage.INCOMPLETE -> return "No pude guardar todos los archivos."
                TransferStage.CANCELLED -> return "Descarga cancelada."
                TransferStage.INTERRUPTED -> return "Se interrumpió la descarga."
                else -> Unit
            }
        }
        return message.takeIf { it != previous.message }
    }
}
