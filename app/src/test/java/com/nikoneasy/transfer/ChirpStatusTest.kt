package com.nikoneasy.transfer

import com.nikoneasy.transfer.service.TransferStage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ChirpStatusTest {
    private val idle = ChirpStatus(ConnectionStatus.IDLE, TransferStage.IDLE)
    private val ready = idle.copy(connection = ConnectionStatus.CONNECTED)
    private val photo = ready.copy(transfer = TransferStage.PHOTO)

    @Test fun fullAvatarIsOnlyUsedWhileSearchingForTheCamera() {
        val searching = idle.copy(connection = ConnectionStatus.SEARCHING_WIFI)
        assertEquals("Estoy buscando tu Nikon…", searching.message)
        assertEquals(listOf(ConnectionStatus.SEARCHING_WIFI), ConnectionStatus.entries.filter {
            idle.copy(connection = it).showFullAvatar
        })
        assertEquals(false, ready.copy(transfer = TransferStage.CHECKING).showFullAvatar)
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
