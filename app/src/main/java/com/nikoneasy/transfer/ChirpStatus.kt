package com.nikoneasy.transfer

import com.nikoneasy.transfer.service.TransferStage

/** Only meaningful transitions change the message. File names and percentages stay in Downloads. */
internal data class ChirpStatus(val connection: ConnectionStatus, val transfer: TransferStage) {
    val showFullAvatar: Boolean get() = connection == ConnectionStatus.SEARCHING_WIFI

    val message: String
        get() = when (connection) {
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
