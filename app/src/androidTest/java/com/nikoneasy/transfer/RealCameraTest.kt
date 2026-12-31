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
import com.nikoneasy.ptpip.GalleryFilter
import com.nikoneasy.ptpip.captureDay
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
        if (mode !in setOf("production", "gallery", "viewer", "navigation", "screens", "dates", "nfc")) {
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
        error?.stackTrace?.firstOrNull { it.className.startsWith(RealCameraTest::class.java.name) }?.let {
            log("Fallo en ${it.methodName} · línea ${it.lineNumber}")
        }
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
                    if (parent.isClickable) return parent.isEnabled && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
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

    private suspend fun captureArea(activity: MainActivity, area: Rect, width: Int, height: Int): Bitmap {
        val pixels = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val result = CompletableDeferred<Int>()
        PixelCopy.request(activity.window, area, pixels, { result.complete(it) }, Handler(Looper.getMainLooper()))
        check(withTimeout(2_000) { result.await() } == PixelCopy.SUCCESS)
        return pixels
    }

    private suspend fun controlBounds(
        label: String, matches: (AccessibilityNodeInfo) -> Boolean = { true }
    ): Rect = withTimeout(5_000) {
        withContext(Dispatchers.IO) {
            val automation = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            val bounds = Rect()
            fun find(node: AccessibilityNodeInfo) {
                if (node.text?.toString()?.lines()?.any { it.trim() == label } == true || node.contentDescription?.toString() == label) {
                    var target: AccessibilityNodeInfo? = node
                    while (target != null && !matches(target)) target = target.parent
                    target?.getBoundsInScreen(bounds)
                }
                for (index in 0 until node.childCount) {
                    if (!bounds.isEmpty) break
                    node.getChild(index)?.let { find(it) }
                }
            }
            while (bounds.isEmpty) {
                val root = automation.rootInActiveWindow
                if (root?.packageName?.toString() == targetContext.packageName) {
                    find(root)
                }
                if (bounds.isEmpty) delay(100)
            }
            bounds
        }
    }

    private suspend fun tap(x: Int, y: Int) = withContext(Dispatchers.IO) {
        val root = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).rootInActiveWindow
        check(root?.packageName?.toString() == targetContext.packageName)
        val start = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { sendPointerSync(event) } finally { event.recycle() }
        }
    }

    private suspend fun verifyGaze(activity: MainActivity) {
        log("Buscando el avatar en Cámara")
        val art = controlBounds("Chirp con su cámara")
        log("Avatar visible · $art")
        if (!ValueAnimator.areAnimatorsEnabled()) return
        fun x(fraction: Float) = art.left + (fraction * art.width()).toInt()
        fun y(fraction: Float) = art.top + (fraction * art.height()).toInt()
        val eyes = Rect(x(.404f), y(.208f), x(.691f), y(.333f))
        val origin = IntArray(2)
        activity.window.decorView.getLocationOnScreen(origin)
        eyes.offset(-origin[0], -origin[1])

        // Measure the two dark pupils in the rendered image. Skip a frame during a blink.
        suspend fun pupils(): Pair<Float, Float> = withTimeout(1_500) {
            var count: Int
            var sumX: Int
            var sumY: Int
            do {
                count = 0
                sumX = 0
                sumY = 0
                val frame = captureArea(activity, Rect(eyes), 144, 60)
                for (row in 0 until frame.height) for (column in 0 until frame.width) {
                    if (android.graphics.Color.red(frame.getPixel(column, row)) < 110) {
                        count++
                        sumX += column
                        sumY += row
                    }
                }
                frame.recycle()
                if (count < 1_200) delay(60)
            } while (count < 1_200)
            sumX.toFloat() / count to sumY.toFloat() / count
        }

        delay(180)
        val rest = pupils()
        tap(x(.05f), y(.273f))
        delay(380)
        val left = pupils()
        tap(x(.95f), y(.273f))
        delay(380)
        val right = pupils()
        tap(x(.547f), y(.88f))
        delay(380)
        val down = pupils()
        log("Ojos · centro $rest · izquierda $left · derecha $right · abajo $down")
        check(left.first < rest.first - 3f && right.first > rest.first + 3f && down.second > rest.second + 2f)
        delay(4_200)
        val returned = pupils()
        check(kotlin.math.abs(returned.first - rest.first) < 1.5f && kotlin.math.abs(returned.second - rest.second) < 1.5f)
        log("Mirada y regreso al centro confirmados")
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
            return captureArea(activity, rect, 96, (96 / ratio).toInt())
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

    // Sample only the selected tab and its controls, never a photo or the full window.
    private suspend fun verifyYellow(activity: MainActivity, tab: String, control: String) {
        val yellow = 0xfff6e04d.toInt()
        check(activity.getColor(R.color.chirp_yellow) == yellow)
        val origin = IntArray(2)
        activity.window.decorView.getLocationOnScreen(origin)
        suspend fun measure(bounds: Rect): Int {
            bounds.offset(-origin[0], -origin[1])
            val frame = captureArea(activity, bounds, bounds.width(), bounds.height())
            try {
                val row = IntArray(frame.width)
                var count = 0
                for (y in 0 until frame.height) {
                    frame.getPixels(row, 0, frame.width, 0, y, frame.width, 1)
                    count += row.count { it == yellow }
                }
                return count
            } finally {
                frame.recycle()
            }
        }
        val selected = controlBounds(tab) { it.isSelected }
        val action = controlBounds(control) { it.isClickable }
        // Wait for the touch ripple to clear before matching the exact accent color.
        delay(350)
        val tabPixels = measure(selected)
        val actionPixels = measure(action)
        log("$tab · #F6E04D · pestaña=$tabPixels · $control=$actionPixels")
        check(tabPixels > 0 && actionPixels > 0)
    }

    private suspend fun prepareDisconnected(vm: MainViewModel) {
        val initial = withTimeout(5_000) { vm.state.first { it.settingsLoaded } }
        if (initial.settings.connectOnOpen && initial.settings.ssid.isNotBlank()) {
            // Cancel the startup search without changing the user's preference.
            val link = withTimeout(10_000) { vm.state.first { it.status != ConnectionStatus.IDLE } }
            check(link.status.connecting)
            vm.disconnect()
            withTimeout(5_000) { vm.state.first { it.status == ConnectionStatus.DISCONNECTED } }
        } else check(initial.status == ConnectionStatus.IDLE)
    }

    private suspend fun checkScreens(activity: MainActivity) {
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        prepareDisconnected(vm)
        awaitControl("ChirpLink")
        awaitControl("Estamos sin conexión.")
        awaitControl("Buscar")
        android.nfc.NfcAdapter.getDefaultAdapter(activity)?.let { adapter ->
            awaitControl("Usar NFC", click = true)
            awaitControl(if (adapter.isEnabled) "Acércame a tu Nikon…" else "¡Activa el NFC de tu celular!")
            awaitControl("Chirp con su cámara")
            awaitControl("Cancelar", click = true)
            awaitControl("Estamos sin conexión.")
            awaitControl("Buscar")
            check(!vm.state.value.status.connecting)
            log("Cancelación NFC confirmada")
        }
        verifyGaze(activity)
        verifyYellow(activity, "Cámara", "Descargar fotos")
        val downloads = controlBounds("Descargar fotos")
        tap(downloads.centerX(), downloads.centerY())
        awaitControl("No hay fotos que mostrar")
        awaitControl("Buscar")
        verifyChirp(activity, "Chirp olvidadiza", 640f / 616f)
        verifyYellow(activity, "Galería", "Buscar")
        log("Galería sin conexión confirmada")
        awaitControl("Descargas", click = true)
        // "Ver galería" is also shown while MediaStore is still loading.
        withTimeout(10_000) {
            while (!galleryAction(label = "Aún no hay descargas") && !galleryAction(label = "Compartir")) {
                check(!galleryAction(label = "No se pudieron consultar las descargas."))
                delay(200)
            }
        }
        val emptyDownloads = galleryAction(label = "Aún no hay descargas")
        if (emptyDownloads) {
            verifyChirp(activity, "Chirp dormida con su cámara", 560f / 495f)
        }
        verifyYellow(activity, "Descargas", if (emptyDownloads) "Ver galería" else "Compartir")
        log("Descargas locales confirmadas")
        awaitControl("Ajustes", click = true)
        awaitControl("Guardar en")
        verifyYellow(activity, "Ajustes", "Guardar en")
        awaitControl("Enlace automático")
        check(!galleryAction(label = "Mascota") && !galleryAction(label = "Mensajes y animaciones"))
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

    private suspend fun checkDates(vm: MainViewModel, first: AppUiState) {
        val latest = first.objects.mapNotNull { it.captureDay }.maxOrNull() ?: error("Sin fechas")
        val emptyDay = latest.plusDays(1)
        vm.setFilter(GalleryFilter(day = emptyDay))
        val empty = withTimeout(20_000) { vm.state.first { it.filter.day == emptyDay && !it.isLoadingObjects } }
        check(empty.catalogError == null && empty.objects.isEmpty() && empty.days.older == latest)
        val older = "Ir al día anterior con archivos"
        val newer = "Ir al día siguiente con archivos"
        awaitControl("Filtros de la galería", click = true)
        awaitControl("Restablecer filtros", click = true)
        awaitControl("Último día · ${latest.dayLabel()}", click = true)
        awaitControl(latest.dayLabel())
        awaitControl(older, click = true)
        awaitControl(newer, click = true)
        awaitControl(latest.dayLabel())
        awaitControl(older, click = true)
        withTimeout(10_000) { while (galleryAction(label = latest.dayLabel())) delay(100) }
        check(vm.state.value.filter.day == emptyDay)
        awaitControl("Aplicar", click = true)
        val result = withTimeout(30_000) {
            vm.state.first { it.filter.day != emptyDay && !it.isLoadingObjects }
        }
        val day = requireNotNull(result.filter.day)
        check(day < latest && result.days.newer == latest && result.catalogError == null)
        check(result.objects.isNotEmpty() && result.objects.all { it.captureDay == day })
        log("Navegación de fechas confirmada · $latest → $day → $latest → $day · ${result.objects.size} fotos")
    }

    private suspend fun runGallery(activity: MainActivity) {
        val app = (targetContext.applicationContext as NikonTransferApp).container
        val session = app.session
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        try {
            withTimeout(5_000) { vm.state.first { it.settings.ssid.isNotBlank() } }
            if (mode == "nfc") {
                prepareDisconnected(vm)
                check(android.nfc.NfcAdapter.getDefaultAdapter(activity)?.isEnabled == true)
                val before = ConnectionLog.lines.value.toSet()
                awaitControl("Usar NFC", click = true)
                awaitControl("Acércame a tu Nikon…")
                log("Acerca el celular a la marca N y activa el Wi‑Fi de la Nikon tras el toque")
                withTimeout(40_000) {
                    while (!galleryAction(label = "¡Encontré tu Nikon!")) delay(80)
                    ConnectionLog.lines.first { lines ->
                        lines.any { it !in before && it.contains("NFC · iniciando conexión con la red guardada") }
                    }
                }
                log("Lectura NFC confirmada")
            } else awaitControl("Buscar", click = true)
            withTimeout(150_000) {
                val link = session.state.first { it.status in setOf(ConnectionStatus.CONNECTED, ConnectionStatus.ERROR) }
                check(link.status == ConnectionStatus.CONNECTED)
                check(link.device?.model?.contains("D5600", true) == true)
                log("D5600 confirmada · sesión ${link.generation}")
                awaitControl("Filtros de la galería")
                log("Galería automática confirmada")
                if (mode == "nfc") {
                    check(session.state.value == link && app.client.hasEventChannel)
                    return@withTimeout
                }
                if (mode == "navigation") {
                    awaitControl("Volver al inicio", click = true)
                    awaitControl("Descargar fotos")
                    awaitControl("¡Estamos conectados!")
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
                if (mode == "dates") {
                    checkDates(vm, first)
                    check(session.state.value == link)
                    return@withTimeout
                }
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
