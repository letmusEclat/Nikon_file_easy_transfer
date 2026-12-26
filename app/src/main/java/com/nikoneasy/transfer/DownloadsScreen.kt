package com.nikoneasy.transfer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikoneasy.transfer.service.TransferService
import com.nikoneasy.transfer.storage.PhoneMedia
import com.nikoneasy.transfer.storage.chirpDownloads
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withContext

@Composable
internal fun DownloadsScreen(mascot: Boolean, gallery: () -> Unit) {
    val context = LocalContext.current
    val progress by TransferService.progress.collectAsState()
    var failed by remember { mutableStateOf(false) }
    val media by remember(context) {
        context.contentResolver.chirpDownloads(context.packageName).catch {
            ConnectionLog.failure("Descargas locales", it)
            failed = true
            emit(emptyList())
        }
    }.collectAsState(initial = null)
    val files = media.orEmpty()
    LaunchedEffect(files) {
        if (files.isNotEmpty()) failed = false
    }
    val groups = remember(files) { files.groupBy { it.day } }
    var chosen by remember { mutableStateOf(emptySet<Uri>()) }
    var selecting by remember { mutableStateOf(false) }
    val selection = remember(chosen, files) { files.filter { it.uri in chosen } }
    LaunchedEffect(files) {
        if (files.isEmpty()) {
            selecting = false
            chosen = emptySet()
        }
    }
    androidx.activity.compose.BackHandler(enabled = selecting) { selecting = false; chosen = emptySet() }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (mascot && (progress.active || files.isNotEmpty())) Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChirpPortrait(Modifier.size(64.dp))
            ChirpMessage(if (progress.active) "¡Chirp! Estoy guardando tus archivos."
                else "Ya están en tu celular.", Modifier.weight(1f))
        }
        if (progress.active || progress.message.isNotEmpty()) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(progress.message, Modifier.weight(1f), fontSize = 13.sp, color = Lilac, maxLines = 2)
                    TextButton(onClick = {
                        if (progress.active) context.startService(Intent(context, TransferService::class.java)
                            .setAction(TransferService.ACTION_CANCEL))
                        else TransferService.dismiss()
                    }) { Text(if (progress.active) "Cancelar" else "Cerrar") }
                }
                if (progress.active) LinearProgressIndicator(progress = { progress.percent / 100f },
                    color = Lilac, modifier = Modifier.fillMaxWidth())
            }
        }
        if (files.isEmpty()) {
            if (media != null && !failed && !progress.active) {
                ChirpEmptyState(
                    title = "Aún no hay descargas",
                    message = "Las fotos y los vídeos que descargues de la cámara aparecerán aquí.",
                    mascot = mascot,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (failed) Text("No se pudieron consultar las descargas.", textAlign = TextAlign.Center)
                    else CircularProgressIndicator(color = Lilac)
                }
            }
            ChirpButton("Ver galería", onClick = gallery)
        } else {
            if (selecting) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (selection.isEmpty()) "Elige qué compartir" else "${selection.size} en la selección",
                    Modifier.weight(1f), color = Lilac)
                TextButton(onClick = { selecting = false; chosen = emptySet() }) { Text("Cancelar") }
            }
            LazyVerticalGrid(columns = GridCells.Fixed(3), modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val today = LocalDate.now()
                groups.forEach { (date, group) ->
                    item(key = "date:$date", span = { GridItemSpan(maxLineSpan) }) {
                        Text(when (date) {
                            today -> "Hoy"
                            today.minusDays(1) -> "Ayer"
                            else -> date.dayLabel()
                        }, fontSize = 14.sp, color = Lilac, fontWeight = FontWeight.SemiBold)
                    }
                    itemsIndexed(group, key = { _, file -> file.uri.toString() },
                        span = { i, _ -> GridItemSpan(if (i == 0 && group.first() == files.first()) 3 else 1) }) { _, file ->
                        DownloadTile(file, file == files.first(), selecting, file.uri in chosen) {
                            selecting = true
                            chosen = if (file.uri in chosen) chosen - file.uri else chosen + file.uri
                        }
                    }
                }
            }
            ChirpButton(if (selection.isEmpty()) "Compartir" else "Compartir (${selection.size})",
                enabled = !selecting || selection.isNotEmpty()) {
                if (!selecting) selecting = true
                else shareDownloads(context, selection)
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadTile(file: PhoneMedia, large: Boolean, selecting: Boolean, checked: Boolean, toggle: () -> Unit) {
    val context = LocalContext.current
    var thumbnail by remember(file.uri, large) { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(file.uri, large) {
        thumbnail = withContext(Dispatchers.IO) {
            val size = if (large) Size(1024, 600) else Size(360, 360)
            runCatching { context.contentResolver.loadThumbnail(file.uri, size, null).asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(if (large) 1.94f else 1f).clip(RoundedCornerShape(10.dp))
        .background(Panel).combinedClickable(onLongClick = toggle, onClick = {
            if (selecting) toggle()
            else openMedia(context, Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime))
        }), contentAlignment = Alignment.Center) {
        thumbnail?.let { Image(it, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Default.Image, file.name, tint = Subtext)
        if (file.mime.startsWith("video/")) Icon(Icons.Default.PlayCircle, "Vídeo")
        if (selecting) SelectMark(checked, Lilac, "Seleccionar ${file.name}", toggle)
    }
}

private fun shareDownloads(context: Context, files: List<PhoneMedia>) {
    if (files.isEmpty()) return
    val types = files.map { it.mime.substringBefore('/') }.distinct()
    val intent = Intent(if (files.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = if (files.size == 1) files.single().mime else if (types.size == 1) "${types.single()}/*" else "*/*"
        if (files.size == 1) putExtra(Intent.EXTRA_STREAM, files.single().uri)
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { it.uri }))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    openMedia(context, Intent.createChooser(intent, "Compartir"))
}

private fun openMedia(context: Context, intent: Intent) {
    try {
        context.startActivity(intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: Exception) {
        ConnectionLog.failure("Abrir archivo local", e)
        Toast.makeText(context, "No se pudo abrir esta selección.", Toast.LENGTH_LONG).show()
    }
}
