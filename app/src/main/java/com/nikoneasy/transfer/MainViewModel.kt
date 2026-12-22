package com.nikoneasy.transfer

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.Catalog
import com.nikoneasy.ptpip.GalleryFilter
import com.nikoneasy.ptpip.ObjectKind
import com.nikoneasy.ptpip.DeviceSummary
import com.nikoneasy.transfer.service.TransferService
import kotlinx.coroutines.Job
import com.nikoneasy.ptpip.isSessionFailure
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AppUiState(
    val status: ConnectionStatus = ConnectionStatus.IDLE,
    val message: String = "Configura la red Wi-Fi de tu cámara",
    val settings: CameraSettings = CameraSettings(),
    val device: DeviceSummary? = null,
    val objects: List<CameraObject> = emptyList(),
    val thumbnails: Map<UInt, ByteArray> = emptyMap(),
    val selected: Set<UInt> = emptySet(),
    val filter: GalleryFilter = GalleryFilter(),
    val ratings: Map<UInt, Int?> = emptyMap(),
    val unreadable: Int = 0,
    val loadingThumbnails: Set<UInt> = emptySet(),
    val isLoadingObjects: Boolean = false,
    val total: Int = 0,
    val scanned: Int = 0,
    val catalogError: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as NikonTransferApp).container
    private val settingsStore = SettingsStore(application)
    private val mutableState = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = mutableState.asStateFlow()
    private val session = container.session
    private var catalog = Catalog()
    private val metadata = mutableMapOf<UInt, CameraObject>()
    private var indexed = false
    private var requested = false
    private var pageJob: Job? = null
    private val thumbnails = mutableMapOf<UInt, Job>()
    private var generation = -1L

    private fun stopReads() {
        pageJob?.cancel()
        thumbnails.values.toList().forEach { it.cancel() }
        thumbnails.clear()
        metadata.clear()
        indexed = false
        mutableState.update { it.copy(isLoadingObjects = false, loadingThumbnails = emptySet(), ratings = emptyMap()) }
    }

    init {
        viewModelScope.launch {
            settingsStore.settings.collect { value ->
                session.updatePolicy(value)
                mutableState.update { it.copy(settings = value) }
            }
        }
        viewModelScope.launch {
            session.state.collect { link ->
                val changed = link.generation != generation
                if (changed) stopReads()
                generation = link.generation
                if (link.device != state.value.device) resetCatalog()
                mutableState.update { it.copy(status = link.status, message = link.message, device = link.device) }
                if (link.status == ConnectionStatus.CONNECTED && requested) loadObjects()
            }
        }
    }

    fun updateSettings(value: CameraSettings) {
        mutableState.update { it.copy(settings = value) }
        viewModelScope.launch { settingsStore.save(value) }
    }

    fun connect() {
        viewModelScope.launch { session.connect(settingsStore.settings.first()) }
    }

    fun disconnect() {
        requested = false
        session.disconnect()
    }

    private fun resetCatalog() {
        catalog = Catalog()
        indexed = false
        clearItems()
    }

    private fun clearItems() = mutableState.update {
        it.copy(objects = emptyList(), selected = emptySet(), unreadable = 0, thumbnails = emptyMap(), total = 0, scanned = 0, catalogError = null)
    }

    fun setFilter(value: GalleryFilter) {
        if (state.value.filter == value) return
        // Let any PTP command already on the wire finish. Cancelling it closes the session.
        catalog = Catalog()
        indexed = false
        pageJob = null
        mutableState.update {
            it.copy(filter = value, objects = emptyList(), selected = emptySet(), total = 0, scanned = 0,
                unreadable = 0, catalogError = null, isLoadingObjects = false)
        }
        loadObjects()
    }

    fun leaveGallery() {
        requested = false
    }

    fun loadObjects(more: Boolean = false) {
        requested = true
        if (state.value.status != ConnectionStatus.CONNECTED || pageJob?.isActive == true) return
        if (more && indexed && catalog.scanned >= catalog.total) return
        if (indexed && !more && !catalog.pending) return
        val active = generation
        val page = catalog
        val filter = state.value.filter
        val client = container.client
        fun current() = generation == active && catalog === page
        pageJob = viewModelScope.launch {
            mutableState.update { it.copy(isLoadingObjects = true, catalogError = null) }
            try {
                if (filter.stars != null && !client.canReadRatings) {
                    mutableState.update { it.copy(catalogError = "La cámara no ofrece lectura de estrellas por Wi-Fi") }
                    return@launch
                }
                if (!indexed) {
                    val snapshot = client.storageIds().associateWith {
                        if (!current()) return@launch
                        client.handles(it, jpegOnly = filter.kind == ObjectKind.JPEG)
                    }
                    if (!current()) return@launch
                    if (page.refresh(snapshot)) {
                        mutableState.update { it.copy(objects = emptyList(), selected = emptySet(), unreadable = 0) }
                    }
                    indexed = true
                    ConnectionLog.add("Índice · ${page.total} objetos · ${filter.kind ?: "todos"} · estrellas=${filter.stars ?: "todas"}")
                    mutableState.update { it.copy(total = page.total, scanned = page.scanned) }
                }
                if (more || page.pending || page.items.isEmpty()) {
                    var unknown = state.value.unreadable
                    page.page(
                        fetch = { id ->
                            metadata[id] ?: client.metadata(id).also { if (generation == active) metadata[id] = it }
                        },
                        active = { current() && requested },
                        matches = { item ->
                            if (filter.kind != null && item.kind != filter.kind) false
                            else if (filter.stars == null) true
                            else {
                                val stars = client.rating(item)
                                if (stars == null) unknown++
                                stars == filter.stars
                            }
                        },
                        progress = { scanned ->
                            if (current()) mutableState.update { it.copy(scanned = scanned, unreadable = unknown) }
                        }
                    ) { items ->
                        if (current() && (filter.stars != null || items.size % 6 == 0)) {
                            mutableState.update { it.copy(objects = items, scanned = page.scanned) }
                        }
                    }
                    if (!current()) return@launch
                    mutableState.update { it.copy(unreadable = unknown) }
                    ConnectionLog.add("Catálogo · ${page.items.size} archivos · revisados ${page.scanned}/${page.total} · sin lectura=$unknown")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ConnectionLog.failure("Catálogo · después de ${page.items.size}/${page.total}", e)
                if (current()) mutableState.update { it.copy(catalogError = "Lectura interrumpida") }
                if (isActive && e.isSessionFailure) session.recover(active)
            } finally {
                if (current()) mutableState.update {
                    it.copy(objects = page.items, scanned = page.scanned, isLoadingObjects = false)
                }
            }
        }
    }

    fun loadThumbnail(item: CameraObject) {
        val handle = item.handle
        val snapshot = state.value
        if (!indexed || thumbnails[handle]?.isActive == true) return
        if (handle in snapshot.thumbnails && handle in snapshot.ratings) return
        val active = generation
        thumbnails[handle] = viewModelScope.launch {
            try {
                if (handle !in state.value.thumbnails) {
                    mutableState.update { it.copy(loadingThumbnails = it.loadingThumbnails + handle) }
                    val bytes = runCatching { container.thumbnails.get(handle) }.getOrNull() ?:
                        container.client.getThumbnail(handle).also { runCatching { container.thumbnails.put(handle, it) } }
                    if (!isActive || active != generation) return@launch
                    mutableState.update {
                        val cache = LinkedHashMap(it.thumbnails)
                        cache[handle] = bytes
                        var size = cache.values.sumOf { data -> data.size }
                        val entries = cache.entries.iterator()
                        while (size > 12 * 1024 * 1024 || cache.size > 128) {
                            size -= entries.next().value.size
                            entries.remove()
                        }
                        it.copy(thumbnails = cache, loadingThumbnails = it.loadingThumbnails - handle)
                    }
                }
                if (handle !in state.value.ratings && requested && isActive) {
                    val stars = container.client.rating(item)
                    if (isActive && generation == active) {
                        mutableState.update { it.copy(ratings = it.ratings + (handle to stars)) }
                        if (stars != null && stars > 0) ConnectionLog.add("Calificación de cámara · $stars estrellas")
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ConnectionLog.failure("Miniatura o estrellas", e)
                if (isActive && e.isSessionFailure) session.recover(active)
            } finally {
                if (active == generation) mutableState.update { it.copy(loadingThumbnails = it.loadingThumbnails - handle) }
            }
        }
    }

    fun clearThumbnailCache() = viewModelScope.launch {
        container.thumbnails.clear()
        mutableState.update { it.copy(thumbnails = emptyMap()) }
    }

    fun toggleSelection(handle: UInt) = mutableState.update {
        val selected = if (handle in it.selected) it.selected - handle else it.selected + handle
        it.copy(selected = selected)
    }

    fun downloadSelected(context: Context) {
        val snapshot = state.value
        snapshot.objects.filter { it.handle in snapshot.selected }.forEach { item ->
            val intent = Intent(context, TransferService::class.java).apply {
                putExtra(TransferService.EXTRA_HANDLE, item.handle.toLong())
                putExtra(TransferService.EXTRA_STORAGE, item.storageId.toLong())
                putExtra(TransferService.EXTRA_FORMAT, item.formatCode)
                putExtra(TransferService.EXTRA_SIZE, item.size)
                putExtra(TransferService.EXTRA_NAME, item.fileName)
                putExtra(TransferService.EXTRA_CAPTURED, item.capturedAt)
                putExtra(TransferService.EXTRA_KIND, item.kind.name)
                putExtra(TransferService.EXTRA_DESTINATION, snapshot.settings.destination)
            }
            ContextCompat.startForegroundService(context, intent)
        }
        mutableState.update { it.copy(selected = emptySet()) }
    }

}

