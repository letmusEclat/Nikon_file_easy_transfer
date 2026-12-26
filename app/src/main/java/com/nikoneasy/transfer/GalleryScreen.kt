package com.nikoneasy.transfer

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.GalleryFilter
import com.nikoneasy.ptpip.ObjectKind
import kotlinx.coroutines.flow.first

@Composable
internal fun GalleryScreen(
    state: AppUiState, grid: LazyGridState, rows: List<GalleryEntry>,
    connect: () -> Unit, setFilter: (GalleryFilter) -> Unit, loadThumbnail: (CameraObject) -> Unit,
    openPhoto: (CameraObject) -> Unit, toggleSelection: (UInt) -> Unit, download: () -> Unit, more: () -> Unit
) {
    val connected = state.connected
    if (!connected && !state.status.connecting) {
        OfflineGallery(state.settings.mascot, connect)
        return
    }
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
    var filters by remember { mutableStateOf(false) }
    val selected = state.selected.size
    val filter = state.filter
    val nouns = if (filter.kind == ObjectKind.VIDEO) "vídeos" else if (filter.kind == null) "archivos" else "fotos"
    val feminine = nouns == "fotos"
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("En la cámara · $count $nouns", Modifier.weight(1f), fontSize = 14.sp, color = Subtext)
            if (selected > 0) Text("$selected " + (if (feminine) "seleccionada" else "seleccionado") +
                if (selected > 1) "s" else "", fontSize = 14.sp, color = Mint)
            IconButton(onClick = { filters = true }, modifier = Modifier.size(40.dp)) {
                Icon(painterResource(R.drawable.chirp_settings), "Filtros de la galería", tint = Mint)
            }
        }
        if (filter != GalleryFilter()) {
            Text(listOfNotNull(formats[filter.kind], filter.day?.dayLabel(), filter.stars?.let { starChoices[it] })
                .joinToString(" · "), Modifier.clickable { filters = true }.padding(bottom = 4.dp),
                color = Mint, style = MaterialTheme.typography.bodySmall)
        }
        if (!connected) {
            Text(state.message, color = Mint)
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint)
        }
        Column(Modifier.fillMaxWidth()) {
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
                else -> ""
            }
            if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.bodySmall, color = Subtext)
            Spacer(Modifier.height(4.dp))
            if (state.isLoadingObjects || pending > 0) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Mint)
            }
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
        val content = Modifier.fillMaxWidth().weight(1f).nextBlockGesture(
            connected && state.blockLimited && !state.isLoadingObjects && state.catalogError == null, grid, count == 0, more)
        if (count == 0) {
            when {
                state.catalogError != null -> Spacer(content)
                state.isLoadingObjects || !connected -> Box(content, contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Mint)
                }
                else -> {
                    ChirpEmptyState(
                        title = when {
                            state.blockLimited -> "Sin coincidencias en este bloque"
                            filter.kind == ObjectKind.VIDEO -> "No hay vídeos que mostrar"
                            filter.kind == null -> "No hay archivos que mostrar"
                            else -> "No hay fotos que mostrar"
                        },
                        message = when {
                            state.blockLimited -> "Desliza hacia arriba para buscar más archivos en la cámara."
                            state.unreadable > 0 -> "Ninguna de las calificaciones disponibles coincide con tu búsqueda."
                            else -> "Prueba con otro formato, fecha o calificación."
                        },
                        mascot = state.settings.mascot,
                        modifier = content
                    )
                    ChirpButton("Cambiar filtros") { filters = true }
                    Spacer(Modifier.height(20.dp))
                }
            }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(3), state = grid, modifier = content,
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)) {
                items(rows, key = { it.key },
                    span = { GridItemSpan(if (it.file == null) maxLineSpan else 1) }) { entry ->
                    val item = entry.file
                    if (item == null) {
                        Row(Modifier.fillMaxWidth().clickable(enabled = entry.day != null) {
                            setFilter(state.filter.copy(day = entry.day))
                        }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.day?.dayLabel() ?: "Sin fecha", color = Mint, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.width(14.dp))
                            androidx.compose.material3.HorizontalDivider(Modifier.weight(1f), color = Hairline)
                        }
                        return@items
                    }
                    LaunchedEffect(item.handle, state.isLoadingObjects, connected) { if (connected) loadThumbnail(item) }
                    GalleryTile(item, state.thumbnails[item.handle], item.handle in state.selected,
                        item.handle in state.loadingThumbnails, state.filter.stars ?: state.ratings[item.handle],
                        open = { if (item.kind == ObjectKind.VIDEO) toggleSelection(item.handle) else openPhoto(item) }) {
                        toggleSelection(item.handle)
                    }
                }
            }
        }
        if (selected > 0 && connected) {
            // Keep the action visible while the user scrolls through the selection.
            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                ChirpButton("Descargar $selected " + if (selected == 1) nouns.dropLast(1) else nouns, onClick = download)
            }
        }
    }
    if (filters) {
        var next by remember { mutableStateOf(state.filter) }
        AlertDialog(onDismissRequest = { filters = false }, title = { Text("Filtros") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GalleryMenu("Formato", next.kind, formats, Modifier.fillMaxWidth()) { next = next.copy(kind = it) }
                    GalleryMenu("Estrellas", next.stars, starChoices, Modifier.fillMaxWidth()) { next = next.copy(stars = it) }
                    GalleryDatePicker(next.day, rows.firstOrNull()?.day,
                        if (next.day == state.filter.day && next.kind == state.filter.kind) state.days
                        else com.nikoneasy.ptpip.DayNavigation()) { next = next.copy(day = it) }
                    TextButton(onClick = { next = GalleryFilter() }) { Text("Restablecer filtros") }
                }
            },
            confirmButton = { TextButton(onClick = { setFilter(next); filters = false }) { Text("Aplicar") } },
            dismissButton = { TextButton(onClick = { filters = false }) { Text("Cancelar") } })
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
internal fun BoxScope.SelectMark(selected: Boolean, accent: Color, label: String, toggle: () -> Unit) {
    Box(Modifier.align(Alignment.BottomEnd).size(44.dp).clickable(onClick = toggle)
        .semantics { contentDescription = label; this.selected = selected }.padding(end = 6.dp, bottom = 6.dp),
        contentAlignment = Alignment.BottomEnd) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(if (selected) accent else Color.Black.copy(.25f))
            .then(if (selected) Modifier else Modifier.border(1.5.dp, Color.White.copy(.83f), CircleShape)),
            contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Default.Check, null, Modifier.size(16.dp), tint = Night)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GalleryTile(item: CameraObject, thumbnail: ByteArray?, selected: Boolean, loading: Boolean,
                        stars: Int?, open: () -> Unit, select: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(.88f).clip(RoundedCornerShape(10.dp)).background(Panel)
        .combinedClickable(onClick = open, onLongClick = select)) {
        val bitmap = remember(thumbnail) { decodeThumbnail(thumbnail) }
        if (bitmap != null) Image(bitmap, item.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (loading) CircularProgressIndicator(Modifier.size(24.dp).align(Alignment.Center), color = Mint, strokeWidth = 2.dp)
        else Icon(if (item.kind == ObjectKind.VIDEO) Icons.Default.Videocam else Icons.Default.Photo,
            item.fileName, Modifier.align(Alignment.Center), tint = Subtext)
        val rating = when {
            stars == null || stars == 0 -> ""
            stars < 0 -> "✕"
            else -> "★".repeat(stars.coerceAtMost(5))
        }
        val badge = when (item.kind) {
            ObjectKind.RAW -> "RAW $rating"
            ObjectKind.VIDEO -> "▶"
            else -> rating
        }
        if (badge.isNotBlank()) Text(badge, Modifier.padding(5.dp)
            .background(Color.Black.copy(.65f), RoundedCornerShape(6.dp)).padding(horizontal = 4.dp),
            fontSize = 11.sp, color = Sun, lineHeight = 17.sp)
        SelectMark(selected, Mint, "Seleccionar ${item.fileName}", select)
    }
}

@Composable
private fun OfflineGallery(mascot: Boolean, connect: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        ChirpEmptyState(
            title = "No hay fotos que mostrar",
            message = "Conecta tu cámara para transferir y ver tus fotos aquí.",
            mascot = mascot,
            illustration = ChirpIllustration.FORGETFUL,
            modifier = Modifier.weight(1f)
        )
        ChirpButton("Conectar cámara", onClick = connect)
        Spacer(Modifier.height(28.dp))
    }
}
