package net.reticulum.wardrive.ui.log

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.toModel
import net.reticulum.wardrive.data.model.LogEntry
import net.reticulum.wardrive.data.model.SendMode
import net.reticulum.wardrive.nodeping.NodePingRules
import net.reticulum.wardrive.nodeping.words
import net.reticulum.wardrive.data.local.WardriveSampleEntity
import net.reticulum.wardrive.rns.WardriveRnsManager
import javax.inject.Inject

/** A stored node ping as a log row. */
fun nodeLogEntry(row: WardriveSampleEntity): LogEntry {
    val entry = row.toModel().toLogEntry()
    val words = NodePingRules.resultOf(row.net, row.responderId != null).words
    return entry.copy(
        mode = SendMode.NODE,
        detail = listOfNotNull(
            words,
            entry.detail?.replace("responder", "node")?.takeIf { row.responderId != net.reticulum.wardrive.nodeping.REPEATER_ID },
        ).joinToString(" · "),
        radios = row.radios,
    )
}

@HiltViewModel
class LogViewModel @Inject constructor(
    rnsManager: WardriveRnsManager,
    sampleDao: WardriveSampleDao,
) : ViewModel() {
    // Bot modes log to memory (cleared when the session stops); the firmware-responder mode keeps its
    // measurements in the database, so the most recent ones are shown here and survive restarts.
    private val responderEntries = sampleDao.observeRecent(LOG_LIMIT)
        .map { rows ->
            rows.map { row ->
                if (row.net == 0) row.toModel().toLogEntry() else nodeLogEntry(row)
            }
        }

    val logEntries: StateFlow<List<LogEntry>> =
        combine(rnsManager.logEntries, responderEntries) { legacy, responder -> mergeLog(legacy, responder) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
