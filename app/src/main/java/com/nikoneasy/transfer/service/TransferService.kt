package com.nikoneasy.transfer.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.ObjectKind
import com.nikoneasy.transfer.MainActivity
import com.nikoneasy.transfer.ConnectionLog
import com.nikoneasy.transfer.NikonTransferApp
import com.nikoneasy.ptpip.isSessionFailure
import com.nikoneasy.transfer.ConnectionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val queue = ArrayDeque<TransferRequest>()

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Transferencias", NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            ConnectionLog.add("Cancelación de descargas solicitada")
            val container = (application as NikonTransferApp).container
            queue.clear()
            job?.cancel()
            if (reading) container.session.recover(container.session.state.value.generation)
            stopSelf()
            return START_NOT_STICKY
        }
        val handle = intent?.getLongExtra(EXTRA_HANDLE, -1)?.takeIf { it >= 0 } ?: return START_NOT_STICKY
        val item = CameraObject(
            handle.toUInt(),
            intent.getLongExtra(EXTRA_STORAGE, 0).toUInt(),
            intent.getIntExtra(EXTRA_FORMAT, 0),
            intent.getLongExtra(EXTRA_SIZE, 0),
            intent.getStringExtra(EXTRA_NAME) ?: "NIKON_$handle.jpg",
            intent.getStringExtra(EXTRA_CAPTURED).orEmpty(),
            ObjectKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: ObjectKind.OTHER.name)
        )
        queue.addLast(TransferRequest(item, intent.getStringExtra(EXTRA_DESTINATION) ?: "Pictures"))
        if (job?.isActive != true) {
            startForeground(NOTIFICATION_ID, notification(item.fileName, 0))
            job = scope.launch {
                while (queue.isNotEmpty()) {
                    val request = queue.removeFirst()
                    try {
                        transfer(request)
                        ConnectionLog.add("Descarga procesada")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ConnectionLog.failure("Descarga interrumpida", e)
                        if (e.isSessionFailure) {
                            queue.clear()
                            break
                        }
                    }
                }
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private var reading = false

    private suspend fun transfer(request: TransferRequest) {
        val container = (application as NikonTransferApp).container
        val session = container.session
        val item = request.item
        var previousPercent = -1
        var retries = 0
        while (true) {
            coroutineContext.ensureActive()
            val link = session.state.first {
                it.status != ConnectionStatus.RECONNECTING && it.status != ConnectionStatus.HANDSHAKING
            }
            if (link.status != ConnectionStatus.CONNECTED) throw java.io.IOException("Sin conexión")
            try {
                reading = true
                // Handles may be reassigned between sessions. Never publish a different file.
                if (container.client.metadata(item.handle) != item) error("El archivo cambió en la tarjeta")
                ConnectionLog.add("Inicio de descarga · ${item.kind} · ${item.size} bytes")
                container.mediaStore.download(container.client, item, request.destination) { done, total ->
                    val percent = if (total > 0) ((done * 100) / total).toInt() else 0
                    if (percent != previousPercent) {
                        previousPercent = percent
                        getSystemService(NotificationManager::class.java).notify(
                            NOTIFICATION_ID, notification(item.fileName, percent)
                        )
                    }
                }
                return
            } catch (e: Exception) {
                coroutineContext.ensureActive()
                if (!e.isSessionFailure) throw e
                session.recover(link.generation)
                if (retries >= 2) throw e
                retries++
                ConnectionLog.failure("Reinicio del archivo $retries/2", e)
            } finally {
                reading = false
            }
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(name: String, progress: Int) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle("Descargando desde la Nikon")
        .setContentText(name)
        .setProgress(100, progress, progress == 0)
        .setOngoing(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(0, "Cancelar", PendingIntent.getService(this, 1, Intent(this, TransferService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE))
        .build()

    private data class TransferRequest(val item: CameraObject, val destination: String)

    companion object {
        private const val CHANNEL = "camera_transfers"
        private const val NOTIFICATION_ID = 5600
        const val ACTION_CANCEL = "cancel"
        const val EXTRA_HANDLE = "handle"
        const val EXTRA_STORAGE = "storage"
        const val EXTRA_FORMAT = "format"
        const val EXTRA_SIZE = "size"
        const val EXTRA_CAPTURED = "captured"
        const val EXTRA_NAME = "name"
        const val EXTRA_KIND = "kind"
        const val EXTRA_DESTINATION = "destination"
    }
}
