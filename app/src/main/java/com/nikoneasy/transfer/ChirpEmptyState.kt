package com.nikoneasy.transfer

import android.animation.ValueAnimator
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class ChirpIllustration(val asset: String, val ratio: Float, val description: String) {
    SLEEPING("chirp_sleep.gif", 560f / 495f, "Chirp dormida con su cámara"),
    FORGETFUL("chirp_forgetful.gif", 640f / 616f, "Chirp olvidadiza")
}

@Composable
internal fun ChirpEmptyState(
    title: String,
    message: String,
    mascot: Boolean,
    modifier: Modifier = Modifier,
    illustration: ChirpIllustration = ChirpIllustration.SLEEPING
) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val height = maxHeight
        val artWidth = minOf(270.dp, maxWidth, ((height - 136.dp) * illustration.ratio).coerceAtLeast(120.dp))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = height)
            .padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (mascot) AnimatedChirp(illustration, Modifier.width(artWidth).aspectRatio(illustration.ratio))
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                lineHeight = 27.sp, textAlign = TextAlign.Center)
            Text(message, Modifier.widthIn(max = 300.dp), fontSize = 15.sp,
                lineHeight = 22.sp, textAlign = TextAlign.Center, color = Subtext)
        }
    }
}

@Composable
private fun AnimatedChirp(illustration: ChirpIllustration, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val play = lifecycle.isAtLeast(Lifecycle.State.STARTED) && ValueAnimator.areAnimatorsEnabled()
    var artwork by remember(context, illustration) { mutableStateOf<Drawable?>(null) }
    LaunchedEffect(context, illustration) {
        artwork = withContext(Dispatchers.IO) {
            try {
                ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets, illustration.asset)).also {
                    if (it is AnimatedImageDrawable) it.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                }
            } catch (error: Exception) {
                ConnectionLog.failure("Animación de la ardilla", error)
                // Keep the same illustration on devices that only decode the first GIF frame.
                runCatching {
                    context.assets.open(illustration.asset).use { input ->
                        BitmapFactory.decodeStream(input)?.let { BitmapDrawable(context.resources, it) }
                    }
                }.getOrNull() ?: when (illustration) {
                    ChirpIllustration.SLEEPING -> context.getDrawable(R.drawable.chirp_sleeping)
                    ChirpIllustration.FORGETFUL -> null
                }
            }
        }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        },
        update = { view ->
            view.contentDescription = illustration.description
            if (view.drawable !== artwork) {
                (view.drawable as? AnimatedImageDrawable)?.stop()
                view.setImageDrawable(artwork)
            }
            val gif = view.drawable as? AnimatedImageDrawable
            if (gif != null) {
                if (play) view.doOnAttach {
                    if (view.drawable === gif && !gif.isRunning) gif.start()
                } else if (gif.isRunning) gif.stop()
            }
        },
        onRelease = { view ->
            (view.drawable as? AnimatedImageDrawable)?.stop()
            view.setImageDrawable(null)
        }
    )
}
