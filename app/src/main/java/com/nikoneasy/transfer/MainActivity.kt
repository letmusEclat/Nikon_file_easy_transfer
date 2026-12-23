package com.nikoneasy.transfer

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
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
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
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
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val required = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
            else Manifest.permission.ACCESS_FINE_LOCATION
        if (it[required] == true) viewModel.connect()
        else {
            permissionDenied = true
            ConnectionLog.add("Permiso de conexión denegado · $required")
        }
    }
    var tab by rememberSaveable { mutableStateOf(Destination.CONNECT) }
    val grid = androidx.compose.runtime.key(state.device, state.filter) { rememberLazyGridState() }
    val rows = remember(state.objects, state.filter.day) { groupByDay(state.objects, state.filter.day) }
    val scope = rememberCoroutineScope()
    var needsNetwork by rememberSaveable { mutableStateOf(false) }
    val start: () -> Unit = {
        if (state.settings.ssid.isBlank()) needsNetwork = true
        else {
            tab = Destination.CONNECT
            permissionLauncher.launch(permissions)
        }
    }
    val searching = tab == Destination.CONNECT && (state.status.connecting || state.openGalleryOnConnect)
    LaunchedEffect(state.status, state.openGalleryOnConnect) {
        if (state.status == ConnectionStatus.CONNECTED && viewModel.takeGalleryRequest()) {
            tab = Destination.GALLERY
        }
    }
    LaunchedEffect(tab, state.status) {
        if (tab != Destination.GALLERY) viewModel.leaveGallery()
        else if (state.status == ConnectionStatus.CONNECTED) viewModel.loadObjects()
    }
    val backToHome: () -> Unit = {
        val leavingGallery = tab == Destination.GALLERY
        if (leavingGallery) viewModel.leaveGallery()
        tab = Destination.CONNECT
        if (searching || (leavingGallery && state.status.connecting)) viewModel.disconnect()
    }
    BackHandler(enabled = searching || tab != Destination.CONNECT, onBack = backToHome)

    MaterialTheme(colorScheme = ChirpColors) {
        Surface(Modifier.fillMaxSize(), color = Panel, contentColor = Color.White) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Box(Modifier.weight(1f).fillMaxWidth().background(Night)) {
                    when {
                        searching -> CameraSearch(state, backToHome)
                        tab == Destination.CONNECT -> ConnectionHome(state, start, viewModel::disconnect) { tab = it }
                        tab == Destination.GALLERY -> GalleryScreen(
                            state, grid, rows, backToHome, viewModel::setFilter, viewModel::loadThumbnail,
                            viewModel::openPhoto, viewModel::toggleSelection,
                            { viewModel.downloadSelected(context) }, { viewModel.loadObjects(more = true) })
                        tab == Destination.GUIDE -> Column {
                            BackHeader("Guía de conexión", "Volver al inicio") { tab = Destination.CONNECT }
                            ConnectionGuide({ tab = Destination.SETTINGS }, start)
                        }
                        tab == Destination.SETTINGS -> SettingsScreen(state.settings, viewModel::updateSettings,
                            viewModel::clearThumbnailCache, if (state.status == ConnectionStatus.CONNECTED) null else start)
                        else -> Column {
                            BackHeader("Actividad y diagnóstico", "Volver al inicio") { tab = Destination.CONNECT }
                            DiagnosticsScreen(state)
                        }
                    }
                }
                if (!searching && tab != Destination.EVENTS) ChirpNavigation(tab) { tab = it }
            }
        }
        if (needsNetwork) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { needsNetwork = false },
                title = { Text("Configura tu Nikon D5600") },
                text = { Text("En la cámara, abre Configuración → Wi‑Fi → Establecer conexión Wi‑Fi. Introduce el nombre de red y la contraseña en Ajustes.") },
                confirmButton = { Button(onClick = { needsNetwork = false; tab = Destination.SETTINGS }) { Text("Abrir ajustes") } },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { needsNetwork = false }) { Text("Cancelar") } }
            )
        }
        if (permissionDenied) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { permissionDenied = false },
                title = { Text("Permiso de conexión") },
                text = { Text(if (Build.VERSION.SDK_INT >= 33) "Permite el acceso a dispositivos cercanos para conectar la cámara."
                    else "Android necesita el permiso de ubicación para conectar la red Wi‑Fi de la cámara.") },
                confirmButton = { Button(onClick = {
                    permissionDenied = false
                    context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${context.packageName}")))
                }) { Text("Abrir permisos") } },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { permissionDenied = false }) { Text("Cerrar") } }
            )
        }
        val photo by viewModel.photo.collectAsStateWithLifecycle()
        photo?.let { preview ->
            PhotoViewer(
                preview = preview,
                gallery = state,
                select = viewModel::openPhoto,
                loadThumbnail = viewModel::loadThumbnail,
                more = { viewModel.loadObjects(more = true) },
                close = {
                    viewModel.closePhoto()
                    val index = rows.indexOfFirst { it.file?.handle == preview.item.handle }
                    if (index >= 0 && grid.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                        scope.launch { grid.scrollToItem(index) }
                    }
                }
            )
        }
    }
}

@Composable
private fun DiagnosticsScreen(state: AppUiState) {
    val log by ConnectionLog.lines.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(statusTitle(state.status), style = MaterialTheme.typography.titleLarge)
                Text(state.message)
                state.device?.let { Text("Firmware: ${it.deviceVersion}  •  Serie: ${it.serialNumber}", style = MaterialTheme.typography.bodySmall) }
                if (state.status in setOf(ConnectionStatus.SEARCHING_WIFI, ConnectionStatus.HANDSHAKING, ConnectionStatus.RECONNECTING)) CircularProgressIndicator(Modifier.size(28.dp))
            }
        }
        Text("Registro de conexión", style = MaterialTheme.typography.titleMedium)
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
    rows: List<GalleryEntry>,
    back: () -> Unit,
    setFilter: (GalleryFilter) -> Unit,
    loadThumbnail: (CameraObject) -> Unit,
    openPhoto: (CameraObject) -> Unit,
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
    if (connected && count > 0 && !state.blockLimited && !state.isLoadingObjects && state.catalogError == null &&
        state.scanned < state.total) {
        LaunchedEffect(grid, rows.size, state.scanned) {
            snapshotFlow {
                val info = grid.layoutInfo
                info.totalItemsCount == rows.size && (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= rows.size - 6
            }.first { it }
            more()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBackIos, "Volver al inicio", Modifier.size(22.dp), tint = Sun)
            }
            Text(if (state.filter.kind == ObjectKind.VIDEO) "Vídeos en cámara" else "Fotos en cámara", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
        GalleryDatePicker(state.filter.day, rows.firstOrNull()?.day, state.days) {
            setFilter(state.filter.copy(day = it))
        }
        if (!connected) {
            Text("${state.message} · $count en memoria", Modifier.padding(16.dp))
            return@Column
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            val pending = state.loadingThumbnails.size
            val label = when {
                state.isLoadingObjects -> {
                    val action = when {
                        state.filter.day != null && state.total == 0 -> "Localizando la fecha…"
                        state.filter.stars != null -> "Consultando estrellas…"
                        state.filter.kind == ObjectKind.VIDEO -> "Cargando vídeos…"
                        else -> "Cargando imágenes…"
                    }
                    if (state.total > 0) "$action ${state.scanned} de ${state.total} revisados" else action
                }
                state.blockLimited -> "${state.scanned} de ${state.total} revisados · Desliza hacia arriba para seguir"
                pending > 0 -> "Cargando miniaturas… ($pending)"
                else -> "Más recientes primero · $count archivos"
            }
            Text(label, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(4.dp))
            if (state.isLoadingObjects || pending > 0) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else Spacer(Modifier.height(4.dp))
            if (state.days.sequential && state.scanned < state.total) {
                Text("Fechas sin ordenar · búsqueda por bloques", style = MaterialTheme.typography.bodySmall)
            }
            if (state.unreadable > 0) {
                Text("Sin datos de estrellas en ${state.unreadable} archivos", style = MaterialTheme.typography.bodySmall)
            }
            state.catalogError?.let { message ->
                Text(message, color = MaterialTheme.colorScheme.error)
                androidx.compose.material3.TextButton(onClick = more) { Text("Reintentar lectura") }
            }
        }
        val content = Modifier.fillMaxSize().nextBlockGesture(
            state.blockLimited && !state.isLoadingObjects && state.catalogError == null, grid, count == 0, more)
        if (count == 0) {
            Box(content.padding(16.dp), contentAlignment = Alignment.Center) {
                if (state.isLoadingObjects) CircularProgressIndicator()
                else if (state.catalogError == null) {
                    Text(if (state.blockLimited) "Este bloque no tiene coincidencias. Desliza hacia arriba para buscar más."
                        else if (state.unreadable > 0) "No se encontraron coincidencias entre las calificaciones disponibles."
                        else "No hay archivos con estos filtros.")
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(140.dp),
                state = grid,
                modifier = content.padding(horizontal = 8.dp)
            ) {
                items(rows, key = { it.key },
                    span = { GridItemSpan(if (it.file == null) maxLineSpan else 1) }) { entry ->
                    val item = entry.file
                    if (item == null) {
                        Row(Modifier.fillMaxWidth().clickable(enabled = entry.day != null) {
                            setFilter(state.filter.copy(day = entry.day))
                        }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.day?.dayLabel() ?: "Sin fecha", color = Sun, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.width(14.dp))
                            androidx.compose.material3.HorizontalDivider(Modifier.weight(1f), color = Hairline)
                        }
                        return@items
                    }
                    LaunchedEffect(item.handle, state.isLoadingObjects) { loadThumbnail(item) }
                    ObjectCard(item, state.thumbnails[item.handle], item.handle in state.selected,
                        item.handle in state.loadingThumbnails, state.filter.stars ?: state.ratings[item.handle],
                        open = { if (item.kind == ObjectKind.VIDEO) toggleSelection(item.handle) else openPhoto(item) }) {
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

internal fun decodeThumbnail(bytes: ByteArray?): androidx.compose.ui.graphics.ImageBitmap? {
    if (bytes == null) return null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    val edge = maxOf(options.outWidth, options.outHeight)
    while (edge / options.inSampleSize > 512) options.inSampleSize *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

@Composable
private fun ObjectCard(item: CameraObject, thumbnail: ByteArray?, selected: Boolean, loading: Boolean, stars: Int?,
                       open: () -> Unit, select: () -> Unit) {
    Card(Modifier.padding(5.dp).clickable(onClick = open)) {
        Box(Modifier.fillMaxWidth().height(120.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
            remember(thumbnail) { decodeThumbnail(thumbnail) }?.let {
                Image(it, item.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            if (loading && thumbnail == null) {
                CircularProgressIndicator(Modifier.size(26.dp).align(Alignment.Center), strokeWidth = 3.dp)
            }
            if (stars != null && stars != 0) {
                Text(if (stars < 0) "Rechazada" else "★".repeat(stars),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Color(0xCC17151A), RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Sun, style = MaterialTheme.typography.labelMedium)
            }
            Checkbox(selected, onCheckedChange = { select() }, modifier = Modifier.align(Alignment.TopEnd))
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
private fun SettingsScreen(settings: CameraSettings, onChange: (CameraSettings) -> Unit, clearCache: () -> Unit, connect: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Conexión y ajustes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        OutlinedTextField(settings.ssid, { onChange(settings.copy(ssid = it)) }, label = { Text("Nombre de red (SSID)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(settings.password, { onChange(settings.copy(password = it)) }, label = { Text("Contraseña Wi‑Fi") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (connect != null) Button(onClick = connect, enabled = settings.ssid.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("Conectar a la cámara")
        }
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
