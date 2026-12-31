package com.nikoneasy.transfer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

private enum class Setting { NETWORK, SIZE, ALBUM, LINK }

@Composable
internal fun SettingsScreen(
    state: AppUiState, update: (CameraSettings) -> Unit, clear: () -> Unit, connect: () -> Unit,
    disconnect: () -> Unit, navigate: (Destination) -> Unit
) {
    var panel by remember { mutableStateOf<Setting?>(null) }
    val options = state.settings
    val context = LocalContext.current
    val allowed = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
        context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val notifications = options.notifyCompleted && allowed
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        update(options.copy(notifyCompleted = granted))
        if (!granted) android.widget.Toast.makeText(context, "Activa las notificaciones de ChirpLink en Android.", android.widget.Toast.LENGTH_LONG).show()
    }
    val destinations = linkedMapOf("ChirpLink" to "Álbum ChirpLink", "Pictures" to "Pictures/NikonD5600", "DCIM" to "DCIM/NikonD5600")
    fun yes(value: Boolean) = if (value) "Sí" else "No"
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ChirpRow(R.drawable.chirp_wifi, "Nikon ${state.model}",
            if (state.connected) "Conectada por Wi-Fi" else "Configurar conexión Wi-Fi") { panel = Setting.NETWORK }
        ChirpRow(R.drawable.chirp_link, "Enlace automático", "Conectar al abrir la app",
            yes(options.connectOnOpen)) { panel = Setting.LINK }
        ChirpRow(R.drawable.chirp_resize, "Tamaño de descarga", "Original") { panel = Setting.SIZE }
        ChirpRow(R.drawable.chirp_folder, "Guardar en", destinations.getValue(options.destination)) { panel = Setting.ALBUM }
        ChirpRow(if (notifications) R.drawable.chirp_bell else R.drawable.chirp_bell_off,
            "Notificaciones", "Transferencias completas", yes(notifications)) {
            if (!allowed && Build.VERSION.SDK_INT >= 33) request.launch(Manifest.permission.POST_NOTIFICATIONS)
            else update(options.copy(notifyCompleted = !notifications))
        }
        ChirpRow(R.drawable.chirp_help, "Ayuda", "Guía de conexión") { navigate(Destination.GUIDE) }
    }
    when (panel) {
        Setting.NETWORK -> CameraSettingsDialog(state, update, connect, disconnect) { panel = null }
        Setting.LINK -> AlertDialog(onDismissRequest = { panel = null }, title = { Text("Enlace automático") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Conectar al abrir la app", Modifier.weight(1f))
                        Switch(options.connectOnOpen, enabled = options.ssid.isNotBlank(),
                            onCheckedChange = { update(options.copy(connectOnOpen = it)) })
                    }
                    if (options.ssid.isBlank()) TextButton(onClick = { panel = Setting.NETWORK }) { Text("Configurar red Wi-Fi") }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Reconexión automática", Modifier.weight(1f))
                        Switch(options.autoReconnect, { update(options.copy(autoReconnect = it)) })
                    }
                    Text("Si se pierde la sesión, se intentará recuperar hasta ${options.reconnectAttempts} veces.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }, confirmButton = { TextButton(onClick = { panel = null }) { Text("Listo") } })
        Setting.SIZE -> InfoDialog("Tamaño original",
            "Las fotos JPEG, los RAW y los vídeos se guardan con la resolución y los datos de la cámara. Esta versión solo transfiere originales.") { panel = null }
        Setting.ALBUM -> AlertDialog(onDismissRequest = { panel = null }, title = { Text("Guardar en") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    destinations.forEach { (key, label) ->
                        Row(Modifier.fillMaxWidth().clickable { update(options.copy(destination = key)); panel = null }
                            .heightIn(min = 50.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(key == options.destination, null)
                            Spacer(Modifier.width(10.dp))
                            Text(label)
                        }
                    }
                    Text("Las fotos del álbum ChirpLink se guardan en Pictures. Los vídeos se guardan en DCIM.",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = {
                        clear()
                        panel = null
                    }) { Text("Limpiar caché de miniaturas") }
                }
            }, confirmButton = { TextButton(onClick = { panel = null }) { Text("Cerrar") } })
        null -> Unit
    }
}

@Composable
internal fun CameraSettingsDialog(
    state: AppUiState, update: (CameraSettings) -> Unit, connect: () -> Unit, disconnect: () -> Unit,
    nfcStatus: ChirpStatus? = null, close: () -> Unit
) {
    val settings = state.settings
    var network by remember { mutableStateOf(settings.ssid) }
    var password by remember { mutableStateOf(settings.password) }
    var show by remember { mutableStateOf(false) }
    val canConnect = network.isNotBlank() && (password.isBlank() || password.length in 8..63)
    fun save() {
        update(settings.copy(ssid = network.trim(), password = password))
        close()
    }
    AlertDialog(onDismissRequest = close, title = { Text("Nikon ${state.model}") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.connected) {
                Text("Conectada por Wi-Fi")
                state.device?.let { Text("Firmware ${it.deviceVersion}", color = Subtext) }
            } else {
                if (nfcStatus != null) {
                    ChirpStatusRow(nfcStatus)
                    Text("Abre Configuración → Wi‑Fi → Establecer conexión Wi‑Fi en la Nikon y verifica los datos antes de guardarlos.")
                } else Text("Copia los datos de «Establecer conexión Wi-Fi» de la cámara.")
                OutlinedTextField(network, { network = it }, singleLine = true, label = { Text("Nombre de red (SSID)") })
                OutlinedTextField(password, { password = it }, singleLine = true, label = { Text("Contraseña Wi-Fi") },
                    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { show = !show }) {
                            Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                if (show) "Ocultar contraseña" else "Mostrar contraseña")
                        }
                    })
                if (password.isNotBlank() && !canConnect && network.isNotBlank()) Text("La contraseña debe tener entre 8 y 63 caracteres.", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = ::save, enabled = canConnect) { Text("Solo guardar") }
            }
        }
    }, confirmButton = {
        if (state.connected) TextButton(onClick = { close(); disconnect() }) { Text("Desconectar") }
        else TextButton(onClick = { save(); connect() }, enabled = canConnect) { Text("Guardar y conectar") }
    }, dismissButton = { TextButton(onClick = close) { Text("Cerrar") } })
}
