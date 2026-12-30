package net.reticulum.wardrive.ui.settings

/** What the Check connection button reports: a clear outcome, then the details behind it. */
data class ConnectionReport(val success: Boolean, val headline: String, val lines: List<String>)

object ConnectionReportText {
    /** The report for a finished check, or null while it is idle or still running. */
    fun of(check: ConnectionCheck, serverUrl: String): ConnectionReport? = when (check) {
        ConnectionCheck.Idle, ConnectionCheck.Checking -> null
        is ConnectionCheck.Ok -> ConnectionReport(
            success = true,
            headline = "Success",
            lines = listOf(
                "Server: $serverUrl",
                "Signed in as ${check.me.name}",
                "Left today: ${check.me.rowsLeftToday} entries, ${check.me.batchesLeftToday} uploads",
                "Invites you can hand out: ${check.me.invitesLeft}",
            ),
        )
        is ConnectionCheck.Failed -> ConnectionReport(
            success = false,
            headline = "Failure",
            lines = listOf("Server: ${serverUrl.ifBlank { "(not set)" }}", check.message),
        )
    }
}
