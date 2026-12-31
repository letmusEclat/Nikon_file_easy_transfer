package com.nikoneasy.transfer

import android.app.Activity
import android.content.Intent
import android.nfc.NfcAdapter
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Nfc
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nikoneasy.transfer.nfc.*
import kotlinx.coroutines.delay

@Composable
internal fun CameraSearchActions(
    connect: () -> Unit, hasNfc: Boolean, settingsLoaded: Boolean, useNfc: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SearchCameraButton(connect) }
        if (hasNfc) {
            OutlinedButton(onClick = useNfc, enabled = settingsLoaded,
                modifier = Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
                Icon(Icons.Outlined.Nfc, null, Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Usar NFC")
            }
        }
    }
}

@Composable
internal fun NfcConnectionPanel(
    activity: Activity, adapter: NfcAdapter, state: AppUiState, gaze: ChirpGaze?, chirp: ChirpStatus,
    update: (CameraSettings) -> Unit, connect: () -> Unit, close: () -> Unit
) {
    // The result can carry a password. Keep it local to this screen, never in saved state.
    var result by remember { mutableStateOf<ScanResult?>(null) }
    val scan = result
    val status = chirp.copy(nfc = NfcStage.forScan(scan))
    BackHandler(onBack = close)
    ChirpHomeAvatar(status, gaze)

    if (scan == null && state.settingsLoaded) {
        CameraNfcReader(activity, adapter, state.settings.ssid) { next ->
            result = next
            val detail = when (next) {
                ScanResult.Disabled -> "lector desactivado"
                ScanResult.Timeout -> "tiempo de espera agotado"
                is ScanResult.Unknown -> "etiqueta sin datos Nikon compatibles · ${next.format}"
                ScanResult.Error -> "falló la lectura"
                is ScanResult.Found -> "etiqueta reconocida · " + next.camera.source.name
            }
            ConnectionLog.add("NFC · $detail")
        }
    } else if (scan == ScanResult.Disabled) {
        LifecycleResumeEffect(adapter) {
            if (adapter.isEnabled) result = null
            onPauseOrDispose {}
        }
    }

    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = Panel) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Nfc, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(when (scan) {
                    null -> "En la D5600, abre Configuración → Conectar con dispositivo inteligente. Acerca la parte trasera del celular a la marca N."
                    ScanResult.Disabled -> "Activa NFC en Ajustes y vuelve aquí para continuar."
                    ScanResult.Timeout -> "Comprueba que la D5600 esté encendida y acerca el celular a la marca N."
                    is ScanResult.Unknown -> "Prueba con la marca N de la D5600 o cancela para buscar por Wi‑Fi."
                    ScanResult.Error -> "Mantén el celular junto a la marca N unos segundos."
                    is ScanResult.Found -> "Separa el celular y activa «Establecer conexión Wi‑Fi» en la Nikon."
                }, style = MaterialTheme.typography.bodyMedium)
                if (scan == null) {
                    Text(if (state.settings.ssid.isBlank()) "Tras el toque, revisa la red Wi‑Fi de la Nikon."
                        else "Tras el toque, activa el Wi‑Fi de la Nikon para usar la red guardada.",
                        color = Subtext, style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
    when (scan) {
        null -> Unit
        ScanResult.Disabled -> ChirpButton("Abrir ajustes NFC") {
            try {
                activity.startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
            } catch (_: RuntimeException) {
                result = ScanResult.Error
            }
        }
        is ScanResult.Found -> {
            val saved = state.settings
            if (scan.camera.canUseSaved(saved.ssid, saved.password)) {
                // Let the user see the detection before Android opens its Wi-Fi prompt.
                val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
                LaunchedEffect(scan, lifecycle) {
                    if (lifecycle == Lifecycle.State.RESUMED) {
                        delay(1_500)
                        ConnectionLog.add("NFC · iniciando conexión con la red guardada")
                        close()
                        connect()
                    }
                }
            } else {
                LaunchedEffect(scan) { ConnectionLog.add("NFC · revisar la red antes de conectar") }
                val network = scan.camera.network
                val draft = saved.copy(ssid = network?.ssid.orEmpty(), password = network?.password.orEmpty())
                CameraSettingsDialog(state.copy(settings = draft), update, connect, disconnect = {},
                    nfcStatus = status, close = close)
            }
        }
        else -> ChirpButton("Leer otra vez") { result = null }
    }
    TextButton(onClick = close) { Text("Cancelar") }
}
