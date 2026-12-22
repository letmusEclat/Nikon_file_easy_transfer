package com.nikoneasy.ptpip

data class GalleryFilter(val kind: ObjectKind? = ObjectKind.JPEG, val stars: Int? = null)

/** Owned by the gallery on the main dispatcher. A failed read never advances the cursor. */
class Catalog {
    private var index: Map<UInt, List<UInt>>? = null
    private var handles = emptyList<UInt>()
    private val samples = mutableMapOf<UInt, CameraObject?>()
    private var oriented = false
    private var target = 0
    private val newestFirst = compareByDescending<CameraObject> { it.capturedAt }
        .thenByDescending { it.handle }
    var scanned = 0
        private set
    var items = emptyList<CameraObject>()
        private set
    val total get() = handles.size
    val pending get() = scanned < total && items.size < target

    fun refresh(snapshot: Map<UInt, List<UInt>>): Boolean {
        if (snapshot == index) return false
        index = snapshot
        handles = snapshot.values.flatten().distinct()
        samples.clear()
        oriented = false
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

    // A PTP handle is an identifier, not a timestamp. Compare the ends of the
    // card's index and reuse those reads when we reach them, including folders.
    private suspend fun orient(fetch: suspend (UInt) -> CameraObject, active: () -> Boolean) {
        if (total > PAGE_SIZE) {
            suspend fun sample(ids: List<UInt>): String? {
                for (id in ids.take(16)) {
                    if (!active()) return null
                    if (id !in samples) samples[id] = read(id, fetch)
                    val date = samples[id]?.capturedAt
                    if (!date.isNullOrBlank()) return date
                }
                return null
            }
            val first = sample(handles)
            val last = sample(handles.asReversed())
            if (!active()) return
            if (first == null || last == null || first <= last) handles = handles.asReversed()
        }
        oriented = true
    }

    suspend fun page(
        fetch: suspend (UInt) -> CameraObject,
        active: () -> Boolean = { true },
        matches: suspend (CameraObject) -> Boolean = { true },
        progress: (Int) -> Unit = {},
        publish: (List<CameraObject>) -> Unit
    ) {
        if (!pending) target = minOf(total, items.size + PAGE_SIZE)
        if (!oriented) orient(fetch, active)
        while (pending && active()) {
            val id = handles[scanned]
            val item = if (id in samples) samples[id] else read(id, fetch)
            if (!active()) return
            val include = item != null && matches(item)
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

    private companion object { const val PAGE_SIZE = 30 }
}
