package net.reticulum.wardrive.nodeping

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.reticulum.wardrive.community.CommunityUrl
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class Leader(
    val name: String,
    val squares: Int,
    val pioneers: Int,
    val pings: Int,
    val replies: Int,
    val net: Int,
    val nodes: Int,
)

private enum class Board(val label: String, val about: String, val unit: String, val score: (Leader) -> Int) {
    EXPLORERS("Explorers", "Most map squares pinged (about 300 m each).", "squares", { it.squares }),
    PIONEERS("Pioneers", "Squares pinged before anyone else.", "first", { it.pioneers }),
    CONTRIBUTORS("Contributors", "Most pings.", "pings", { it.pings }),
    LINKS("RF links", "Most pings a node answered.", "replies", { it.replies }),
    INTERNET("To internet", "Most pings that also reached the internet side.", "links", { it.net }),
    NODES("Node hunters", "Most different nodes reached.", "nodes", { it.nodes }),
}

private val PERIODS = listOf(1 to "24 hours", 7 to "7 days", 30 to "30 days", 365 to "All time")

/** Who has mapped the most, from the public map. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardScreen(viewModel: NodePingViewModel = hiltViewModel()) {
    val settings = viewModel.settings.collectAsState().value ?: return
    var days by rememberSaveable { mutableIntStateOf(30) }
    var board by rememberSaveable { mutableStateOf(Board.EXPLORERS) }
    var refresh by remember { mutableIntStateOf(0) }
    var leaders by remember { mutableStateOf<List<Leader>?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(days, refresh, settings.mapUrl) {
        leaders = null
        failed = false
        val got = fetch(settings.mapUrl, days)
        leaders = got
        failed = got == null
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Leaderboard", style = MaterialTheme.typography.headlineSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Board.entries.forEach { b ->
                FilterChip(selected = board == b, onClick = { board = b }, label = { Text(b.label) })
            }
        }
        Text(board.about, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PERIODS.forEach { (value, label) ->
                FilterChip(selected = days == value, onClick = { days = value }, label = { Text(label) })
            }
        }
        TextButton(onClick = { refresh++ }) { Text("Refresh") }
        if (settings.name.isBlank()) Text("Add your name in Settings to appear here.")
        val list = leaders?.filter { board.score(it) > 0 }?.sortedByDescending(board.score)?.take(100)
        when {
            failed -> Text("Could not reach the map. Check your internet and tap Refresh.")
            list == null -> Text("Loading…")
            list.isEmpty() -> Text("No published pings with a name yet. Pings near your home are never published.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(list) { index, leader ->
                    val mine = leader.name == settings.name
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = if (mine) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        else CardDefaults.cardColors(),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${index + 1}", Modifier.width(40.dp), style = MaterialTheme.typography.titleLarge)
                            Column(Modifier.weight(1f)) {
                                Text(leader.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${leader.pings} pings · ${leader.squares} squares",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("${board.score(leader)}", style = MaterialTheme.typography.titleLarge)
                                Text(board.unit, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun fetch(mapUrl: String, days: Int): List<Leader>? = withContext(Dispatchers.IO) {
    val base = CommunityUrl.normalize(mapUrl) ?: return@withContext null
    var conn: HttpURLConnection? = null
    runCatching {
        conn = (URL("$base/api/leaderboard?days=$days").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            instanceFollowRedirects = false
        }
        val text = conn!!.inputStream.bufferedReader().use { it.readText() }
        val rows = JSONObject(text).getJSONArray("leaders")
        (0 until rows.length()).map { i ->
            val r = rows.getJSONObject(i)
            Leader(
                r.getString("who"), r.getInt("squares"), r.getInt("pioneers"), r.getInt("pings"),
                r.getInt("replies"), r.getInt("net"), r.getInt("nodes"),
            )
        }
    }.also { conn?.disconnect() }.getOrNull()
}
