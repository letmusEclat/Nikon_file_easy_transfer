package com.nikoneasy.transfer

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CameraSearch(state: AppUiState, chirpMessage: String, cancel: () -> Unit) {
    val title = when (state.status) {
        ConnectionStatus.HANDSHAKING -> "Conectando con la cámara…"
        ConnectionStatus.RECONNECTING -> "Reconectando…"
        else -> "Buscando cámara…"
    }
    Column(Modifier.fillMaxSize()) {
        BackHeader(title, "Cancelar búsqueda", cancel)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val height = maxHeight
            val diameter = minOf(maxWidth * .78f, maxHeight * .56f, 332.dp).coerceAtLeast(155.dp)
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
                .padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                CameraRadar(Modifier.size(diameter))
                Spacer(Modifier.height(22.dp))
                Text(state.device?.model?.takeIf(String::isNotBlank) ?: "Nikon D5600",
                    fontSize = 18.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(14.dp))
                SearchProgress()
                ChirpStatusRow(chirpMessage, Modifier.widthIn(max = 420.dp).padding(start = 20.dp, end = 20.dp, top = 14.dp))
                if (state.status == ConnectionStatus.RECONNECTING) {
                    Text(state.message, Modifier.padding(top = 8.dp), color = Subtext, fontSize = 13.sp)
                }
                OutlinedButton(onClick = cancel, modifier = Modifier.padding(top = 18.dp)) { Text("Cancelar y volver") }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun CameraRadar(modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val loop = rememberInfiniteTransition(label = "Radar")
    val angle by loop.animateFloat(-45f, 315f,
        infiniteRepeatable(tween(3400, easing = LinearEasing)), label = "Barrido")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension * .44f
            val mesh = Color(0xFF414140)
            val stroke = .9.dp.toPx()
            repeat(4) { i ->
                drawCircle(mesh, radius * (.34f + i * .22f), style = Stroke(stroke))
            }
            repeat(4) { i ->
                rotate(i * 45f) {
                    val reach = if (i % 2 == 0) size.minDimension * .495f else radius
                    drawLine(mesh, center - Offset(reach, 0f), center + Offset(reach, 0f), stroke)
                }
            }
            rotate(angle) {
                drawArc(Brush.sweepGradient(
                    0f to Color.Transparent, .76f to Color.Transparent,
                    .9f to accent.copy(alpha = .09f), 1f to accent.copy(alpha = .30f), center = center),
                    startAngle = -86f, sweepAngle = 86f, useCenter = true,
                    topLeft = center - Offset(radius, radius), size = Size(radius * 2, radius * 2))
                drawLine(accent, center, center + Offset(radius, 0f), 1.25.dp.toPx())
            }
        }
        Image(painterResource(R.drawable.radar_camera), null, Modifier.fillMaxWidth(.51f))
    }
}

@Composable
private fun SearchProgress() {
    val accent = MaterialTheme.colorScheme.primary
    val transition = rememberInfiniteTransition(label = "Conexión")
    val position by transition.animateFloat(0f, 1f, infiniteRepeatable(
        animation = tween(1150, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse),
        label = "Búsqueda en curso")
    Canvas(Modifier.width(172.dp).height(9.dp).clip(CircleShape).background(Hairline)
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate }) {
        drawRoundRect(accent, topLeft = Offset(position * size.width / 2, 0f),
            size = Size(size.width / 2, size.height),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2))
    }
}
