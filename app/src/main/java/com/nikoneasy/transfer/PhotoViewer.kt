package com.nikoneasy.transfer

import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.draw.clipToBounds
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.ObjectKind
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
fun PhotoViewer(
    preview: PhotoPreview,
    gallery: AppUiState,
    select: (CameraObject) -> Unit,
    loadThumbnail: (CameraObject) -> Unit,
    more: () -> Unit,
    close: () -> Unit
) {
    val photos = remember(gallery.objects, preview.item.handle) {
        gallery.objects.filter { it.kind == ObjectKind.JPEG || it.kind == ObjectKind.RAW }
            .takeIf { preview.item in it } ?: listOf(preview.item)
    }
    val connected = gallery.status == ConnectionStatus.CONNECTED
    val hasMore = gallery.scanned < gallery.total
    val pager = rememberPagerState(initialPage = photos.indexOf(preview.item)) { photos.size }
    val selected = photos.getOrNull(pager.settledPage) ?: preview.item
    val shown = photos.getOrNull(pager.currentPage) ?: preview.item

    // A drag that springs back should never start a full resolution transfer.
    LaunchedEffect(pager.settledPage, connected) {
        if (connected && selected.handle != preview.item.handle) select(selected)
    }
    if (connected && hasMore && !gallery.isLoadingObjects && !gallery.blockLimited && gallery.catalogError == null &&
        pager.settledPage >= photos.size - 4) {
        LaunchedEffect(gallery.scanned) { more() }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false
    )) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowCompat.getInsetsController(window, view).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        val full = remember(preview.image) { preview.image?.asImageBitmap() }
        var zoom by remember(preview.id) { mutableFloatStateOf(1f) }
        var translation by remember(preview.id) { mutableStateOf(Offset.Zero) }
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        var controls by remember { mutableStateOf(true) }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().onSizeChanged { viewport = it },
                key = { photos[it].handle.toLong() },
                beyondViewportPageCount = 1,
                userScrollEnabled = connected && zoom <= 1f
            ) { page ->
                val item = photos[page]
                val active = item.handle == preview.item.handle
                val thumbnail = gallery.thumbnails[item.handle]
                LaunchedEffect(item.handle, connected, gallery.isLoadingObjects) {
                    if (connected && thumbnail == null) loadThumbnail(item)
                }
                val small = remember(thumbnail) { decodeThumbnail(thumbnail) }
                val image = if (active) full ?: small else small

                fun transform(focus: Offset, pan: Offset, scale: Float) {
                    if (!active || image == null || viewport.width == 0 || viewport.height == 0) return
                    val center = Offset(viewport.width / 2f, viewport.height / 2f)
                    val next = (zoom * scale).coerceIn(1f, 6f).let { if (it < 1.01f) 1f else it }
                    val candidate = translation + pan + (focus - center - translation) * (1f - next / zoom)
                    val fit = minOf(viewport.width.toFloat() / image.width, viewport.height.toFloat() / image.height)
                    val x = (image.width * fit * next - viewport.width).coerceAtLeast(0f) / 2f
                    val y = (image.height * fit * next - viewport.height).coerceAtLeast(0f) / 2f
                    translation = Offset(candidate.x.coerceIn(-x, x), candidate.y.coerceIn(-y, y))
                    zoom = next
                }

                Box(Modifier.fillMaxSize().clipToBounds()
                    .pointerInput(image, active, preview.id) {
                        detectTapGestures(
                            onTap = { controls = !controls },
                            onDoubleTap = { transform(it, Offset.Zero, if (zoom > 1f) 1f / zoom else 2.5f) }
                        )
                    }
                    .pointerInput(image, active, preview.id) {
                        // One finger at 1x belongs to the pager. Keep the whole pinch
                        // gesture here, even when a finger lifts or zoom returns to 1x.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var pinching = false
                            var panning = false
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } > 1) pinching = true
                                if (!pinching && zoom > 1f && !panning) {
                                    val movement = event.changes.first().position - down.position
                                    panning = movement.getDistance() > viewConfiguration.touchSlop
                                }
                                if (pinching || panning) {
                                    val focus = event.calculateCentroid(useCurrent = false)
                                    if (focus != Offset.Unspecified) {
                                        transform(focus, event.calculatePan(), event.calculateZoom())
                                    }
                                    event.changes.forEach { if (it.pressed) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }) {
                    if (image != null) {
                        Image(image, contentDescription = item.fileName, contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = if (active) zoom else 1f
                                scaleY = scaleX
                                translationX = if (active) translation.x else 0f
                                translationY = if (active) translation.y else 0f
                            })
                    } else if (!active || preview.error == null) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }
            }
            if (controls || preview.error != null) {
                Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .65f))
                    .statusBarsPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar imagen", tint = MaterialTheme.colorScheme.primary)
                    }
                    Text(shown.fileName, Modifier.weight(1f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = Color.White)
                    Text("${pager.currentPage + 1} / ${photos.size}${if (hasMore) "+" else ""}",
                        Modifier.padding(horizontal = 12.dp), color = Color.White,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
            if (preview.image == null && shown.handle == preview.item.handle) {
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = .76f)).navigationBarsPadding().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (preview.error != null) {
                        Text(preview.error, color = MaterialTheme.colorScheme.error)
                        Button(onClick = { select(preview.item) }, enabled = connected) { Text("Reintentar") }
                    } else {
                        Text(if (preview.progress == 100) "Preparando imagen…"
                            else "Cargando en alta calidad… ${preview.progress} %", color = Color.White)
                        if (preview.progress in 1..99) {
                            LinearProgressIndicator(progress = { preview.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        } else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
