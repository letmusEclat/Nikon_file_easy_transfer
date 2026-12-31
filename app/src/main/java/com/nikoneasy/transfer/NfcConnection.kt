package com.nikoneasy.transfer

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.nikoneasy.transfer.nfc.*

@Composable
internal fun CameraSearchActions(state: AppUiState, connect: () -> Unit, update: (CameraSettings) -> Unit) {
    val activity = LocalActivity.current
    val adapter = remember(activity) { activity?.let { NfcAdapter.getDefaultAdapter(it) } }
    var scanning by rememberSaveable { mutableStateOf(false) }
    // Keep credentials in memory only until the user reviews and saves them.
    var review by remember { mutableStateOf<CameraNetwork?>(null) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SearchCameraButton(connect) }
        if (activity != null && adapter != null) {
            OutlinedButton(onClick = { scanning = true }, enabled = state.settingsLoaded,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                Icon(Icons.Outlined.Nfc, null, Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Usar NFC")
            }
        }
    }

    if (scanning && activity != null && adapter != null && state.settingsLoaded) {
        NfcScanDialog(activity, adapter, state.settings.ssid, close = { scanning = false }) { tag ->
            if (!scanning) return@NfcScanDialog
            scanning = false
            val saved = state.settings
            if (tag.canUseSaved(saved.ssid, saved.password)) {
                ConnectionLog.add("NFC · iniciando conexión con la red guardada")
                connect()
            } else {
                ConnectionLog.add("NFC · revisar la red antes de conectar")
                review = tag.network ?: CameraNetwork("", "")
            }
        }
    }
    review?.let { network ->
        val draft = state.settings.copy(ssid = network.ssid, password = network.password)
        CameraSettingsDialog(state.copy(settings = draft), update, connect, disconnect = {},
            fromNfc = true, close = { review = null })
    }
}

@Composable
private fun NfcScanDialog(
    activity: Activity, adapter: NfcAdapter, ssid: String, close: () -> Unit, found: (CameraTag) -> Unit
) {
    var result by remember { mutableStateOf<ScanResult?>(null) }
    val scan = result
    if (scan == null) {
        CameraNfcReader(activity, adapter, ssid) { next ->
            result = next
            val detail = when (next) {
                ScanResult.Disabled -> "lector desactivado"
                ScanResult.Timeout -> "tiempo de espera agotado"
                is ScanResult.Unknown -> "etiqueta sin datos Nikon compatibles · ${next.format}"
                ScanResult.Error -> "falló la lectura"
                is ScanResult.Found -> "etiqueta reconocida · " + next.camera.source.name
            }
            ConnectionLog.add("NFC · $detail")
            if (next is ScanResult.Found) found(next.camera)
        }
    } else if (scan == ScanResult.Disabled) {
        LifecycleResumeEffect(adapter) {
            if (adapter.isEnabled) result = null
            onPauseOrDispose {}
        }
    }
    AlertDialog(
        onDismissRequest = close,
        icon = { Icon(Icons.Outlined.Nfc, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(38.dp)) },
        title = { Text(if (scan == ScanResult.Disabled) "Activa NFC" else "Conectar por NFC") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (scan) {
                    ScanResult.Disabled -> Text("Activa NFC en los ajustes del celular y vuelve aquí para leer la cámara.")
                    ScanResult.Timeout -> Text("No detecté la Nikon. En la cámara, abre Configuración → Conectar con dispositivo inteligente y acerca el celular a la marca N.")
                    is ScanResult.Unknown -> Text("Leí una etiqueta, pero no pude identificar la Nikon. Prueba con la marca N de la D5600 o usa Buscar por Wi‑Fi.")
                    ScanResult.Error -> Text("No pude leer la cámara. Comprueba que NFC esté activo y mantén el celular junto a la marca N unos segundos.")
                    else -> {
                        Text("En la D5600, abre Configuración → Conectar con dispositivo inteligente. Acerca la parte trasera del celular a la marca N de la cámara.")
                        Text(if (ssid.isBlank()) "Después del toque, activa el Wi‑Fi de la Nikon y revisa los datos de la red."
                            else "Al detectar la etiqueta buscaré la red guardada. Separa el celular y activa «Establecer conexión Wi‑Fi» en la Nikon.",
                            color = Subtext)
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            if (scan == ScanResult.Disabled) {
                TextButton(onClick = {
                    try {
                        activity.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
                    } catch (_: RuntimeException) {
                        result = ScanResult.Error
                    }
                }) { Text("Abrir ajustes NFC") }
            } else if (scan != null) {
                TextButton(onClick = { result = null }) { Text("Leer otra vez") }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancelar") } }
    )
}
