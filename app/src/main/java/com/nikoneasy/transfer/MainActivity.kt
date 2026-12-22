package com.nikoneasy.transfer

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import android.graphics.BitmapFactory
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.GalleryFilter
import com.nikoneasy.ptpip.ObjectKind
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NikonApp() }
    }

    override fun onStart() {
        super.onStart()
        (application as NikonTransferApp).container.session.appVisible = true
    }

    override fun onStop() {
        (application as NikonTransferApp).container.session.appVisible = false
        super.onStop()
    }
}

@Composable
private fun NikonApp(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissions = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= 33) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                add(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }.toTypedArray()
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val required = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
            else Manifest.permission.ACCESS_FINE_LOCATION
        if (it[required] == true) viewModel.connect()
        else ConnectionLog.add("Permiso de conexión denegado · $required")
    }
    var tab by remember { mutableIntStateOf(0) }
    val grid = androidx.compose.runtime.key(state.device, state.filter) { rememberLazyGridState() }
    LaunchedEffect(tab, state.status) {
        if (tab != 1) viewModel.leaveGallery()
        else if (state.status == ConnectionStatus.CONNECTED) viewModel.loadObjects()
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFFB3261E))) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, { androidx.compose.material3.Icon(Icons.Default.Home, null) }, label = { Text("Inicio") })
                    NavigationBarItem(tab == 1, { tab = 1 }, { androidx.compose.material3.Icon(Icons.Default.PhotoLibrary, null) }, label = { Text("Cámara") })
                    NavigationBarItem(tab == 2, { tab = 2 }, { androidx.compose.material3.Icon(Icons.Default.CloudDownload, null) }, label = { Text("Ajustes") })
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    0 -> HomeScreen(state, onConnect = { permissionLauncher.launch(permissions) }, onDisconnect = viewModel::disconnect, onGallery = { tab = 1 })
                    1 -> GalleryScreen(state, grid, viewModel::setFilter, viewModel::loadThumbnail, viewModel::toggleSelection,
                        { viewModel.downloadSelected(context) }, { viewModel.loadObjects(more = true) })
                    else -> SettingsScreen(state.settings, viewModel::updateSettings, viewModel::clearThumbnailCache)
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(state: AppUiState, onConnect: () -> Unit, onDisconnect: () -> Unit, onGallery: () -> Unit) {
    val log by ConnectionLog.lines.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Nikon Easy Transfer", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(statusTitle(state.status), style = MaterialTheme.typography.titleLarge)
                Text(state.message)
                state.device?.let { Text("Firmware: ${it.deviceVersion}  •  Serie: ${it.serialNumber}", style = MaterialTheme.typography.bodySmall) }
                if (state.status in setOf(ConnectionStatus.SEARCHING_WIFI, ConnectionStatus.HANDSHAKING, ConnectionStatus.RECONNECTING)) CircularProgressIndicator(Modifier.size(28.dp))
            }
        }
        val pending = state.status in setOf(ConnectionStatus.SEARCHING_WIFI, ConnectionStatus.HANDSHAKING, ConnectionStatus.RECONNECTING)
        Button(
            onClick = if (state.status == ConnectionStatus.CONNECTED || pending) onDisconnect else onConnect,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) { Text(if (pending) "Cancelar" else if (state.status == ConnectionStatus.CONNECTED) "Desconectar" else "Buscar y conectar") }
        if (state.status == ConnectionStatus.CONNECTED) Button(onClick = onGallery, modifier = Modifier.fillMaxWidth()) { Text("Ver fotos en la cámara") }
        Text("Enciende en la D5600: Configuración → Wi‑Fi → Establecer conexión Wi‑Fi.", style = MaterialTheme.typography.bodyMedium)
        Text("Diagnóstico", style = MaterialTheme.typography.titleMedium)
        val context = LocalContext.current
        var confirmClear by remember { androidx.compose.runtime.mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = log.isNotEmpty(), onClick = {
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Diagnóstico Nikon", ConnectionLog.report()))
                if (Build.VERSION.SDK_INT < 33) android.widget.Toast.makeText(context, "Registro copiado", android.widget.Toast.LENGTH_SHORT).show()
            }) { Text("Copiar logs") }
            androidx.compose.material3.TextButton(enabled = log.isNotEmpty(), onClick = { confirmClear = true }) { Text("Limpiar") }
        }
        if (confirmClear) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("¿Borrar el historial de diagnóstico?") },
                confirmButton = { Button(onClick = { ConnectionLog.clear(); confirmClear = false }) { Text("Borrar") } },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
            )
        }
        if (log.isNotEmpty()) {
            Text("Se muestran los últimos 12 eventos. Se copiarán los ${log.size} guardados, incluidas las IP locales.", style = MaterialTheme.typography.bodySmall)
            androidx.compose.foundation.text.selection.SelectionContainer {
                Text(log.takeLast(12).joinToString("\n"), style = MaterialTheme.typography.bodySmall)
            }
        } else Text("Sin eventos registrados.")
    }
}

private fun statusTitle(status: ConnectionStatus) = when (status) {
    ConnectionStatus.CONNECTED -> "Cámara conectada"
    ConnectionStatus.SEARCHING_WIFI -> "Buscando Wi‑Fi"
    ConnectionStatus.HANDSHAKING -> "Conectando con la cámara"
    ConnectionStatus.RECONNECTING -> "Reconectando"
    ConnectionStatus.ERROR -> "No se pudo conectar"
    else -> "Cámara desconectada"
}

@Composable
private fun GalleryScreen(
    state: AppUiState,
    grid: LazyGridState,
    setFilter: (GalleryFilter) -> Unit,
    loadThumbnail: (CameraObject) -> Unit,
    toggleSelection: (UInt) -> Unit,
    download: () -> Unit,
    more: () -> Unit
) {
    val connected = state.status == ConnectionStatus.CONNECTED
    val view = LocalView.current
    DisposableEffect(view, connected) {
        val previous = view.keepScreenOn
        if (connected) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    val count = state.objects.size
    if (connected && count > 0 && !state.isLoadingObjects && state.catalogError == null &&
        state.scanned < state.total) {
        LaunchedEffect(grid, count, state.scanned) {
            snapshotFlow {
                val info = grid.layoutInfo
                info.totalItemsCount == count && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= count - 6
            }.first { it }
            more()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Fotos en cámara", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (state.selected.isNotEmpty() && connected) {
                Button(onClick = download) { Text("Descargar (${state.selected.size})") }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GalleryMenu("Formato", state.filter.kind, formats, Modifier.weight(1f)) {
                setFilter(state.filter.copy(kind = it))
            }
            GalleryMenu("Estrellas", state.filter.stars, starChoices, Modifier.weight(1.25f)) {
                setFilter(state.filter.copy(stars = it))
            }
        }
        if (!connected) {
            Text("${state.message} · $count en memoria", Modifier.padding(16.dp))
            return@Column
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            val pending = state.loadingThumbnails.size
            val label = when {
                state.isLoadingObjects -> {
                    val action = if (state.filter.stars == null) "Cargando imágenes…" else "Consultando estrellas…"
                    if (state.total > 0) "$action ${state.scanned} de ${state.total} revisados" else action
                }
                pending > 0 -> "Cargando miniaturas… ($pending)"
                else -> "Más recientes primero · $count archivos"
            }
            Text(label, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
            if (state.isLoadingObjects || pending > 0) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else Spacer(Modifier.height(4.dp))
            if (state.unreadable > 0) {
                Text("Sin datos de estrellas en ${state.unreadable} archivos", style = MaterialTheme.typography.bodySmall)
            }
            state.catalogError?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error)
                androidx.compose.material3.TextButton(onClick = more) { Text("Reintentar lectura") }
            }
        }
        if (count == 0) {
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                if (state.isLoadingObjects) CircularProgressIndicator()
                else if (state.catalogError == null) {
                    Text(if (state.unreadable > 0) "No se encontraron coincidencias entre las calificaciones disponibles."
                        else "No hay archivos con estos filtros.")
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(140.dp),
                state = grid,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp)
            ) {
                items(state.objects, key = { it.handle.toLong() }) { item ->
                    LaunchedEffect(item.handle, state.isLoadingObjects) { loadThumbnail(item) }
                    ObjectCard(item, state.thumbnails[item.handle], item.handle in state.selected,
                        item.handle in state.loadingThumbnails, state.filter.stars ?: state.ratings[item.handle]) {
                        toggleSelection(item.handle)
                    }
                }
            }
        }
    }
}

private val formats = linkedMapOf(ObjectKind.JPEG to "JPEG", ObjectKind.RAW to "RAW (NEF)",
    ObjectKind.VIDEO to "Vídeo", null to "Todos")
private val starChoices = linkedMapOf(null to "Todas", 5 to "5 estrellas", 4 to "4 estrellas",
    3 to "3 estrellas", 2 to "2 estrellas", 1 to "1 estrella", 0 to "Sin calificar", -1 to "Rechazadas")

@Composable
private fun <T> GalleryMenu(label: String, selected: T, choices: Map<T, String>, modifier: Modifier, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        androidx.compose.material3.OutlinedCard(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(choices.getValue(selected), style = MaterialTheme.typography.titleSmall)
                }
                androidx.compose.material3.Icon(Icons.Default.ArrowDropDown, null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            choices.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) },
                    trailingIcon = { if (selected == value) androidx.compose.material3.Icon(Icons.Default.Check, "Seleccionado") },
                    onClick = { open = false; choose(value) })
            }
        }
    }
}

@Composable
private fun ObjectCard(item: CameraObject, thumbnail: ByteArray?, selected: Boolean, loading: Boolean, stars: Int?, onClick: () -> Unit) {
    Card(Modifier.padding(5.dp).clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            remember(thumbnail) {
                thumbnail?.let { bytes ->
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    options.inJustDecodeBounds = false
                    val edge = maxOf(options.outWidth, options.outHeight)
                    while (edge / options.inSampleSize.coerceAtLeast(1) > 512) {
                        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
                    }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                }
            }?.let {
                Image(it, item.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (loading && thumbnail == null) {
                CircularProgressIndicator(Modifier.size(26.dp).align(Alignment.Center), strokeWidth = 3.dp)
            }
            if (stars != null && stars != 0) {
                Text(if (stars < 0) "Rechazada" else "★".repeat(stars),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Color(0xCC17151A), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color(0xFFFFD166), style = MaterialTheme.typography.labelMedium)
            }
            Checkbox(selected, onCheckedChange = { onClick() }, modifier = Modifier.align(Alignment.TopEnd))
        }
        Column(Modifier.padding(8.dp)) {
            Text(item.fileName, maxLines = 1, style = MaterialTheme.typography.labelLarge)
            val date = item.capturedAt
            if (date.length >= 13 && date[8] == 'T') {
                Text("${date.slice(6..7)}/${date.slice(4..5)}/${date.take(4)} · ${date.slice(9..10)}:${date.slice(11..12)}",
                    maxLines = 1, style = MaterialTheme.typography.bodySmall)
            }
            Text("${item.kind} • ${"%.1f".format(item.size / 1_048_576.0)} MB", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SettingsScreen(settings: CameraSettings, onChange: (CameraSettings) -> Unit, clearCache: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Conexión y ajustes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        OutlinedTextField(settings.ssid, { onChange(settings.copy(ssid = it)) }, label = { Text("Nombre de red (SSID)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(settings.password, { onChange(settings.copy(password = it)) }, label = { Text("Contraseña Wi‑Fi") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Text("Carpeta de destino")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { onChange(settings.copy(destination = "Pictures")) }, enabled = settings.destination != "Pictures") { Text("Pictures") }
            Button(onClick = { onChange(settings.copy(destination = "DCIM")) }, enabled = settings.destination != "DCIM") { Text("DCIM") }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text("Reconexión automática"); Text("Hasta ${settings.reconnectAttempts} intentos", style = MaterialTheme.typography.bodySmall) }
            Switch(settings.autoReconnect, { onChange(settings.copy(autoReconnect = it)) })
        }
        Button(onClick = clearCache) { Text("Limpiar caché de miniaturas") }
        Spacer(Modifier.height(8.dp))
        Text("Las credenciales se guardan únicamente en el almacenamiento privado de la aplicación.", style = MaterialTheme.typography.bodySmall)
    }
}
