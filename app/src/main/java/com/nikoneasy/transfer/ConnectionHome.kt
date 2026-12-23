package com.nikoneasy.transfer

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ConnectionHome(
    state: AppUiState,
    connect: () -> Unit,
    disconnect: () -> Unit,
    navigate: (Destination) -> Unit
) {
    val connected = state.status == ConnectionStatus.CONNECTED
    val failed = state.status == ConnectionStatus.ERROR
    var bluetoothHelp by remember { mutableStateOf(false) }
    var cameraDetails by remember { mutableStateOf(false) }
    val model = state.device?.model?.takeIf { it.isNotBlank() } ?: "Nikon D5600"
    val mainAction = if (connected) ({ navigate(Destination.GALLERY) }) else connect

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ChirpHeader({ navigate(Destination.EVENTS) }, { navigate(Destination.SETTINGS) })
        BoxWithConstraints(Modifier.widthIn(max = 480.dp).fillMaxSize()) {
            val available = maxHeight
            val scale = (maxWidth.value / 360f).coerceIn(.9f, 1.18f)
            val inset = 16.dp * scale
            val banner = 84.dp * scale
            val tile = 124.dp * scale
            val hint = 64.dp * scale
            val gap = 12.dp * scale
            val art = (available - banner - tile - hint - gap - inset - 48.dp - 108.dp)
                .coerceIn(132.dp, 222.dp)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = available).padding(horizontal = inset),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly) {
                MascotGreeting(when {
                    connected -> "¡Chirp! Tu cámara está lista.\nVamos a ver tus fotos."
                    failed -> "¡Chirp! No pude conectar.\nVamos a intentarlo de nuevo."
                    else -> "¡Chirp!~ Estaré contigo para\nvolar alto juntos."
                }, art)
                Column(Modifier.fillMaxWidth().padding(bottom = inset)) {
                    ConnectionPanel(Modifier.fillMaxWidth().heightIn(min = banner), mainAction) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(if (connected) "Ver fotos en la cámara" else "Conectar a la cámara",
                                Modifier.weight(1f), fontWeight = FontWeight.SemiBold,
                                fontSize = (19 * scale).sp, lineHeight = (23 * scale).sp)
                            Icon(Icons.Outlined.CameraAlt, null, Modifier.size(58.dp * scale),
                                tint = if (connected) Sun else Color(0xFF959594))
                        }
                    }
                    Spacer(Modifier.height(gap))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(gap)) {
                        ConnectionOption(Icons.Filled.Wifi, "Conexión por\nWi‑Fi",
                            if (connected) "Conectada" else "Transferencia rápida",
                            Modifier.weight(1f).fillMaxHeight().heightIn(min = tile)) {
                            if (connected) cameraDetails = true else connect()
                        }
                        if (connected) {
                            ConnectionOption(Icons.AutoMirrored.Outlined.ListAlt, "Actividad de\nla cámara", "Diagnóstico",
                                Modifier.weight(1f).fillMaxHeight().heightIn(min = tile)) { navigate(Destination.EVENTS) }
                        } else {
                            ConnectionOption(Icons.Filled.Bluetooth, "Conexión por\nBluetooth", "No disponible",
                                Modifier.weight(1f).fillMaxHeight().heightIn(min = tile)) { bluetoothHelp = true }
                        }
                    }
                    Box(Modifier.fillMaxWidth().heightIn(min = hint).padding(horizontal = 8.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center) {
                        Text(when {
                            connected -> "$model conectada por Wi‑Fi"
                            failed -> state.message
                            else -> "Activa el Wi‑Fi de tu Nikon D5600\npara comenzar"
                        }, color = if (failed) MaterialTheme.colorScheme.error else Subtext,
                            textAlign = TextAlign.Center, fontSize = 14.sp, lineHeight = 18.sp)
                    }
                    OutlinedButton(onClick = if (connected) disconnect else connect,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, Color(0xFF626260))) {
                        Text(if (connected) "Desconectar" else if (failed) "Volver a buscar" else "Buscar cámaras disponibles",
                            textAlign = TextAlign.Center, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                    }
                }
            }
        }
    }

    if (bluetoothHelp) {
        AlertDialog(onDismissRequest = { bluetoothHelp = false },
            icon = { Icon(Icons.Filled.Bluetooth, null, tint = Sun) },
            title = { Text("Conexión por Bluetooth") },
            text = { Text("Esta versión se conecta a la D5600 por Wi‑Fi. Activa la red de la cámara para ver y transferir tus fotos.") },
            confirmButton = { TextButton(onClick = { bluetoothHelp = false; connect() }) { Text("Usar Wi‑Fi") } },
            dismissButton = { TextButton(onClick = { bluetoothHelp = false }) { Text("Cerrar") } })
    }
    if (cameraDetails && connected) {
        AlertDialog(onDismissRequest = { cameraDetails = false },
            title = { Text(model) },
            text = { Text("Firmware ${state.device?.deviceVersion.orEmpty()}\nSerie ${state.device?.serialNumber.orEmpty()}") },
            confirmButton = { TextButton(onClick = { cameraDetails = false }) { Text("Cerrar") } })
    }
}

@Composable
private fun MascotGreeting(message: String, art: Dp) {
    Column(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, Modifier.background(Color.White, RoundedCornerShape(30.dp))
            .padding(horizontal = 26.dp, vertical = 16.dp), color = Color(0xFF535353),
            fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Canvas(Modifier.size(20.dp, 9.dp)) {
            drawPath(Path().apply {
                moveTo(0f, -1f)
                lineTo(size.width, -1f)
                lineTo(size.width / 2, size.height)
                close()
            }, Color.White)
        }
        Image(painterResource(R.drawable.chirp_mascot), null, Modifier.size(art), contentScale = ContentScale.Fit)
    }
}

@Composable
private fun ConnectionPanel(modifier: Modifier, click: () -> Unit, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(modifier.clip(shape)
        .background(Brush.linearGradient(listOf(Color(0xFF252524), Panel)))
        .border(1.dp, Hairline, shape)
        .clickable(role = Role.Button, onClick = click), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun ConnectionOption(icon: ImageVector, title: String, note: String, modifier: Modifier, click: () -> Unit) {
    ConnectionPanel(modifier, click) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, Modifier.size(38.dp), tint = Sun)
            Spacer(Modifier.height(5.dp))
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(3.dp))
            Text(note, color = Subtext, fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center)
        }
    }
}

@Composable
internal fun ConnectionGuide(settings: () -> Unit, connect: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        MascotGreeting("¡Chirp! Así puedes conectar\ntu Nikon D5600.", 144.dp)
        listOf(
            "En la cámara, abre Configuración → Wi‑Fi → Establecer conexión Wi‑Fi.",
            "En Ajustes de la app, escribe el nombre de red y la contraseña que muestra la cámara.",
            "Deja encendida la cámara y acepta la solicitud de conexión de Android."
        ).forEachIndexed { index, text ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text("${index + 1}.", Modifier.width(28.dp), color = Sun, fontWeight = FontWeight.Bold)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = connect, modifier = Modifier.fillMaxWidth()) { Text("Conectar a la cámara") }
        TextButton(onClick = settings) { Text("Abrir ajustes de conexión") }
    }
}
