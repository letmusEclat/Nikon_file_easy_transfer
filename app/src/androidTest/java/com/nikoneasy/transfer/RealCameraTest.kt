package com.nikoneasy.transfer

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.ViewModelProvider
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import android.view.MotionEvent
import android.view.InputDevice
import com.nikoneasy.ptpip.Catalog
import com.nikoneasy.ptpip.ObjectKind
import com.nikoneasy.ptpip.isMedia
import com.nikoneasy.ptpip.isSessionFailure
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.io.OutputStream

/** Explicit, read-only camera check. Runs only on a phone with a configured camera. */
class RealCameraTest : Instrumentation() {
    private var mode = ""
    private val started = SystemClock.elapsedRealtime()

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        mode = arguments?.getString("mode").orEmpty()
        start()
    }

    private fun log(text: String) {
        val line = "HW $mode +${SystemClock.elapsedRealtime() - started}ms $text"
        ConnectionLog.add(line)
        sendStatus(1, Bundle().apply { putString("stream", "$line\n") })
    }

    override fun onStart() {
        if (mode !in setOf("production", "gallery", "viewer", "navigation", "screens")) {
            finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "Specify -e mode before testing hardware") })
            return
        }
        val outcome = runCatching {
            val activity = startActivitySync(Intent(targetContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            runOnMainSync { activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
            runBlocking { withContext(Dispatchers.Main.immediate) {
                when (mode) {
                    "screens" -> checkScreens(activity as MainActivity)
                    "production" -> runCamera()
                    else -> runGallery(activity as MainActivity)
                }
            } }
        }
        val error = outcome.exceptionOrNull()
        val result = if (error == null) "OK" else "FALLO ${error.javaClass.simpleName}"
        log(result)
        finish(if (error == null) Activity.RESULT_OK else Activity.RESULT_CANCELED,
            Bundle().apply { putString("stream", "$result\n") })
    }

    private suspend fun galleryAction(
        scroll: Boolean = false, label: String? = null, click: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val root = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).rootInActiveWindow
            ?: return@withContext false
        if (root.packageName?.toString() != targetContext.packageName) return@withContext false
        fun perform(node: AccessibilityNodeInfo): Boolean {
            if (scroll && node.isScrollable) {
                return node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            }
            if (label != null && (node.text?.toString()?.lines()?.any { it.trim() == label } == true || node.contentDescription?.toString() == label)) {
                if (!click) return true
                var parent: AccessibilityNodeInfo? = node
                while (parent != null) {
                    if (parent.isClickable) return parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    parent = parent.parent
                }
            }
            for (i in 0 until node.childCount) {
                if (perform(node.getChild(i) ?: continue)) return true
            }
            return false
        }
        perform(root)
    }

    private suspend fun awaitControl(label: String, click: Boolean = false) {
        withTimeout(10_000) {
            while (!galleryAction(label = label, click = click)) delay(200)
        }
    }

    private suspend fun verifyChirp(activity: MainActivity, description: String, ratio: Float) {
        fun find(view: View): ImageView? {
            if (view is ImageView && view.contentDescription == description) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) {
                find(view.getChildAt(i))?.let { return it }
            }
            return null
        }
        val image = withTimeout(6_000) {
            var found = find(activity.window.decorView)
            while (found?.drawable == null || !found.isShown || found.width == 0) {
                delay(100)
                found = find(activity.window.decorView)
            }
            found
        }
        val drawable = image.drawable
        check(kotlin.math.abs(drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight - ratio) < 0.01f) {
            "La ilustración no corresponde a $description"
        }
        if (!ValueAnimator.areAnimatorsEnabled()) {
            log("Ardilla visible con animaciones desactivadas")
            return
        }
        val gif = drawable as? AnimatedImageDrawable ?: error("Se esperaba un GIF animado")
        check(gif.isRunning && gif.repeatCount == AnimatedImageDrawable.REPEAT_INFINITE)
        // Compare only the mascot area. No screenshots are saved or sent off the phone.
        suspend fun frame(): Bitmap {
            val xy = IntArray(2)
            image.getLocationInWindow(xy)
            val rect = Rect(xy[0], xy[1], xy[0] + image.width, xy[1] + image.height)
            val pixels = Bitmap.createBitmap(96, (96 / ratio).toInt(), Bitmap.Config.ARGB_8888)
            val result = CompletableDeferred<Int>()
            PixelCopy.request(activity.window, rect, pixels, { result.complete(it) }, Handler(Looper.getMainLooper()))
            check(withTimeout(2_000) { result.await() } == PixelCopy.SUCCESS)
            return pixels
        }
        delay(250)
        val first = frame()
        withTimeout(5_000) {
            do {
                delay(175)
                val current = frame()
                val changed = !first.sameAs(current)
                current.recycle()
            } while (!changed)
        }
        first.recycle()
        log("GIF en movimiento confirmado · $description")
    }

    private suspend fun checkScreens(activity: MainActivity) {
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        withTimeout(5_000) { vm.state.first { it.settingsLoaded } }
        check(!vm.state.value.settings.connectOnOpen && vm.state.value.status == ConnectionStatus.IDLE)
        awaitControl("ChirpLink")
        awaitControl("Galería", click = true)
        awaitControl("No hay fotos que mostrar")
        awaitControl("Conectar cámara")
        if (vm.state.value.settings.mascot) verifyChirp(activity, "Chirp olvidadiza", 640f / 616f)
        log("Galería sin conexión confirmada")
        awaitControl("Descargas", click = true)
        withTimeout(10_000) {
            while (!galleryAction(label = "Ver galería") && !galleryAction(label = "Compartir")) delay(200)
        }
        check(!galleryAction(label = "No se pudieron consultar las descargas."))
        if (vm.state.value.settings.mascot && galleryAction(label = "Aún no hay descargas")) {
            verifyChirp(activity, "Chirp dormida con su cámara", 560f / 495f)
        }
        log("Descargas locales confirmadas")
        awaitControl("Ajustes", click = true)
        awaitControl("Guardar en")
        awaitControl("Enlace automático")
        awaitControl("Cámara", click = true)
        awaitControl("ChirpLink")
        log("Ajustes e inicio confirmados")
    }

    private suspend fun verifyViewer(vm: MainViewModel, activity: MainActivity) {
        val photos = vm.state.value.objects.filter { it.kind == ObjectKind.JPEG || it.kind == ObjectKind.RAW }
        check(photos.size >= 2)
        val width = activity.window.decorView.width.toFloat()
        val height = activity.window.decorView.height.toFloat()
        suspend fun swipe(forward: Boolean) = withContext(Dispatchers.IO) {
            val root = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).rootInActiveWindow
            check(root?.packageName?.toString() == targetContext.packageName)
            val start = SystemClock.uptimeMillis()
            for (i in 0..16) {
                val action = when (i) {
                    0 -> MotionEvent.ACTION_DOWN
                    16 -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val x = if (forward) 0.85f - 0.7f * i / 16 else 0.15f + 0.7f * i / 16
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x * width, height / 2, 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { sendPointerSync(event) } finally { event.recycle() }
                delay(16)
            }
        }
        vm.openPhoto(photos[0])
        withTimeout(45_000) { vm.photo.first { it?.item == photos[0] && it.image != null } }
        delay(500)
        swipe(true)
        withTimeout(5_000) { vm.photo.first { it?.item == photos[1] } }
        log("Avance en visor confirmado")
        delay(700)
        swipe(false)
        withTimeout(5_000) { vm.photo.first { it?.item == photos[0] } }
        withTimeout(45_000) { vm.photo.first { it?.item == photos[0] && it.image != null } }
        log("Regreso a la primera foto en alta calidad confirmado")
        vm.closePhoto()
    }

    private suspend fun runGallery(activity: MainActivity) {
        val app = (targetContext.applicationContext as NikonTransferApp).container
        val session = app.session
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        try {
            withTimeout(5_000) { vm.state.first { it.settings.ssid.isNotBlank() } }
            awaitControl("Conectar a la cámara", click = true)
            withTimeout(150_000) {
                val link = session.state.first { it.status in setOf(ConnectionStatus.CONNECTED, ConnectionStatus.ERROR) }
                check(link.status == ConnectionStatus.CONNECTED)
                check(link.device?.model?.contains("D5600", true) == true)
                log("D5600 confirmada · sesión ${link.generation}")
                awaitControl("Filtros de la galería")
                log("Galería automática confirmada")
                if (mode == "navigation") {
                    awaitControl("Volver al inicio", click = true)
                    awaitControl("Descargar fotos")
                    log("Flecha de regreso confirmada")
                    awaitControl("Descargar fotos", click = true)
                    awaitControl("Filtros de la galería")
                    withTimeout(30_000) { vm.state.first { it.objects.isNotEmpty() && !it.isLoadingObjects } }
                    withContext(Dispatchers.IO) { sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK) }
                    awaitControl("Descargar fotos")
                    delay(1_000)
                    check(galleryAction(label = "Descargar fotos"))
                    check(session.state.value == link && app.client.hasEventChannel)
                    log("Regreso de Android confirmado con la misma sesión")
                    return@withTimeout
                }
                val first = vm.state.first { it.objects.isNotEmpty() && !it.isLoadingObjects && it.thumbnails.isNotEmpty() }
                if (mode == "viewer") {
                    verifyViewer(vm, activity)
                    check(session.state.value == link)
                    return@withTimeout
                }
                check(first.objects.size == 30 && first.scanned < first.total)
                log("Galería abierta · ${first.objects.size} archivos · ${first.total} objetos")
                repeat(12) {
                    if (vm.state.value.objects.size == first.objects.size && !vm.state.value.isLoadingObjects) {
                        galleryAction(scroll = true)
                        delay(700)
                    }
                }
                val next = withTimeout(20_000) {
                    vm.state.first { it.objects.size > first.objects.size && !it.isLoadingObjects }
                }
                check(next.objects.all { it.isMedia })
                check(next.objects.map { it.handle }.distinct().size == next.objects.size)
                val dates = next.objects.map { it.capturedAt }.filter { it.isNotBlank() }
                check(dates.isNotEmpty() && dates == dates.sortedDescending())
                log("Scroll automático · ${next.objects.size} archivos · ${dates.size} fechas en orden descendente")
                delay(4_000)
                check(session.state.value == link)
                log("Inicio de pausa de 45 s sin interacción")
                delay(45_000)
                check(session.state.value == link && app.client.hasEventChannel)
                val item = next.objects.first()
                check(app.client.metadata(item.handle) == item)
                check(session.state.value == link && app.client.hasEventChannel)
                log("Misma sesión activa tras 45 s y lectura confirmada")
            }
        } finally {
            log("Fin de la prueba · cierre solicitado")
            withContext(NonCancellable) { session.disconnectAndWait() }
        }
    }

    private suspend fun runCamera() {
        val settings = SettingsStore(targetContext).settings.first()
        require(settings.ssid.isNotBlank())
        val app = (targetContext.applicationContext as NikonTransferApp).container
        val session = app.session
        val client = app.client
        val catalog = Catalog()
        try {
            log("Solicitando Wi-Fi")
            session.connect(settings)
            withTimeout(150_000) {
                while (true) {
                    val link = session.state.first {
                        it.status == ConnectionStatus.CONNECTED || it.status == ConnectionStatus.ERROR ||
                            it.status == ConnectionStatus.DISCONNECTED
                    }
                    check(link.status == ConnectionStatus.CONNECTED) { link.message }
                    check(link.device?.model?.contains("D5600", ignoreCase = true) == true)
                    log("D5600 confirmada · sesión ${link.generation}")
                    try {
                        catalog.refresh(client.storageIds().associateWith { client.handles(it) })
                        log("Índice de ${catalog.total} objetos")
                        if (catalog.items.isEmpty() || catalog.pending) {
                            catalog.page(client::metadata) { check(it.last().isMedia) }
                        }
                        log("Revisados ${catalog.scanned} · archivos ${catalog.items.size} · omitidos ${catalog.scanned - catalog.items.size}")
                        val item = catalog.items.firstOrNull {
                            it.kind in setOf(ObjectKind.JPEG, ObjectKind.RAW) && it.size in 1L..67108864L
                        } ?: error("Sin imagen transferible en la página")
                        val thumb = client.getThumbnail(item.handle)
                        check(thumb.isNotEmpty())
                        log("Miniatura de ${thumb.size} bytes")
                        var count = 0L
                        val sink = object : OutputStream() {
                            override fun write(b: Int) { count++ }
                            override fun write(b: ByteArray, off: Int, len: Int) { count += len }
                        }
                        client.downloadObject(item.handle, sink, item.size)
                        check(count == item.size)
                        log("${item.kind} verificado por longitud · $count bytes, sin guardar")
                        check(client.metadata(item.handle) == item)
                        check(client.hasEventChannel && session.state.value == link)
                        log("Sesión activa después de la transferencia")
                        break
                    } catch (e: Exception) {
                        if (!e.isSessionFailure) throw e
                        log("Interrupción ${e.javaClass.simpleName} · revisados ${catalog.scanned}")
                        session.recover(link.generation)
                    }
                }
            }
        } finally {
            log("Fin de la prueba · cierre solicitado")
            withContext(NonCancellable) { session.disconnectAndWait() }
        }
    }
}
