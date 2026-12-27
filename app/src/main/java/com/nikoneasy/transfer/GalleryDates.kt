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
import com.nikoneasy.ptpip.GalleryFilter
import kotlinx.coroutines.isActive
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

internal data class FilterDates(
    val latest: LocalDate? = null,
    val days: DayNavigation = DayNavigation(),
    val failed: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GalleryDatePicker(
    filter: GalleryFilter,
    previewDates: suspend (GalleryFilter) -> FilterDates,
    change: (LocalDate?) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val selected = filter.day
    val key = filter.copy(stars = null)
    var result by remember(key, retry) { mutableStateOf<FilterDates?>(null) }
    LaunchedEffect(key, retry) {
        val dates = previewDates(key)
        if (isActive) result = dates
    }
    val dates = result
    val recent = dates?.latest
    Column(Modifier.fillMaxWidth()) {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Icon(Icons.Filled.CalendarMonth, null, Modifier.size(20.dp))
            Spacer(Modifier.width(7.dp))
            Text(selected?.dayLabel() ?: "Todas las fechas")
        }
        if (selected == null && recent != null) {
            TextButton(onClick = { change(recent) }) { Text("Último día · ${recent.dayLabel()}") }
        }
        if (selected != null) {
            val sequential = dates?.days?.sequential == true
            val older = if (sequential) selected.minusDays(1) else dates?.days?.older
            val newer = if (sequential) selected.plusDays(1) else dates?.days?.newer
            val arrowColors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(colors = arrowColors, enabled = older != null, onClick = { older?.let(change) }) {
                    Icon(Icons.Filled.ChevronLeft, if (sequential) "Día anterior" else "Ir al día anterior con archivos")
                }
                IconButton(colors = arrowColors, enabled = newer != null, onClick = { newer?.let(change) }) {
                    Icon(Icons.Filled.ChevronRight, if (sequential) "Día siguiente" else "Ir al día siguiente con archivos")
                }
                IconButton(colors = arrowColors, onClick = { change(null) }) { Icon(Icons.Filled.Close, "Mostrar todas las fechas") }
            }
        }
        when {
            dates == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Consultando fechas…", style = MaterialTheme.typography.bodySmall)
            }
            dates.failed -> TextButton(onClick = { retry++ }) { Text("Reintentar consulta de fechas") }
            dates.days.sequential -> Text("Fechas sin ordenar. Las flechas avanzan un día a la vez.",
                style = MaterialTheme.typography.bodySmall)
            recent == null -> Text("No hay fechas disponibles para este formato.", style = MaterialTheme.typography.bodySmall)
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
