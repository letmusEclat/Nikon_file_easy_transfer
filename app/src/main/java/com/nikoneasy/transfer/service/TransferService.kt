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
import com.nikoneasy.transfer.R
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

import com.nikoneasy.ptpip.Catalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.time.LocalDate

enum class TransferStage(val active: Boolean = false) {
    IDLE, PREPARING(true), CHECKING(true), PHOTO(true), VIDEO(true),
    COMPLETE, EMPTY, INCOMPLETE, CANCELLED, INTERRUPTED
}

data class TransferProgress(
    val stage: TransferStage = TransferStage.IDLE,
    val message: String = "",
    val percent: Int = 0
) {
    val active get() = stage.active
}

class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val queue = ArrayDeque<Intent>()
    private var completed = 0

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
            current.value = TransferProgress(TransferStage.CANCELLED, "Transferencia cancelada")
            queue.clear()
            job?.cancel()
            if (reading) container.session.recover(container.session.state.value.generation)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null) return START_NOT_STICKY
        queue.addLast(intent)
        if (job?.isActive != true) {
            completed = 0
            current.value = TransferProgress(TransferStage.PREPARING, "Preparando descargas…")
            startForeground(NOTIFICATION_ID, notification("Preparando descargas…", 0))
            job = scope.launch {
                var notify = false
                var failed = false
                while (queue.isNotEmpty()) {
                    val request = queue.removeFirst()
                    notify = request.getBooleanExtra(EXTRA_NOTIFY, true)
                    try {
                        process(request)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failed = true
                        ConnectionLog.failure("Descarga interrumpida", e)
                        if (e.isSessionFailure) {
                            queue.clear()
                            val session = (application as NikonTransferApp).container.session
                            session.recover(session.state.value.generation)
                        }
                    }
                }
                val result = when {
                    failed -> TransferProgress(TransferStage.INCOMPLETE, "Transferencia incompleta · $completed archivos disponibles")
                    completed == 0 -> TransferProgress(TransferStage.EMPTY, "No hay coincidencias con estos filtros")
                    completed == 1 -> TransferProgress(TransferStage.COMPLETE, "1 archivo disponible en el teléfono")
                    else -> TransferProgress(TransferStage.COMPLETE, "$completed archivos disponibles en el teléfono")
                }
                current.value = result
                if (notify && completed > 0) notifyResult(result.message)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun process(intent: Intent) {
        val destination = intent.getStringExtra(EXTRA_DESTINATION) ?: "Pictures"
        suspend fun save(item: CameraObject) {
            transfer(TransferRequest(item, destination))
            completed++
            ConnectionLog.add("Descarga procesada")
        }
        if (intent.action == ACTION_ALL) {
            val container = (application as NikonTransferApp).container
            val client = container.client
            val kind = intent.getStringExtra(EXTRA_KIND)?.let(ObjectKind::valueOf)
            val stars = intent.getIntExtra(EXTRA_STARS, -2).takeIf { it >= -1 }
            val day = intent.getStringExtra(EXTRA_DAY)?.let(LocalDate::parse)
            val catalog = Catalog(day)
            val device = container.session.state.value.device ?: error("Sin cámara")
            current.value = TransferProgress(TransferStage.CHECKING, "Consultando la cámara…")
            catalog.refresh(client.storageIds().associateWith { client.handles(it, kind) })
            catalog.visit(client::metadata) { item ->
                coroutineContext.ensureActive()
                check(device == container.session.state.value.device)
                if ((kind == null || item.kind == kind) && (stars == null || client.rating(item) == stars)) {
                    save(item)
                }
            }
            return
        }
        val handle = intent.getLongExtra(EXTRA_HANDLE, -1)?.takeIf { it >= 0 } ?: error("Identificador incorrecto")
        val item = CameraObject(
            handle.toUInt(),
            intent.getLongExtra(EXTRA_STORAGE, 0).toUInt(),
            intent.getIntExtra(EXTRA_FORMAT, 0),
            intent.getLongExtra(EXTRA_SIZE, 0),
            intent.getStringExtra(EXTRA_NAME) ?: "NIKON_$handle.jpg",
            intent.getStringExtra(EXTRA_CAPTURED).orEmpty(),
            ObjectKind.valueOf(intent.getStringExtra(EXTRA_KIND) ?: ObjectKind.OTHER.name)
        )
        save(item)
    }

    private fun notifyResult(message: String) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setColor(getColor(R.color.chirp_yellow))
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("ChirpLink").setContentText(message).setContentIntent(pending).setAutoCancel(true).build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, notification)
    }

    private var reading = false

    private suspend fun transfer(request: TransferRequest) {
        val container = (application as NikonTransferApp).container
        val session = container.session
        val item = request.item
        val stage = if (item.kind == ObjectKind.VIDEO) TransferStage.VIDEO else TransferStage.PHOTO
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
                var previousPercent = -1
                current.value = TransferProgress(stage, item.fileName)
                container.mediaStore.download(container.client, item, request.destination) { done, total ->
                    val percent = if (total > 0) ((done * 100) / total).toInt() else 0
                    if (percent != previousPercent) {
                        previousPercent = percent
                        // A late progress callback must not replace the cancellation notice.
                        current.update { progress ->
                            if (!progress.active) progress
                            else TransferProgress(stage, "${item.fileName} · $percent %", percent)
                        }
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

    override fun onDestroy() {
        scope.cancel()
        if (current.value.active) current.value = TransferProgress(TransferStage.INTERRUPTED, "Transferencia interrumpida")
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    private fun notification(name: String, progress: Int) = NotificationCompat.Builder(this, CHANNEL)
        .setColor(getColor(R.color.chirp_yellow))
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
        private val current = MutableStateFlow(TransferProgress())
        val progress = current.asStateFlow()
        fun dismiss() {
            if (!current.value.active) current.value = TransferProgress()
        }

        const val ACTION_ALL = "all"
        const val EXTRA_NOTIFY = "notify"
        const val EXTRA_DAY = "day"
        const val EXTRA_STARS = "stars"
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
