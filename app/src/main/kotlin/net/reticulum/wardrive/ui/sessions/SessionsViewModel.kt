package net.reticulum.wardrive.ui.sessions

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.reticulum.wardrive.community.CommunityApi
import net.reticulum.wardrive.community.CommunityRepository
import net.reticulum.wardrive.community.CommunitySettings
import net.reticulum.wardrive.community.CommunityUrl
import net.reticulum.wardrive.community.PrivacyOptions
import net.reticulum.wardrive.community.ShareRunner
import net.reticulum.wardrive.community.UploadPlan
import net.reticulum.wardrive.community.UploadPlanner
import net.reticulum.wardrive.data.local.HiddenSessionsRepository
import net.reticulum.wardrive.data.local.SOURCE_IMPORTED
import net.reticulum.wardrive.data.local.SOURCE_RECORDED
import net.reticulum.wardrive.data.local.SessionSummary
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.toModel
import net.reticulum.wardrive.export.ExportFormat
import net.reticulum.wardrive.export.SampleExporter
import net.reticulum.wardrive.heatmap.SessionVisibility
import net.reticulum.wardrive.service.WardriveForegroundService
import net.reticulum.wardrive.ui.log.toLogEntry
import javax.inject.Inject

/** One line of the Sessions list. */
data class SessionRow(
    val summary: SessionSummary,
    val imported: Boolean,
    val shared: Boolean,
    /** Left off the signal overlay on the map. */
    val hidden: Boolean = false,
    /** Result text of the last share attempt in this visit to the screen. */
    val result: String? = null,
)

/** What pressing Share would do, shown for confirmation before anything leaves the phone. */
data class SharePreview(
    val sessions: List<Item>,
    val privacyRadiusM: Int,
) {
    data class Item(val session: Int, val title: String, val rows: Int, val files: Int, val trimmed: Int, val dropped: Int, val skipped: String?, val alreadyShared: Boolean = false)

    val totalRows: Int get() = sessions.sumOf { it.rows }
    val sendable: Boolean get() = sessions.any { it.skipped == null && it.rows > 0 }
}

data class SessionsUiState(
    val rows: List<SessionRow> = emptyList(),
    val canShare: Boolean = false,
    val preview: SharePreview? = null,
    val preparing: Boolean = false,
    val sharing: Boolean = false,
    /** A session is recording right now, so deleting is off: it would keep writing into the same id. */
    val recording: Boolean = false,
    val message: String? = null,
)

private data class Listing(
    val summaries: List<SessionSummary>,
    val settings: CommunitySettings,
    val results: Map<Int, String>,
    val hidden: Set<String>,
)

@HiltViewModel
class SessionsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: WardriveSampleDao,
    private val repository: CommunityRepository,
    private val hiddenSessions: HiddenSessionsRepository,
) : ViewModel() {

    private val _pings = MutableStateFlow<Pair<String, List<net.reticulum.wardrive.data.model.LogEntry>>?>(null)
    /** The session being looked at: its title and pings, newest first. */
    val pings = _pings.asStateFlow()

    fun viewPings(row: SessionRow) {
        viewModelScope.launch {
            val entries = dao.forSession(row.summary.session, row.summary.source).map {
                if (it.net == 0) it.toModel().toLogEntry() else net.reticulum.wardrive.ui.log.nodeLogEntry(it)
            }
            _pings.value = SessionFormat.start(row.summary.startMs) to entries.asReversed()
        }
    }

    fun closePings() {
        _pings.value = null
    }

    private val _uiState = MutableStateFlow(SessionsUiState())
    val uiState: StateFlow<SessionsUiState> = _uiState.asStateFlow()

    private val results = MutableStateFlow<Map<Int, String>>(emptyMap())
    private var plans: Map<Int, UploadPlan> = emptyMap()
    private var job: Job? = null

    init {
        WardriveForegroundService.isRunning
            .onEach { running -> _uiState.update { it.copy(recording = running) } }
            .launchIn(viewModelScope)

        combine(dao.observeSessionSummaries(), repository.settings, results, hiddenSessions.hidden) { summaries, settings, res, hidden ->
            Listing(summaries, settings, res, hidden)
        }.onEach { (summaries, settings, res, hidden) ->
            _uiState.update {
                it.copy(
                    rows = summaries.map { s ->
                        SessionRow(
                            s, s.source == SOURCE_IMPORTED, s.session in settings.sharedSessions,
                            hidden = SessionVisibility.key(s.session, s.source) in hidden,
                            result = res[s.session],
                        )
                    },
                    canShare = settings.canShare,
                )
            }
        }.launchIn(viewModelScope)
    }

    fun dismissMessage() = _uiState.update { it.copy(message = null) }

    /** Writes one session to [uri], chosen through the system file picker. */
    fun exportSession(row: SessionRow, format: ExportFormat, uri: Uri) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val samples = dao.forSession(row.summary.session, row.summary.source).map { it.toModel() }
                    val stream = context.contentResolver.openOutputStream(uri) ?: error("could not open the chosen file")
                    stream.bufferedWriter().use { SampleExporter.write(format, samples, it) }
                    "Exported ${samples.size} samples as ${format.label}"
                }.getOrElse { "Export failed: ${it.message}" }
            }
            _uiState.update { it.copy(message = message) }
        }
    }

    /** Shows or hides one session on the signal overlay of the map. */
    fun setOverlayHidden(row: SessionRow, hidden: Boolean) {
        viewModelScope.launch { hiddenSessions.setHidden(row.summary.session, row.summary.source, hidden) }
    }

    /** Removes one session from this phone. Anything already shared stays on the community map. */
    fun deleteSession(row: SessionRow) {
        if (_uiState.value.recording) {
            _uiState.update { it.copy(message = "Stop the running session before deleting") }
            return
        }
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    val n = dao.deleteSession(row.summary.session, row.summary.source)
                    hiddenSessions.forget(row.summary.session, row.summary.source)
                    "Deleted $n samples"
                }.getOrElse { "Delete failed: ${it.message}" }
            }
            _uiState.update { it.copy(message = message) }
        }
    }

    /** Removes every session from this phone. Anything already shared stays on the community map. */
    fun deleteAllSessions() {
        if (_uiState.value.recording) {
            _uiState.update { it.copy(message = "Stop the running session before deleting") }
            return
        }
        val count = _uiState.value.rows.sumOf { it.summary.sampleCount }
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                runCatching {
                    dao.deleteAll()
                    hiddenSessions.clear()
                    "Deleted all sessions ($count samples)"
                }.getOrElse { "Delete failed: ${it.message}" }
            }
            _uiState.update { it.copy(message = message) }
        }
    }

    // ── sharing ──────────────────────────────────────────────────────────

    fun prepareShare(rows: List<SessionRow>) {
        val shareable = rows.filter { !it.imported && it.summary.source == SOURCE_RECORDED }
        if (shareable.isEmpty() || _uiState.value.preparing || _uiState.value.sharing) return
        _uiState.update { it.copy(preparing = true) }
        job = viewModelScope.launch {
            val settings = repository.settings.first()
            val privacy = PrivacyOptions(settings.trimRadiusM)
            val now = System.currentTimeMillis()
            val built = withContext(Dispatchers.IO) {
                shareable.associate { row ->
                    val samples = dao.forSession(row.summary.session, SOURCE_RECORDED).map { it.toModel() }
                    row.summary.session to UploadPlanner.plan(samples, privacy, now)
                }
            }
            plans = built
            val items = shareable.map { row ->
                val p = built.getValue(row.summary.session)
                SharePreview.Item(
                    session = row.summary.session,
                    title = SessionFormat.start(row.summary.startMs),
                    rows = p.rows,
                    files = p.batches.size,
                    trimmed = p.trimmed,
                    dropped = p.dropped.values.sum(),
                    skipped = p.skippedReason,
                    alreadyShared = row.shared,
                )
            }
            _uiState.update { it.copy(preparing = false, preview = SharePreview(items, settings.trimRadiusM)) }
        }
    }

    fun cancelShare() {
        plans = emptyMap()
        _uiState.update { it.copy(preview = null) }
    }

    fun confirmShare() {
        val preview = _uiState.value.preview ?: return
        _uiState.update { it.copy(preview = null, sharing = true) }
        job = viewModelScope.launch {
            val settings = repository.settings.first()
            val url = CommunityUrl.normalize(settings.serverUrl)
            if (url == null || !settings.canShare) {
                _uiState.update { it.copy(sharing = false, message = "Add the server address and token in Settings first") }
                return@launch
            }
            val api = CommunityApi(url)
            var stopped = false
            var sent = 0
            for (item in preview.sessions) {
                val plan = plans[item.session] ?: continue
                if (item.skipped != null) {
                    results.update { it + (item.session to item.skipped) }
                    continue
                }
                if (stopped) break
                val r = withContext(Dispatchers.IO) { ShareRunner.run(plan) { name, body -> api.upload(settings.token, name, body) } }
                results.update { it + (item.session to r.message) }
                if (r.complete) {
                    repository.markShared(item.session)
                    sent++
                }
                if (r.stopAll) stopped = true
            }
            plans = emptyMap()
            _uiState.update {
                it.copy(sharing = false, message = if (sent > 0) "Shared $sent session(s)" else "Nothing was shared")
            }
        }
    }
}
