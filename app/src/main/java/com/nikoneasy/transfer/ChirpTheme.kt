package com.nikoneasy.transfer

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBackIos
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Night = Color(0xFF121212)
internal val Panel = Color(0xFF1C1C1C)
internal val Sun = Color(0xFFFFCC1A)
internal val Mint = Color(0xFF5FD4C4)
internal val Lilac = Color(0xFFC99BFF)
internal val Rose = Color(0xFFFF7E9F)
internal val Subtext = Color(0xFFAAAAAA)
internal val Hairline = Color(0xFF333333)
internal val NavBackground = Color(0xFF181818)

@OptIn(ExperimentalTextApi::class)
private val inter = FontFamily(listOf(400, 500, 600, 700).map {
    Font(R.font.inter, weight = FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

internal val ChirpType = Typography().run {
    Typography(
        bodyLarge = bodyLarge.copy(fontFamily = inter, letterSpacing = 0.sp, lineHeight = 21.sp),
        bodyMedium = bodyMedium.copy(fontFamily = inter, letterSpacing = 0.sp),
        bodySmall = bodySmall.copy(fontFamily = inter, letterSpacing = 0.sp),
        labelLarge = labelLarge.copy(fontFamily = inter, letterSpacing = 0.sp),
        titleMedium = titleMedium.copy(fontFamily = inter), titleLarge = titleLarge.copy(fontFamily = inter)
    )
}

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

internal enum class Destination(val label: String, val tint: Color, val icon: Int) {
    CONNECT("Cámara", Sun, R.drawable.chirp_camera),
    GALLERY("Galería", Mint, R.drawable.chirp_gallery),
    DOWNLOADS("Descargas", Lilac, R.drawable.chirp_downloads),
    SETTINGS("Ajustes", Rose, R.drawable.chirp_settings),
    GUIDE("Guía de conexión", Rose, R.drawable.chirp_downloads),
    EVENTS("Diagnóstico", Rose, R.drawable.chirp_settings)
}

internal val AppUiState.connected get() = status == ConnectionStatus.CONNECTED
internal val AppUiState.model get() = device?.model?.trim()?.removePrefix("NIKON ")?.removePrefix("Nikon ")
    ?.takeIf { it.isNotBlank() } ?: "D5600"

internal fun Modifier.chirpBackdrop(tab: Destination) = drawBehind {
    val ink = tab.tint.copy(alpha = .35f)
    val line = Stroke(1.8.dp.toPx())
    val x = size.width - 40.dp.toPx()
    val y = 110.dp.toPx()
    when (tab) {
        Destination.GALLERY -> for (i in -1..1) {
            drawCircle(ink, 55.dp.toPx(), Offset(x, y + (i * 30 - 10).dp.toPx()), style = line)
        }
        Destination.SETTINGS -> for (i in 0..2) {
            drawRoundRect(ink, Offset(x - (80 - i * 25).dp.toPx(), y - (30 + i * 25).dp.toPx()),
                Size(100.dp.toPx(), 90.dp.toPx()), CornerRadius(14.dp.toPx()), style = line)
        }
        else -> {
            val radii = if (tab == Destination.DOWNLOADS) listOf(90, 62, 28) else listOf(95, 68, 40)
            radii.forEach { drawCircle(ink, it.dp.toPx(), Offset(x, y), style = line) }
        }
    }
}

@Composable
internal fun ChirpHeader(tab: Destination, state: AppUiState, diagnostics: () -> Unit, back: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = if (back == null) 20.dp else 4.dp, end = 20.dp, top = 8.dp, bottom = 6.dp)
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Filled.ArrowBackIos, "Volver al inicio", Modifier.size(20.dp), tint = tab.tint)
        }
        Text(if (tab == Destination.CONNECT) "ChirpLink" else tab.label, Modifier.weight(1f),
            fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.heightIn(min = 44.dp).clickable(onClickLabel = "Abrir diagnóstico", onClick = diagnostics),
            verticalAlignment = Alignment.CenterVertically) {
            val tint = if (state.connected || state.status.connecting) tab.tint else Subtext
            Box(Modifier.size(6.dp).then(if (state.connected) Modifier.background(tint, CircleShape)
                else Modifier.border(1.dp, tint, CircleShape)))
            Spacer(Modifier.width(5.dp))
            Text(when {
                state.connected -> "${state.model} conectada"
                state.status.connecting -> "Conectando…"
                else -> "Sin conexión"
            }, Modifier.widthIn(max = 140.dp), color = tint, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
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
    HorizontalDivider(color = Color(0xFF2A2A2A))
    Row(Modifier.fillMaxWidth().background(NavBackground).padding(horizontal = 8.dp, vertical = 4.dp)
        .selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        for (tab in listOf(Destination.CONNECT, Destination.GALLERY, Destination.DOWNLOADS, Destination.SETTINGS)) {
            val active = selected == tab
            val tint = if (active) tab.tint else Color(0xFF999999)
            Column(Modifier.weight(1f).heightIn(min = 56.dp)
                .selectable(active, role = Role.Tab, onClick = { navigate(tab) }).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(painterResource(tab.icon), null, Modifier.size(24.dp), tint)
                Spacer(Modifier.height(4.dp))
                Text(tab.label, color = tint, fontSize = 11.sp, lineHeight = 14.sp,
                    textAlign = TextAlign.Center, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun ChirpRow(icon: Int, accent: Color, title: String, subtitle: String, value: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Panel, shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Hairline), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(painterResource(icon), null, Modifier.size(22.dp), tint = accent)
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Color.White)
                Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = Subtext)
            }
            if (value == null) Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = accent)
            else Text(value, color = accent, fontSize = 16.sp)
        }
    }
}

@Composable
internal fun ChirpButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Sun, contentColor = Night),
        shape = RoundedCornerShape(14.dp)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ChirpMessage(message: String, modifier: Modifier = Modifier) {
    Text(message, modifier.background(Color.White, RoundedCornerShape(16.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp), color = Night, fontSize = 14.sp,
        lineHeight = 18.sp, textAlign = TextAlign.Center)
}

@Composable
internal fun ChirpPortrait(modifier: Modifier) {
    Image(painterResource(R.drawable.chirp_portrait), "Chirp con su cámara",
        modifier.clip(CircleShape), contentScale = ContentScale.Crop)
}
