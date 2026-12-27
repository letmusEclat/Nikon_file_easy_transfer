package com.nikoneasy.ptpip

import java.time.LocalDate

data class GalleryFilter(
    val kind: ObjectKind? = ObjectKind.JPEG,
    val stars: Int? = null,
    val day: LocalDate? = null
)

/** Owned by the gallery on the main dispatcher. A failed read never advances the cursor. */
class Catalog(private val day: LocalDate? = null) {
    private var index: Map<UInt, List<UInt>>? = null
    private var handles = emptyList<UInt>()
    private val samples = mutableMapOf<UInt, CameraObject?>()
    private var prepared = false
    var latestDay: LocalDate? = null
        private set
    private var blockEnd = 0
    var navigation = DayNavigation()
        private set
    private var target = 0
    private val newestFirst = compareByDescending<CameraObject> { it.capturedAt }
        .thenByDescending { it.handle }
    var scanned = 0
        private set
    var items = emptyList<CameraObject>()
        private set
    val total get() = handles.size
    val pending get() = scanned < blockEnd && items.size < target
    val blockLimited get() = scanned < total && scanned == blockEnd && items.size < target

    fun refresh(snapshot: Map<UInt, List<UInt>>): Boolean {
        if (snapshot == index) return false
        index = snapshot
        handles = snapshot.values.flatten().distinct()
        samples.clear()
        prepared = false
        latestDay = null
        blockEnd = 0
        navigation = DayNavigation()
        scanned = 0
        items = emptyList()
        target = 0
        return true
    }

    private suspend fun read(id: UInt, fetch: suspend (UInt) -> CameraObject): CameraObject? = try {
        fetch(id).takeIf { it.isMedia }
    } catch (e: PtpException) {
        if (e.responseCode != 0x2009) throw e
        null // Deleted between GetObjectHandles and GetObjectInfo.
    }

    suspend fun prepare(fetch: suspend (UInt) -> CameraObject, active: () -> Boolean = { true }) {
        if (prepared) return
        suspend fun sample(id: UInt): CameraObject? {
            if (!active()) return null
            if (id !in samples) samples[id] = read(id, fetch)
            return samples[id]
        }
        if (total <= PAGE_SIZE) {
            val dates = handles.associateWith { sample(it)?.captureDay }
            if (!active()) return
            val valid = dates.values.filterNotNull()
            latestDay = valid.maxOrNull()
            if (day != null) {
                navigation = DayNavigation(valid.filter { it < day }.maxOrNull(), valid.filter { it > day }.minOrNull())
                handles = handles.filter { dates[it] == day }
            }
        } else {
            // Handles have no time semantics. Determine card order from actual capture timestamps.
            suspend fun endpoint(ids: List<UInt>): Pair<Int, String>? {
                for ((i, id) in ids.take(16).withIndex()) {
                    if (!active()) return null
                    val item = sample(id) ?: continue
                    if (item.captureDay != null) return i to item.capturedAt
                }
                return null
            }
            val first = endpoint(handles)
            val last = endpoint(handles.asReversed())
            if (!active()) return
            latestDay = samples.values.mapNotNull { it?.captureDay }.maxOrNull()
            val reverse = first == null || last == null || first.second <= last.second
            val ordered = if (reverse) handles.asReversed() else handles
            if (day == null) {
                handles = ordered
            } else {
                val left = (if (reverse) last else first)?.first ?: 0
                val right = total - ((if (reverse) first else last)?.first ?: 0)
                val slice = if (left < right && index?.size == 1) {
                    locateDay(right - left, day) { sample(ordered[left + it])?.captureDay }
                } else null
                if (!active()) return
                navigation = slice?.navigation ?: DayNavigation(sequential = true)
                handles = if (slice == null) ordered else ordered.subList(left + slice.from, left + slice.until)
            }
        }
        prepared = true
    }

    /** Explicit bulk transfer: use the same date bounds without retaining or sorting all objects. */
    suspend fun visit(
        fetch: suspend (UInt) -> CameraObject,
        consume: suspend (CameraObject) -> Unit
    ) {
        prepare(fetch)
        for (id in handles) {
            val item = (if (id in samples) samples[id] else read(id, fetch)) ?: continue
            if (day == null || item.captureDay == day) consume(item)
        }
    }

    suspend fun page(
        fetch: suspend (UInt) -> CameraObject,
        active: () -> Boolean = { true },
        matches: suspend (CameraObject) -> Boolean = { true },
        progress: (Int) -> Unit = {},
        publish: (List<CameraObject>) -> Unit
    ) {
        prepare(fetch, active)
        if (!active()) return
        if (!pending) {
            target = minOf(total, items.size + PAGE_SIZE)
            blockEnd = minOf(total, scanned + MAX_EXAMINED)
        }
        while (pending && active()) {
            val id = handles[scanned]
            val item = if (id in samples) samples[id] else read(id, fetch)
            if (!active()) return
            val include = item != null && (day == null || item.captureDay == day) && matches(item)
            samples.remove(id)
            scanned++
            if (item != null && include) {
                val position = items.binarySearch(item, newestFirst).inv()
                items = items.toMutableList().apply { add(position, item) }
                publish(items)
            }
            if (scanned % 5 == 0 || !pending) progress(scanned)
        }
    }

    private companion object {
        const val PAGE_SIZE = 30
        const val MAX_EXAMINED = 60
    }
}
