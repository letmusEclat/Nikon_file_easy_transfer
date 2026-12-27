package com.nikoneasy.transfer

import android.animation.ValueAnimator
import android.graphics.ImageDecoder
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.random.Random

private const val ART_RATIO = 1278f / 1230f
private val eyeMotion = tween<Offset>(280, easing = CubicBezierEasing(.25f, .9f, .3f, 1.15f))

internal class ChirpGaze(val animated: Boolean) {
    var bounds = Rect.Zero
    val direction = Animatable(Offset.Zero, Offset.VectorConverter)
    val ripple = Animatable(1f)
    var point by mutableStateOf(Offset.Zero)

    suspend fun lookAt(touch: Offset) = coroutineScope {
        val avatar = bounds
        if (avatar.isEmpty) return@coroutineScope
        val eyes = avatar.topLeft + Offset(avatar.width * .547f, avatar.height * .273f)
        val delta = touch - eyes
        val target = delta / maxOf(delta.getDistance(), avatar.width * .25f)
        point = touch
        launch {
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween(600, easing = LinearOutSlowInEasing))
        }
        launch { direction.animateTo(target, eyeMotion) }
        delay(4_000)
        direction.animateTo(Offset.Zero, eyeMotion)
    }
}

@Composable
internal fun rememberChirpGaze(visible: Boolean): ChirpGaze? {
    if (!visible) return null
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val animated = lifecycle == Lifecycle.State.RESUMED && ValueAnimator.areAnimatorsEnabled()
    return remember(animated) { ChirpGaze(animated) }
}

// Observe the initial pass across the full home screen. Buttons and scrolling keep the gesture.
internal fun Modifier.chirpTouches(gaze: ChirpGaze?, accent: Color): Modifier {
    if (gaze == null || !gaze.animated) return this
    return pointerInput(gaze) {
        coroutineScope {
            var last: Job? = null
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val down = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                    val position = down.position
                    last?.cancel()
                    last = launch { gaze.lookAt(position) }
                }
            }
        }
    }.drawWithContent {
        drawContent()
        val t = gaze.ripple.value
        if (t < 1f) {
            val scale = .3f + 1.5f * t
            drawCircle(accent, 12.dp.toPx() * scale, gaze.point,
                alpha = 1f - t, style = Stroke(2.dp.toPx() * scale))
        }
    }
}

private class ChirpLayers(
    val base: ImageBitmap, val face: ImageBitmap, val eyes: ImageBitmap,
    val glints: ImageBitmap, val blink: ImageBitmap
)

@Composable
internal fun InteractiveChirp(gaze: ChirpGaze, modifier: Modifier) {
    val resources = LocalContext.current.resources
    BoxWithConstraints(modifier.aspectRatio(ART_RATIO).onGloballyPositioned {
        gaze.bounds = Rect(it.positionInRoot(), it.size.toSize())
    }) {
        val width = constraints.maxWidth.coerceIn(1, 1278)
        // Decode directly at the size of the portrait instead of keeping five full-size bitmaps.
        var artwork by remember(resources, width) { mutableStateOf<ChirpLayers?>(null) }
        LaunchedEffect(resources, width) {
            artwork = withContext(Dispatchers.IO) {
                fun layer(id: Int) = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resources, id)) { decoder, _, _ ->
                    decoder.setTargetSize(width, (width / ART_RATIO).roundToInt())
                }.asImageBitmap()
                ChirpLayers(layer(R.drawable.chirp_gaze_base), layer(R.drawable.chirp_gaze_cara),
                    layer(R.drawable.chirp_gaze_ojos), layer(R.drawable.chirp_gaze_brillos),
                    layer(R.drawable.chirp_gaze_parpadeo))
            }
        }
        val layers = artwork ?: return@BoxWithConstraints
        var closed by remember(gaze) { mutableStateOf(false) }
        LaunchedEffect(gaze) {
            if (!gaze.animated) return@LaunchedEffect
            delay(2_000)
            while (true) {
                closed = true
                delay(130)
                closed = false
                delay(Random.nextLong(2_370, 5_370))
            }
        }
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "Chirp con su cámara" }) {
            val gazeOffset = gaze.direction.value
            fun layer(image: ImageBitmap, dx: Float, dy: Float) {
                translate(gazeOffset.x * size.width * dx, gazeOffset.y * size.height * dy) {
                    drawImage(image)
                }
            }
            drawImage(layers.base)
            layer(layers.face, .0065f, .006f)
            if (closed) {
                drawImage(layers.blink)
            } else {
                layer(layers.eyes, .0125f, .0105f)
                layer(layers.glints, .0185f, .0155f)
            }
        }
    }
}
