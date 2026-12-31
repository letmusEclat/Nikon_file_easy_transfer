package com.nikoneasy.transfer

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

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
    var origin by rememberSaveable { mutableStateOf(Destination.CONNECT) }
    val navigate: (Destination) -> Unit = { next ->
        if (next in listOf(Destination.GUIDE, Destination.EVENTS) && tab != Destination.GUIDE) origin = tab
        tab = next
    }
    val grid = androidx.compose.runtime.key(state.device, state.filter) { rememberLazyGridState() }
    val rows = remember(state.objects, state.filter.day) { groupByDay(state.objects, state.filter.day) }
    val scope = rememberCoroutineScope()
    var needsNetwork by rememberSaveable { mutableStateOf(false) }
    var fromNfc by rememberSaveable { mutableStateOf(false) }
    fun startConnection(nfc: Boolean) {
        fromNfc = nfc
        if (viewModel.state.value.settings.ssid.isBlank()) needsNetwork = true
        else {
            tab = Destination.CONNECT
            permissionLauncher.launch(permissions)
        }
    }
    val start: () -> Unit = { startConnection(false) }
    LaunchedEffect(state.settingsLoaded) {
        if (state.settingsLoaded && viewModel.takeAutoConnect() && tab == Destination.CONNECT) start()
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
        tab = if (tab == Destination.GUIDE || tab == Destination.EVENTS) origin else Destination.CONNECT
        if (searching || (leavingGallery && state.status.connecting)) viewModel.disconnect()
    }
    BackHandler(enabled = searching || tab != Destination.CONNECT, onBack = backToHome)

    val secondary = tab == Destination.EVENTS || tab == Destination.GUIDE
    val offlineGallery = tab == Destination.GALLERY && !state.connected && !state.status.connecting
    val gaze = rememberChirpGaze(tab == Destination.CONNECT && !searching)
    val chirp = rememberChirpStatus(state.status, fromNfc && state.openGalleryOnConnect)
    MaterialTheme(colorScheme = chirpColors(), typography = ChirpType) {
        Surface(Modifier.fillMaxSize(), color = Night, contentColor = Color.White) {
            Column(Modifier.fillMaxSize().chirpTouches(gaze, MaterialTheme.colorScheme.primary).windowInsetsPadding(WindowInsets.safeDrawing)) {
                Column(Modifier.weight(1f).fillMaxWidth()
                    .then(if (!searching && !secondary) Modifier.chirpBackdrop(tab, MaterialTheme.colorScheme.primary) else Modifier)) {
                    if (searching) CameraSearch(state, chirp, backToHome)
                    else if (secondary) {
                        BackHeader(tab.label, "Volver", backToHome)
                        if (tab == Destination.GUIDE) ConnectionGuide(chirp,
                            { tab = Destination.SETTINGS }, start, { navigate(Destination.EVENTS) })
                        else DiagnosticsScreen(state)
                    } else {
                        ChirpHeader(tab, state, { navigate(Destination.EVENTS) },
                            if (tab == Destination.GALLERY && !offlineGallery) backToHome else null)
                        Box(Modifier.weight(1f)) {
                            when (tab) {
                                Destination.CONNECT -> ConnectionHome(state, gaze, chirp, start, { startConnection(true) }, viewModel::disconnect,
                                    viewModel::updateSettings, {
                                        viewModel.downloadAll(context)
                                        navigate(Destination.DOWNLOADS)
                                    }, navigate)
                                Destination.GALLERY -> GalleryScreen(
                                    state, grid, rows, start, viewModel::setFilter, viewModel::previewDates, viewModel::loadThumbnail,
                                    viewModel::openPhoto, viewModel::toggleSelection, {
                                        viewModel.downloadSelected(context)
                                        navigate(Destination.DOWNLOADS)
                                    }, { viewModel.loadObjects(more = true) })
                                Destination.DOWNLOADS -> DownloadsScreen(chirp) { navigate(Destination.GALLERY) }
                                Destination.SETTINGS -> SettingsScreen(state, viewModel::updateSettings,
                                    { viewModel.clearThumbnailCache() }, start, viewModel::disconnect, navigate)
                                else -> Unit
                            }
                        }
                    }
                }
                // A successful connection immediately leaves the radar for the gallery.
                val inline = when (tab) {
                    Destination.CONNECT -> !(state.openGalleryOnConnect && state.connected)
                    Destination.GUIDE, Destination.DOWNLOADS -> true
                    else -> false
                }
                ChirpSnackbar(chirp, inline)
                if (!searching && !secondary) ChirpNavigation(tab, navigate)
            }
        }
        if (needsNetwork) {
            CameraSettingsDialog(state, viewModel::updateSettings, start, viewModel::disconnect) { needsNetwork = false }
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
