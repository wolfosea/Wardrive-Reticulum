package net.reticulum.wardrive.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.reticulum.wardrive.data.model.MapStyles
import net.reticulum.wardrive.util.MiniJson
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.storage.FileSource
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class OfflineDownloadRequest(
    val name: String,
    val lat: Double,
    val lon: Double,
    val radiusKm: Int,
    val minZoom: Int,
    val maxZoom: Int,
    /** The style the user has selected; follow-theme styles are downloaded in both their light and dark halves. */
    val styleUrl: String,
)

/** A downloaded (or partly downloaded) area, which may be made of several regions (light and dark style). */
data class OfflineArea(
    val group: String,
    val meta: OfflineRegionMeta,
    val bytes: Long,
    val complete: Boolean,
    /** 0..100 over all regions of the area. */
    val percent: Int,
)

sealed interface OfflineDownloadState {
    data object Idle : OfflineDownloadState
    data class Running(val group: String, val name: String, val fraction: Float, val bytes: Long) : OfflineDownloadState
    data class Finished(val name: String, val bytes: Long) : OfflineDownloadState
    data class Failed(val message: String) : OfflineDownloadState
}

/**
 * Offline maps on top of MapLibre's own offline database. A download fetches the style (with relative
 * URLs made absolute and TileJSON sources inlined, see [OfflineStyleInliner]), saves it under
 * `offline_styles/`, and gives that local file to MapLibre as the region's style, so the tiles it
 * downloads are exactly the ones the saved style asks for later, when there is no network.
 *
 * MapLibre's offline API must be called on the main thread; network and file work runs on IO.
 */
@Singleton
class OfflineMapManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val stylesDir = File(context.filesDir, "offline_styles")
    private val styleServer = LocalStyleServer(stylesDir)
    private var job: Job? = null
    private var keepPartialOnCancel = false

    private val _state = MutableStateFlow<OfflineDownloadState>(OfflineDownloadState.Idle)
    val state: StateFlow<OfflineDownloadState> = _state.asStateFlow()

    private val _usedBytes = MutableStateFlow(0L)
    val usedBytes: StateFlow<Long> = _usedBytes.asStateFlow()

    private val _areas = MutableStateFlow<List<OfflineArea>>(emptyList())
    val areas: StateFlow<List<OfflineArea>> = _areas.asStateFlow()

    private val _online = MutableStateFlow(currentlyOnline())
    /** Whether the phone has a working internet connection; the map switches to the saved style when it does not. */
    val online: StateFlow<Boolean> = _online.asStateFlow()

    init {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { _online.value = currentlyOnline() }
                override fun onLost(network: Network) { _online.value = currentlyOnline() }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { _online.value = currentlyOnline() }
            })
        }
    }

    private fun currentlyOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** True on mobile data or another metered connection: worth a warning before a big download. */
    fun isMetered(): Boolean =
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered

    private fun manager(): OfflineManager {
        MapLibre.getInstance(context)
        return OfflineManager.getInstance(context).also { it.setOfflineMapboxTileCountLimit(OfflineTileMath.TILE_COUNT_LIMIT) }
    }

    // ── the saved styles ───────────────────────────────────────────────────

    private fun styleFile(styleUrl: String): File {
        val hash = MessageDigest.getInstance("SHA-1").digest(styleUrl.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(stylesDir, "$hash.json")
    }

    /** The saved offline style for [styleUrl], or null when none was downloaded. */
    fun localStyleFor(styleUrl: String): File? = styleFile(styleUrl).takeIf { it.isFile }

    @Suppress("UNCHECKED_CAST")
    private suspend fun prepareStyle(styleUrl: String): File = withContext(Dispatchers.IO) {
        fun get(url: String): String? = runCatching {
            URL(url).openConnection().apply { connectTimeout = 10_000; readTimeout = 20_000 }.getInputStream().bufferedReader().use { it.readText() }
        }.getOrNull()
        val raw = get(styleUrl) ?: error("could not download the map style")
        var style = MiniJson.parse(raw) as? Map<String, Any?> ?: error("the map style is not valid")
        style = MapStyles.absolutize(style, styleUrl)
        if (MapStyles.hasPmtilesSource(style)) error("this style uses PMTiles, which the offline downloader cannot fetch; choose OpenFreeMap")
        var inlined: Map<String, Any?>? = null
        // TileJSON documents are sometimes briefly unreachable; try a few times like Columba does.
        repeat(3) { if (inlined == null) inlined = OfflineStyleInliner.inline(style, ::get) }
        val finalStyle = inlined ?: error("could not read the map's tile index")
        stylesDir.mkdirs()
        styleFile(styleUrl).also { it.writeText(MiniJson.toJson(finalStyle)) }
    }

    // ── regions, as MapLibre sees them ─────────────────────────────────────

    private suspend fun regions(): List<OfflineRegion> = suspendCancellableCoroutine { c ->
        manager().listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) { c.resume(offlineRegions?.toList().orEmpty()) }
            override fun onError(error: String) { c.resumeWithException(IllegalStateException(error)) }
        })
    }

    private suspend fun statusOf(r: OfflineRegion): OfflineRegionStatus? = suspendCancellableCoroutine { c ->
        r.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) { c.resume(status) }
            override fun onError(error: String?) { c.resume(null) }
        })
    }

    private suspend fun deleteRegion(r: OfflineRegion) = suspendCancellableCoroutine { c ->
        r.setDownloadState(OfflineRegion.STATE_INACTIVE)
        r.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() { c.resume(Unit) }
            override fun onError(error: String) { c.resume(Unit) }
        })
    }

    private suspend fun createRegion(def: OfflineTilePyramidRegionDefinition, meta: OfflineRegionMeta): OfflineRegion =
        suspendCancellableCoroutine { c ->
            manager().createOfflineRegion(def, meta.encode(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) { c.resume(offlineRegion) }
                override fun onError(error: String) { c.resumeWithException(IllegalStateException(error)) }
            })
        }

    /** Re-reads regions and storage from MapLibre; call after anything that changes them. */
    suspend fun refresh() {
        val groups = LinkedHashMap<String, MutableList<Pair<OfflineRegionMeta, OfflineRegionStatus?>>>()
        for (r in regions()) {
            val meta = OfflineRegionMeta.decode(r.metadata) ?: continue
            groups.getOrPut(meta.group) { mutableListOf() }.add(meta to statusOf(r))
        }
        _areas.value = groups.values.map { list ->
            val statuses = list.mapNotNull { it.second }
            val required = statuses.sumOf { it.requiredResourceCount }
            val done = statuses.sumOf { it.completedResourceCount }
            OfflineArea(
                group = list.first().first.group,
                meta = list.first().first,
                bytes = statuses.sumOf { it.completedResourceSize },
                complete = statuses.size == list.size && statuses.all { it.isComplete },
                percent = if (required > 0) (done * 100 / required).toInt().coerceIn(0, 100) else 0,
            )
        }.sortedByDescending { it.meta.createdMs }
        _usedBytes.value = withContext(Dispatchers.IO) { OfflineStorage.usedBytes(resourcesDir(), stylesDir) }
    }

    private fun resourcesDir() = File(FileSource.getResourcesCachePath(context))

    // ── downloading ────────────────────────────────────────────────────────

    fun download(request: OfflineDownloadRequest) {
        if (job?.isActive == true) return
        keepPartialOnCancel = false
        val group = UUID.randomUUID().toString()
        job = scope.launch {
            _state.value = OfflineDownloadState.Running(group, request.name, 0f, 0)
            val created = mutableListOf<OfflineRegion>()
            try {
                val bounds = OfflineTileMath.boundsAround(request.lat, request.lon, request.radiusKm.toDouble())
                val latLngBounds = LatLngBounds.Builder().include(LatLng(bounds.north, bounds.east)).include(LatLng(bounds.south, bounds.west)).build()
                val variants = MapStyles.themeVariants(request.styleUrl)
                val now = System.currentTimeMillis()
                variants.forEachIndexed { i, variantUrl ->
                    val file = prepareStyle(variantUrl)
                    val def = OfflineTilePyramidRegionDefinition(
                        styleServer.urlFor(file), latLngBounds, request.minZoom.toDouble(), request.maxZoom.toDouble(),
                        context.resources.displayMetrics.density,
                    )
                    val meta = OfflineRegionMeta(request.name, request.lat, request.lon, request.radiusKm, request.minZoom, request.maxZoom, variantUrl, group, now)
                    val region = createRegion(def, meta)
                    created.add(region)
                    awaitComplete(region) { fraction, bytes ->
                        _state.value = OfflineDownloadState.Running(group, request.name, (i + fraction) / variants.size, bytes)
                    }
                }
                val total = created.sumOf { statusOf(it)?.completedResourceSize ?: 0L }
                _state.value = OfflineDownloadState.Finished(request.name, total)
            } catch (e: CancellationException) {
                // Cancel removes what was downloaded; Pause (keepPartialOnCancel) leaves the regions to resume.
                if (!keepPartialOnCancel) withContext(kotlinx.coroutines.NonCancellable) { created.forEach { deleteRegion(it) }; pruneStyles() }
                _state.value = OfflineDownloadState.Idle
                throw e
            } catch (e: Exception) {
                _state.value = OfflineDownloadState.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                refresh()
            }
        }
    }

    /** Stops the running download and deletes what it fetched. */
    fun cancel() { keepPartialOnCancel = false; job?.cancel() }

    /** Stops the running download but keeps the regions, so it can be resumed from the list. */
    fun pause() { keepPartialOnCancel = true; job?.cancel() }

    /** Continues an interrupted area. */
    fun resume(group: String) {
        if (job?.isActive == true) return
        keepPartialOnCancel = true
        job = scope.launch {
            val mine = regions().filter { OfflineRegionMeta.decode(it.metadata)?.group == group }
            val name = mine.firstNotNullOfOrNull { OfflineRegionMeta.decode(it.metadata)?.name } ?: "Offline area"
            _state.value = OfflineDownloadState.Running(group, name, 0f, 0)
            try {
                mine.forEachIndexed { i, r ->
                    awaitComplete(r) { fraction, bytes -> _state.value = OfflineDownloadState.Running(group, name, (i + fraction) / mine.size, bytes) }
                }
                _state.value = OfflineDownloadState.Finished(name, mine.sumOf { statusOf(it)?.completedResourceSize ?: 0L })
            } catch (e: CancellationException) {
                _state.value = OfflineDownloadState.Idle
                throw e
            } catch (e: Exception) {
                _state.value = OfflineDownloadState.Failed(e.message ?: e.javaClass.simpleName)
            } finally {
                refresh()
            }
        }
    }

    fun dismissResult() {
        if (_state.value !is OfflineDownloadState.Running) _state.value = OfflineDownloadState.Idle
    }

    /** Starts [region] downloading and returns when it is complete; reports progress as it goes. */
    private suspend fun awaitComplete(region: OfflineRegion, onProgress: (fraction: Float, bytes: Long) -> Unit) =
        suspendCancellableCoroutine<Unit> { c ->
            region.setObserver(object : org.maplibre.android.offline.OfflineRegion.OfflineRegionObserver {
                override fun onStatusChanged(status: OfflineRegionStatus) {
                    val required = status.requiredResourceCount
                    onProgress(if (required > 0) (status.completedResourceCount.toFloat() / required).coerceIn(0f, 1f) else 0f, status.completedResourceSize)
                    if (status.isComplete && c.isActive) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        c.resume(Unit)
                    }
                }

                override fun onError(error: OfflineRegionError) {
                    // A missing or failed single tile is normal; only a connection that stays down ends the download.
                    android.util.Log.w("OfflineMapManager", "region error ${error.reason}: ${error.message}")
                }

                override fun mapboxTileCountLimitExceeded(limit: Long) {
                    if (c.isActive) c.resumeWithException(IllegalStateException("too many tiles (limit $limit): try a smaller radius or a lower max zoom"))
                }
            })
            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
            c.invokeOnCancellation { region.setDownloadState(OfflineRegion.STATE_INACTIVE) }
        }

    // ── deleting ───────────────────────────────────────────────────────────

    suspend fun deleteArea(group: String) {
        if ((state.value as? OfflineDownloadState.Running)?.group == group) cancel()
        regions().filter { OfflineRegionMeta.decode(it.metadata)?.group == group }.forEach { deleteRegion(it) }
        pruneStyles()
        refresh()
    }

    /** Removes saved styles that no region uses any more. */
    private suspend fun pruneStyles() {
        val inUse = regions().mapNotNull { OfflineRegionMeta.decode(it.metadata)?.styleUrl }.map { styleFile(it).name }.toSet()
        withContext(Dispatchers.IO) { stylesDir.listFiles()?.filter { it.name !in inUse }?.forEach { it.delete() } }
    }

    /** Removes every downloaded area, the cache of tiles seen while browsing, and the saved styles. */
    suspend fun deleteAll() {
        job?.cancel()
        suspendCancellableCoroutine { c ->
            manager().resetDatabase(object : OfflineManager.FileSourceCallback {
                override fun onSuccess() { c.resume(Unit) }
                override fun onError(message: String) { c.resume(Unit) }
            })
        }
        withContext(Dispatchers.IO) { OfflineStorage.deleteStyles(stylesDir) }
        _state.value = OfflineDownloadState.Idle
        refresh()
    }
}
