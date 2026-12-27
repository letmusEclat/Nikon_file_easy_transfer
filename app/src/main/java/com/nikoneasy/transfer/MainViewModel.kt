package com.nikoneasy.transfer

import android.app.Application
import android.graphics.Bitmap
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nikoneasy.ptpip.CameraObject
import com.nikoneasy.ptpip.Catalog
import com.nikoneasy.ptpip.DayNavigation
import com.nikoneasy.ptpip.CameraEvent
import com.nikoneasy.ptpip.GalleryFilter
import com.nikoneasy.ptpip.ObjectKind
import com.nikoneasy.ptpip.DeviceSummary
import com.nikoneasy.transfer.service.TransferService
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import com.nikoneasy.ptpip.isSessionFailure
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PhotoPreview(
    val id: Long,
    val item: CameraObject,
    val progress: Int = 0,
    val image: Bitmap? = null,
    val error: String? = null
)

data class AppUiState(
    val status: ConnectionStatus = ConnectionStatus.IDLE,
    val openGalleryOnConnect: Boolean = false,
    val message: String = "Configura la red Wi-Fi de tu cámara",
    val settings: CameraSettings = CameraSettings(),
    val settingsLoaded: Boolean = false,
    val device: DeviceSummary? = null,
    val objects: List<CameraObject> = emptyList(),
    val thumbnails: Map<UInt, ByteArray> = emptyMap(),
    val selected: Set<UInt> = emptySet(),
    val filter: GalleryFilter = GalleryFilter(),
    val days: DayNavigation = DayNavigation(),
    val blockLimited: Boolean = false,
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
    private val currentPhoto = MutableStateFlow<PhotoPreview?>(null)
    val photo = currentPhoto.asStateFlow()
    private var previewId = 0L
    private val session = container.session
    private var catalog = Catalog()
    private val metadata = mutableMapOf<UInt, CameraObject>()
    private val indexes = mutableMapOf<ObjectKind?, Map<UInt, List<UInt>>>()
    private var indexed = false
    private var requested = false
    private var pageJob: Job? = null
    private val thumbnails = mutableMapOf<UInt, Job>()
    private var generation = -1L

    private fun stopReads() {
        currentPhoto.update { preview ->
            if (preview?.image == null) preview?.copy(error = "Se interrumpió la conexión") else preview
        }
        pageJob?.cancel()
        thumbnails.values.toList().forEach { it.cancel() }
        thumbnails.clear()
        metadata.clear()
        indexes.clear()
        indexed = false
        mutableState.update { it.copy(isLoadingObjects = false, loadingThumbnails = emptySet(), ratings = emptyMap()) }
    }

    init {
        viewModelScope.launch {
            container.client.events.collect { if (it is CameraEvent.ObjectAdded) indexes.clear() }
        }
        viewModelScope.launch {
            settingsStore.settings.collect { value ->
                session.updatePolicy(value)
                mutableState.update { it.copy(settings = value, settingsLoaded = true) }
            }
        }
        viewModelScope.launch {
            session.state.collect { link ->
                val changed = link.generation != generation
                if (changed) stopReads()
                generation = link.generation
                if (link.device != state.value.device) resetCatalog()
                mutableState.update {
                    it.copy(status = link.status, message = link.message, device = link.device,
                        openGalleryOnConnect = it.openGalleryOnConnect &&
                            (link.status.connecting || link.status == ConnectionStatus.CONNECTED))
                }
                if (link.status == ConnectionStatus.CONNECTED && requested) loadObjects()
            }
        }
    }

    fun updateSettings(value: CameraSettings) {
        mutableState.update { it.copy(settings = value) }
        viewModelScope.launch { settingsStore.save(value) }
    }

    private var initialLaunch = true

    fun takeAutoConnect(): Boolean {
        val current = state.value
        if (!initialLaunch || !current.settingsLoaded) return false
        initialLaunch = false
        return current.settings.connectOnOpen && current.settings.ssid.isNotBlank() && current.status == ConnectionStatus.IDLE
    }

    fun connect() {
        // The settings shown in the UI are already loaded. A late DataStore result
        // must not start a new connection after the user has pressed Back.
        val settings = state.value.settings
        mutableState.update { it.copy(openGalleryOnConnect = true) }
        session.connect(settings.copy(ssid = settings.ssid.trim()))
    }

    fun takeGalleryRequest(): Boolean {
        if (!state.value.openGalleryOnConnect || session.state.value.status != ConnectionStatus.CONNECTED) return false
        mutableState.update { it.copy(openGalleryOnConnect = false) }
        ConnectionLog.add("Conexión lista · abriendo galería")
        return true
    }

    fun disconnect() {
        mutableState.update { it.copy(openGalleryOnConnect = false) }
        closePhoto()
        requested = false
        session.disconnect()
    }

    private fun resetCatalog() {
        catalog = Catalog(state.value.filter.day)
        indexed = false
        clearItems()
    }

    private fun clearItems() = mutableState.update {
        it.copy(objects = emptyList(), selected = emptySet(), unreadable = 0, thumbnails = emptyMap(),
            days = DayNavigation(), blockLimited = false, total = 0, scanned = 0, catalogError = null)
    }

    private suspend fun indexFor(kind: ObjectKind?, current: () -> Boolean): Map<UInt, List<UInt>>? {
        indexes[kind]?.let { return it }
        if (!current()) return null
        val client = container.client
        val snapshot = client.storageIds().associateWith {
            if (!current()) return null
            client.handles(it, kind)
        }
        if (!current()) return null
        indexes[kind] = snapshot
        return snapshot
    }

    // The dialog has its own cursor. Only Apply replaces the displayed gallery and its selection.
    internal suspend fun previewDates(filter: GalleryFilter): FilterDates {
        val active = generation
        val caller = currentCoroutineContext()
        fun current() = caller.isActive && generation == active && state.value.connected
        val unavailable = FilterDates(failed = true)
        // Dismissing the dialog or choosing another day must not cancel an in-flight PTP command.
        // Check the original job before every subsequent command instead.
        return withContext(NonCancellable) {
            try {
                val snapshot = indexFor(filter.kind, ::current) ?: return@withContext unavailable
                val preview = Catalog(filter.day)
                preview.refresh(snapshot)
                var queries = 0
                preview.prepare(fetch = { id ->
                    metadata[id] ?: container.client.metadata(id).also {
                        queries++
                        if (generation == active) metadata[id] = it
                    }
                }, active = ::current)
                if (!current()) return@withContext unavailable
                val days = preview.navigation
                ConnectionLog.add("Fechas · ${filter.kind ?: "todos"} · día=${filter.day ?: "todos"} · último=${preview.latestDay} · anterior=${days.older} · siguiente=${days.newer} · consultas=$queries")
                FilterDates(preview.latestDay, days)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ConnectionLog.failure("Consultar fechas", e)
                if (e.isSessionFailure) session.recover(active)
                unavailable
            }
        }
    }

    fun setFilter(value: GalleryFilter) {
        if (state.value.filter == value) return
        // Let any PTP command already on the wire finish. Cancelling it closes the session.
        catalog = Catalog(value.day)
        indexed = false
        pageJob = null
        mutableState.update {
            it.copy(filter = value, objects = emptyList(), selected = emptySet(), total = 0, scanned = 0,
                days = DayNavigation(), blockLimited = false, unreadable = 0, catalogError = null, isLoadingObjects = false)
        }
        loadObjects()
    }

    fun leaveGallery() {
        requested = false
    }

    fun closePhoto() {
        currentPhoto.value = null
    }

    fun openPhoto(item: CameraObject) {
        if (item.kind == ObjectKind.VIDEO || session.state.value.status != ConnectionStatus.CONNECTED) return
        val id = ++previewId
        val link = session.state.value
        currentPhoto.value = PhotoPreview(id, item)
        fun current() = currentPhoto.value?.id == id && session.state.value.generation == link.generation
        viewModelScope.launch {
            try {
                val image = container.previews.read(container.client, item, ::current) { progress ->
                    currentPhoto.update { if (it?.id == id) it.copy(progress = progress) else it }
                } ?: return@launch
                if (current()) {
                    currentPhoto.value = PhotoPreview(id, item, progress = 100, image = image)
                    ConnectionLog.add("Visor · ${item.kind} · ${image.width} × ${image.height}")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ConnectionLog.failure("Visor · ${item.kind}", e)
                if (current()) currentPhoto.value = PhotoPreview(id, item, error = "No se pudo abrir la imagen en alta calidad")
                if (e.isSessionFailure && !container.client.hasEventChannel) session.recover(link.generation)
            }
        }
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
            var queries = 0
            suspend fun fetch(id: UInt): CameraObject = metadata[id] ?: client.metadata(id).also {
                queries++
                if (generation == active) metadata[id] = it
            }
            mutableState.update { it.copy(isLoadingObjects = true, catalogError = null, blockLimited = false) }
            try {
                if (filter.stars != null && !client.canReadRatings) {
                    mutableState.update { it.copy(catalogError = "La cámara no ofrece lectura de estrellas por Wi-Fi") }
                    return@launch
                }
                if (!indexed) {
                    val snapshot = indexFor(filter.kind, ::current) ?: return@launch
                    if (page.refresh(snapshot)) {
                        mutableState.update { it.copy(objects = emptyList(), selected = emptySet(), unreadable = 0) }
                    }
                    page.prepare(::fetch) { current() && requested }
                    if (!current() || !requested) return@launch
                    indexed = true
                    ConnectionLog.add("Índice · ${filter.kind ?: "todos"} · ${snapshot.values.sumOf { it.size }} identificadores · ${page.total} candidatos · fecha=${filter.day != null} · bloques=${page.navigation.sequential}")
                    mutableState.update { it.copy(total = page.total, scanned = page.scanned, days = page.navigation) }
                }
                if (more || page.pending || page.items.isEmpty()) {
                    var unknown = state.value.unreadable
                    page.page(
                        fetch = ::fetch,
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
                    ConnectionLog.add("Catálogo · ${page.items.size} archivos · revisados ${page.scanned}/${page.total} · consultas de metadatos=$queries · sin lectura=$unknown")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ConnectionLog.failure("Catálogo · después de ${page.items.size}/${page.total}", e)
                if (current()) mutableState.update { it.copy(catalogError = "Lectura interrumpida") }
                if (isActive && e.isSessionFailure) session.recover(active)
            } finally {
                if (current()) mutableState.update {
                    it.copy(objects = page.items, scanned = page.scanned, blockLimited = page.blockLimited, isLoadingObjects = false)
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

    fun downloadAll(context: Context) {
        val current = state.value
        if (!current.connected) return
        val filter = current.filter
        val request = Intent(context, TransferService::class.java).apply {
            action = TransferService.ACTION_ALL
            putExtra(TransferService.EXTRA_KIND, filter.kind?.name)
            putExtra(TransferService.EXTRA_DAY, filter.day?.toString())
            filter.stars?.let { putExtra(TransferService.EXTRA_STARS, it) }
            putExtra(TransferService.EXTRA_DESTINATION, current.settings.destination)
            putExtra(TransferService.EXTRA_NOTIFY, current.settings.notifyCompleted)
        }
        ContextCompat.startForegroundService(context, request)
    }

    fun downloadSelected(context: Context) {
        val snapshot = state.value
        if (!snapshot.connected) return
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
                putExtra(TransferService.EXTRA_NOTIFY, snapshot.settings.notifyCompleted)
            }
            ContextCompat.startForegroundService(context, intent)
        }
        mutableState.update { it.copy(selected = emptySet()) }
    }

}

