package com.nikoneasy.transfer

import com.nikoneasy.transfer.nfc.CameraTag
import com.nikoneasy.transfer.nfc.ScanResult
import com.nikoneasy.transfer.nfc.TagSource
import com.nikoneasy.transfer.service.TransferStage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChirpStatusTest {
    private val idle = ChirpStatus(ConnectionStatus.IDLE, TransferStage.IDLE)
    private val ready = idle.copy(connection = ConnectionStatus.CONNECTED)
    private val photo = ready.copy(transfer = TransferStage.PHOTO)

    @Test fun normalWifiSearchStillUsesTheFullAvatar() {
        val searching = idle.copy(connection = ConnectionStatus.SEARCHING_WIFI)
        assertEquals("Estoy buscando tu Nikon…", searching.message)
        assertEquals(listOf(ConnectionStatus.SEARCHING_WIFI), ConnectionStatus.entries.filter {
            idle.copy(connection = it).showFullAvatar
        })
        assertEquals(false, ready.copy(transfer = TransferStage.CHECKING).showFullAvatar)
    }

    private fun scan(result: ScanResult?) = idle.copy(nfc = NfcStage.forScan(result))

    private fun afterNfc(connection: ConnectionStatus) = idle.copy(
        connection = connection, nfc = NfcStage.forConnection(connection, fromNfc = true)
    )

    @Test fun enablingTheReaderAndTryingAgainRestoreThePrompt() {
        val waiting = scan(null)
        val disabled = scan(ScanResult.Disabled)
        assertEquals("Acércame a tu Nikon…", waiting.announcementAfter(idle))
        assertEquals("¡Activa el NFC de tu celular!", disabled.announcementAfter(waiting))
        assertEquals(waiting.message, waiting.announcementAfter(disabled))
        assertNull(waiting.announcementAfter(waiting))
    }

    @Test fun errorsAndTimeoutDoNotAnnounceAConnection() {
        val waiting = scan(null)
        for ((result, message) in listOf(
            ScanResult.Error to "No pude leer tu Nikon. ¿Lo intentamos otra vez?",
            ScanResult.Unknown("NDEF") to "Esta etiqueta no parece ser de tu Nikon.",
            ScanResult.Timeout to "No encontré tu cámara."
        )) {
            val failed = scan(result)
            assertEquals(message, failed.announcementAfter(waiting))
            assertTrue(failed.showFullAvatar)
            assertEquals(waiting.message, waiting.announcementAfter(failed))
            assertEquals(idle.message, idle.announcementAfter(failed))
        }
    }

    @Test fun onlyPtpConfirmationAnnouncesASuccessfulConnection() {
        val found = scan(ScanResult.Found(CameraTag(TagSource.SNAPBRIDGE)))
        val wifi = afterNfc(ConnectionStatus.SEARCHING_WIFI)
        val handshake = afterNfc(ConnectionStatus.HANDSHAKING)
        assertEquals("¡Encontré tu Nikon!", found.announcementAfter(scan(null)))
        assertEquals("Estamos estableciendo la conexión…", wifi.announcementAfter(found))
        assertTrue(handshake.showFullAvatar)
        assertNull(handshake.announcementAfter(wifi))
        assertEquals("¡Estamos conectados!", afterNfc(ConnectionStatus.CONNECTED).announcementAfter(handshake))
        assertEquals(photo.message, afterNfc(ConnectionStatus.CONNECTED).copy(transfer = TransferStage.PHOTO).message)
    }

    @Test fun nfcEndsOnBackErrorOrReconnectAndNeverChangesManualSearch() {
        for (connection in ConnectionStatus.entries) {
            assertNull(NfcStage.forConnection(connection, fromNfc = false))
            if (connection !in listOf(ConnectionStatus.SEARCHING_WIFI, ConnectionStatus.HANDSHAKING)) {
                assertEquals(idle.copy(connection = connection), afterNfc(connection))
            }
        }
    }

    @Test fun connectionFollowsTheCamera() {
        assertEquals("Estamos sin conexión.", idle.message)
        assertEquals("¡Estamos conectados!", ready.announcementAfter(idle))
        assertEquals(idle.message, ready.copy(connection = ConnectionStatus.DISCONNECTED).announcementAfter(ready))
        assertNull(ready.announcementAfter(ready))
    }

    @Test fun progressAndFileChangesDoNotRepeatAnnouncements() {
        assertEquals("Descargando foticos…", photo.announcementAfter(ready))
        assertNull(photo.announcementAfter(photo))
        assertEquals("Descargando vídeo…", photo.copy(transfer = TransferStage.VIDEO).announcementAfter(photo))
    }

    @Test fun reconnectionTakesPriorityUntilTheTransferResumes() {
        val reconnecting = photo.copy(connection = ConnectionStatus.RECONNECTING)
        assertEquals("Se perdió la conexión. Estoy reconectando…", reconnecting.announcementAfter(photo))
        assertEquals(photo.message, photo.announcementAfter(reconnecting))
        assertEquals(idle.message, photo.copy(connection = ConnectionStatus.DISCONNECTED).message)
    }

    @Test fun resultsAreAnnouncedOnceAndNeverReplaceTheLiveConnectionStatus() {
        for (stage in listOf(TransferStage.COMPLETE, TransferStage.INCOMPLETE, TransferStage.INTERRUPTED,
            TransferStage.CANCELLED, TransferStage.EMPTY)) {
            val result = ready.copy(transfer = stage)
            val announcement = requireNotNull(result.announcementAfter(photo))
            assertNotEquals(result.message, announcement)
            assertEquals(ready.message, result.message)
            assertNull(result.announcementAfter(result))
            assertNull(ready.announcementAfter(result))
            assertEquals(idle.message, result.copy(connection = ConnectionStatus.DISCONNECTED).announcementAfter(result))
        }
    }
}
