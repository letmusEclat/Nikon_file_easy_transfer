package com.nikoneasy.transfer

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.nikoneasy.transfer.storage.chirpDownloads
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun ConnectionHome(
    state: AppUiState,
    gaze: ChirpGaze?,
    connect: () -> Unit,
    disconnect: () -> Unit,
    update: (CameraSettings) -> Unit,
    downloadAll: () -> Unit,
    navigate: (Destination) -> Unit
) {
    var remoteInfo by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }
    val settings = state.settings
    val count = state.objects.size
    val connected = state.connected
    val failed = state.status == ConnectionStatus.ERROR
    val context = LocalContext.current
    val newCount = if (connected && count > 0) {
        val local by remember(context) {
            context.contentResolver.chirpDownloads(context.packageName)
                .map { files -> files.mapTo(mutableSetOf()) { it.name to it.size } }
                .catch { ConnectionLog.failure("Conteo de fotos nuevas", it) }
        }.collectAsState(initial = null)
        remember(local, state.objects) {
            local?.let { saved -> state.objects.count { (it.fileName to it.size) !in saved } }
        }
    } else null
    val allPhotos = state.objects.none { it.kind == com.nikoneasy.ptpip.ObjectKind.VIDEO }
    val note = when {
        !connected -> "Conecta la cámara para verlas"
        newCount != null && allPhotos -> "$newCount " + (if (newCount == 1) "nueva" else "nuevas") + " de $count cargadas"
        count > 0 -> if (count == 1) "1 archivo en la galería" else "$count archivos en la galería"
        state.isLoadingObjects -> "Consultando la cámara…"
        else -> "Ver fotos en la cámara"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (gaze != null) {
            ChirpMessage(when {
                newCount == 1 && allPhotos -> "¡Chirp! Tienes una foto nueva."
                newCount != null && newCount > 0 && allPhotos -> "¡Chirp! Tienes $newCount fotos nuevas."
                connected -> "¡Chirp! Tu cámara está lista."
                failed -> "¡Chirp! Vamos a intentarlo de nuevo."
                else -> "¡Chirp!~ Estaré contigo para volar alto juntos."
            }, Modifier.fillMaxWidth())
            InteractiveChirp(gaze, Modifier.widthIn(max = 210.dp).fillMaxWidth())
        }
        if (failed) Text(state.message, color = Rose, textAlign = TextAlign.Center)
        ChirpRow(R.drawable.chirp_gallery, Sun, "Descargar fotos", note) { navigate(Destination.GALLERY) }
        ChirpRow(R.drawable.chirp_camera, Sun, "Disparo remoto", "Live View · No disponible") { remoteInfo = true }
        ChirpRow(R.drawable.chirp_settings, Sun, "Enlace automático", "Conectar al abrir la app",
            if (settings.connectOnOpen) "Activo" else "Inactivo") {
            if (settings.ssid.isBlank() && !settings.connectOnOpen) navigate(Destination.SETTINGS)
            else update(settings.copy(connectOnOpen = !settings.connectOnOpen))
        }
        if (connected) {
            ChirpButton("Descargar todo") { confirmAll = true }
            TextButton(onClick = disconnect) { Text("Desconectar") }
        } else {
            ChirpButton(if (failed) "Volver a buscar" else "Conectar a la cámara", onClick = connect)
            TextButton(onClick = { navigate(Destination.GUIDE) }) { Text("Guía de conexión") }
        }
    }
    if (confirmAll && connected) {
        AlertDialog(onDismissRequest = { confirmAll = false },
            title = { Text("Descargar todo") },
            text = { Text("Se descargarán los originales de todos los archivos que coincidan con los filtros de la galería, incluso los que aún no has visto. Puede ocupar mucho espacio.") },
            confirmButton = { TextButton(onClick = { confirmAll = false; downloadAll() }) { Text("Descargar") } },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancelar") } })
    }
    if (remoteInfo) InfoDialog("Disparo remoto",
        "Esta versión de ChirpLink permite ver y descargar fotos de la D5600. El control del obturador y Live View aún no están disponibles.") { remoteInfo = false }
}

@Composable
internal fun InfoDialog(title: String, description: String, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(description) },
        confirmButton = { TextButton(onClick = close) { Text("Entendido") } })
}

@Composable
internal fun ConnectionGuide(mascot: Boolean, settings: () -> Unit, connect: () -> Unit, diagnostics: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (mascot) {
            ChirpMessage("¡Chirp! Así puedes conectar tu Nikon D5600.", Modifier.fillMaxWidth())
            ChirpPortrait(Modifier.size(144.dp))
        }
        listOf(
            "En la cámara, abre Configuración → Wi‑Fi → Establecer conexión Wi‑Fi.",
            "En Ajustes, toca Nikon D5600 y guarda el nombre de la red y la contraseña que muestra la cámara.",
            "Deja encendida la cámara y acepta la solicitud de Android. La galería se abrirá al conectar."
        ).forEachIndexed { index, text ->
            Row(Modifier.fillMaxWidth()) {
                Text("${index + 1}.", Modifier.width(28.dp), color = Sun)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        ChirpButton("Conectar a la cámara", onClick = connect)
        TextButton(onClick = settings) { Text("Abrir ajustes de conexión") }
        TextButton(onClick = diagnostics) { Text("Actividad y diagnóstico") }
    }
}
