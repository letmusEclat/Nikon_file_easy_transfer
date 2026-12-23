package com.nikoneasy.transfer

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Night = Color(0xFF121212)
internal val Panel = Color(0xFF1F1F1E)
internal val Sun = Color(0xFFF6E04D)
internal val Subtext = Color(0xFFB7B7B5)
internal val Hairline = Color(0xFF393938)

internal val ChirpColors = darkColorScheme(
    primary = Sun, onPrimary = Night, primaryContainer = Sun, onPrimaryContainer = Night,
    secondary = Sun, onSecondary = Night, secondaryContainer = Color(0xFF393621),
    onSecondaryContainer = Sun, tertiary = Sun, background = Night, onBackground = Color.White,
    surface = Panel, onSurface = Color.White, surfaceTint = Panel,
    surfaceVariant = Color(0xFF2A2A29), onSurfaceVariant = Subtext,
    surfaceContainerLowest = Night, surfaceContainerLow = Panel, surfaceContainer = Panel,
    surfaceContainerHigh = Color(0xFF292928), surfaceContainerHighest = Color(0xFF30302F),
    outline = Color(0xFF797977), outlineVariant = Hairline
)

internal enum class Destination(val label: String) {
    CONNECT("Conectar"), GALLERY("Fotos"), GUIDE("Guía de conexión"),
    SETTINGS("Ajustes"), EVENTS("Diagnóstico")
}

@Composable
internal fun ChirpHeader(onEvents: () -> Unit, onSettings: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel).heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BrandMark()
        Text("Nikon ChirpLink", Modifier.weight(1f).padding(start = 10.dp),
            fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        IconButton(onClick = onEvents) {
            Icon(Icons.Outlined.NotificationsNone, "Actividad y diagnóstico", Modifier.size(25.dp))
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Outlined.Settings, "Ajustes de conexión", Modifier.size(24.dp))
        }
    }
    HorizontalDivider(color = Hairline, thickness = 0.5.dp)
}

@Composable
private fun BrandMark() {
    val type = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.ITALIC)
            color = android.graphics.Color.BLACK
            textAlign = Paint.Align.CENTER
        }
    }
    Canvas(Modifier.size(34.dp).clipToBounds().background(Sun)) {
        val edge = size.width
        for (i in 0..10) {
            val start = edge * (.33f + .085f * i)
            drawLine(Color.White.copy(alpha = .78f), Offset(0f, start),
                Offset(start, 0f), edge * (.012f + .002f * i))
        }
        type.textSize = edge * .35f
        type.textScaleX = 1f
        type.textScaleX = .9f * edge / type.measureText("Nikon")
        drawContext.canvas.nativeCanvas.drawText("Nikon", edge * .48f, edge * .93f, type)
    }
}

@Composable
internal fun BackHeader(title: String, backLabel: String, back: () -> Unit) {
    Box(Modifier.fillMaxWidth().background(Panel).heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
        IconButton(onClick = back, Modifier.align(Alignment.CenterStart).padding(start = 6.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBackIos, backLabel, tint = Sun, modifier = Modifier.size(22.dp))
        }
        Text(title, Modifier.padding(horizontal = 52.dp, vertical = 10.dp),
            fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
    }
    HorizontalDivider(color = Hairline, thickness = 0.5.dp)
}

@Composable
internal fun ChirpNavigation(selected: Destination, navigate: (Destination) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel).height(58.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically) {
        for (tab in listOf(Destination.CONNECT, Destination.GALLERY, Destination.GUIDE, Destination.SETTINGS)) {
            val current = tab == selected
            val tint = if (current) Sun else Color(0xFF929290)
            Box(Modifier.weight(1f).fillMaxHeight()
                .selectable(current, role = Role.Tab, onClick = { navigate(tab) })
                .semantics { contentDescription = tab.label }, contentAlignment = Alignment.Center) {
                when (tab) {
                    Destination.CONNECT -> Icon(Icons.Filled.PhotoCamera, null, Modifier.size(30.dp), tint)
                    Destination.GALLERY -> Icon(Icons.Filled.Image, null, Modifier.size(29.dp), tint)
                    Destination.GUIDE -> ChirpMark(tint)
                    Destination.SETTINGS -> Icon(Icons.Outlined.Settings, null, Modifier.size(27.dp), tint)
                    Destination.EVENTS -> Unit
                }
            }
        }
    }
}

@Composable
private fun ChirpMark(tint: Color) {
    Canvas(Modifier.size(28.dp)) {
        withTransform({ scale(size.width / 28f, size.height / 28f, Offset.Zero) }) {
            val silhouette = Path().apply {
                moveTo(4f, 10f)
                cubicTo(1f, 3f, 7f, 0f, 11f, 5f)
                quadraticTo(14f, 4f, 17f, 5f)
                cubicTo(21f, 0f, 27f, 3f, 24f, 10f)
                cubicTo(32f, 29f, -4f, 29f, 4f, 10f)
                close()
            }
            drawPath(silhouette, tint)
            for (x in listOf(9f, 19f)) drawCircle(Panel, 2f, Offset(x, 14f))
            drawCircle(Panel, 1.1f, Offset(14f, 17.5f))
            drawLine(Panel, Offset(5.5f, 6f), Offset(7f, 8f), 1.25f)
            drawLine(Panel, Offset(22.5f, 6f), Offset(21f, 8f), 1.25f)
        }
    }
}
