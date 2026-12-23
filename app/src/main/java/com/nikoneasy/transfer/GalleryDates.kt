package com.nikoneasy.transfer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.DayNavigation
import com.nikoneasy.ptpip.captureDay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale("es"))
private const val DAY_MS = 86_400_000L
internal fun LocalDate.dayLabel(): String = format(dayFormat)

internal data class GalleryEntry(val day: LocalDate?, val file: CameraObject? = null) {
    val key: Any get() = file?.handle?.toLong() ?: "day-$day"
}

internal fun groupByDay(files: List<CameraObject>, selected: LocalDate?) = buildList {
    if (selected != null) {
        files.forEach { add(GalleryEntry(selected, it)) }
    } else {
        files.groupBy { it.captureDay }.forEach { (day, group) ->
            add(GalleryEntry(day))
            group.forEach { add(GalleryEntry(day, it)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GalleryDatePicker(
    selected: LocalDate?, recent: LocalDate?, days: DayNavigation, change: (LocalDate?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.Filled.CalendarMonth, null, Modifier.size(20.dp))
            Spacer(Modifier.width(7.dp))
            Text(selected?.dayLabel() ?: "Todas las fechas")
        }
        Spacer(Modifier.weight(1f))
        if (selected == null) {
            if (recent != null) TextButton(onClick = { change(recent) }) { Text("Último día") }
        } else {
            IconButton(enabled = days.older != null, onClick = { days.older?.let(change) }) {
                Icon(Icons.Filled.ChevronLeft, "Ir al día anterior con archivos")
            }
            IconButton(enabled = days.newer != null, onClick = { days.newer?.let(change) }) {
                Icon(Icons.Filled.ChevronRight, "Ir al día siguiente con archivos")
            }
            IconButton(onClick = { change(null) }) { Icon(Icons.Filled.Close, "Mostrar todas las fechas") }
        }
    }
    if (open) {
        val initial = (selected ?: recent)?.takeIf { it.year in 1900..2100 }?.toEpochDay()?.times(DAY_MS)
        val calendar = rememberDatePickerState(
            initialSelectedDateMillis = initial,
            initialDisplayedMonthMillis = initial
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(enabled = calendar.selectedDateMillis != null, onClick = {
                    calendar.selectedDateMillis?.let { change(LocalDate.ofEpochDay(it / DAY_MS)) }
                    open = false
                }) { Text("Ver día") }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = calendar, title = {
                Text("Fecha en la cámara", Modifier.padding(start = 24.dp, top = 16.dp))
            })
        }
    }
}

// Never launch an unbounded chain of reads when a filter yields a nearly empty grid.
// Observe only a new upward swipe at the bottom, including an empty page.
internal fun Modifier.nextBlockGesture(
    enabled: Boolean, grid: LazyGridState, empty: Boolean, more: () -> Unit
): Modifier {
    if (!enabled) return this
    return semantics {
        customActions = listOf(CustomAccessibilityAction("Buscar en el siguiente bloque") { more(); true })
    }.pointerInput(grid, empty) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (!empty && grid.canScrollForward) return@awaitEachGesture
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val touch = event.changes.singleOrNull() ?: break
                if (!touch.pressed) break
                val delta = touch.position - down.position
                if (abs(delta.x) > abs(delta.y) && abs(delta.x) > viewConfiguration.touchSlop) break
                if (-delta.y > 48.dp.toPx()) {
                    more()
                    break
                }
            }
        }
    }
}
