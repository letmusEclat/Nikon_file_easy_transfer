package com.nikoneasy.ptpip

import java.time.DateTimeException
import java.time.LocalDate
import java.util.TreeMap

/** Camera timestamps are local wall time. A timezone conversion can move an event to another day. */
val CameraObject.captureDay: LocalDate?
    get() {
        if (capturedAt.length < 8) return null
        val year = capturedAt.substring(0, 4).toIntOrNull() ?: return null
        val month = capturedAt.substring(4, 6).toIntOrNull() ?: return null
        val day = capturedAt.substring(6, 8).toIntOrNull() ?: return null
        if (year < 1) return null
        return try { LocalDate.of(year, month, day) } catch (_: DateTimeException) { null }
    }

data class DayNavigation(
    val older: LocalDate? = null,
    val newer: LocalDate? = null,
    val sequential: Boolean = false
)

internal data class DaySlice(val from: Int, val until: Int, val navigation: DayNavigation)

/**
 * Locate a day on a newest-first camera index. A missing or out-of-order sample
 * invalidates the shortcut, so the caller can keep searching in bounded blocks.
 */
internal suspend fun locateDay(
    size: Int, day: LocalDate, dateAt: suspend (Int) -> LocalDate?
): DaySlice? {
    if (size == 0) return DaySlice(0, 0, DayNavigation())
    val known = TreeMap<Int, LocalDate>()
    suspend fun probe(index: Int): LocalDate? {
        known[index]?.let { return it }
        val date = dateAt(index) ?: return null
        if (known.lowerEntry(index)?.value?.isBefore(date) == true ||
            known.higherEntry(index)?.value?.isAfter(date) == true) return null
        known[index] = date
        return date
    }
    for (k in 0..8) probe((size - 1) * k / 8) ?: return null

    suspend fun boundary(start: Int, strict: Boolean): Int? {
        var low = start
        var high = size
        while (low < high) {
            val mid = low + (high - low) / 2
            val date = probe(mid) ?: return null
            if (date > day || (strict && date == day)) low = mid + 1 else high = mid
        }
        return low
    }
    val start = boundary(0, false) ?: return null
    val end = boundary(start, true) ?: return null
    val newer = if (start > 0) probe(start - 1) ?: return null else null
    val older = if (end < size) probe(end) ?: return null else null
    return DaySlice(start, end, DayNavigation(older, newer))
}
