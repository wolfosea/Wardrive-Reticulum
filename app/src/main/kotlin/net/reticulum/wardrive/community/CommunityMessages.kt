package net.reticulum.wardrive.community

/** Turns the server's short error codes into sentences for the person holding the phone. */
object CommunityMessages {
    fun forError(code: String?, http: Int): String = when (code) {
        "unauthorized" -> "The server does not accept this token. It may be mistyped, or access was withdrawn."
        "forbidden" -> "This contributor is not allowed to upload."
        "bad_invite" -> "That invite code is not valid, was already used, or has expired."
        "bad_name" -> "That name is not allowed. Use a plain name."
        "bad_request" -> "The server could not read the request."
        "duplicate_file" -> "Already shared: the server has this exact file."
        "quota_rows" -> "Today's limit on entries is used up. Try again tomorrow."
        "quota_batches" -> "Today's upload limit is used up. Try again tomorrow."
        "invite_quota" -> "No invites left."
        "overlay_full" -> "The community map is full right now."
        "too_large" -> "The file is too large for the server."
        "empty" -> "Nothing to upload."
        "too_many_invalid" -> "Too many entries were rejected, so nothing was published."
        "no_valid_rows" -> "No entry passed the server's checks."
        "span_too_long" -> "The session spans too long a period."
        "synthetic" -> "The data looks artificial and was not published."
        else -> when (http) {
            404 -> "The server has no community map at this address."
            429 -> "Too many requests. Wait a minute and try again."
            in 500..599 -> "The server had a problem. Try again later."
            else -> "The server refused the request ($http${code?.let { ": $it" } ?: ""})."
        }
    }

    /** What a rejected entry's reason means, for "N entries: reason". */
    fun forReason(reason: String): String = when (reason) {
        "time_future" -> "time in the future"
        "time_old" -> "older than a year"
        "missing_time", "bad_time" -> "unreadable time"
        "bad_signal" -> "signal value out of range"
        "bad_responder" -> "invalid responder id"
        "inconsistent" -> "reply fields do not agree"
        "null_island" -> "position 0,0"
        "poor_accuracy" -> "position not accurate enough"
        "bad_session", "bad_seq" -> "invalid session or sequence"
        "speed" -> "moved impossibly fast"
        "bad_position", "bad_coordinates" -> "invalid position"
        else -> reason.replace('_', ' ')
    }

    /** "accepted 118, duplicates 2, rejected 3 (signal value out of range 3)". */
    fun summary(r: UploadOutcome): String = buildString {
        append("accepted ${r.accepted}")
        if (r.duplicates > 0) append(", already there ${r.duplicates}")
        val rejected = r.rejected.values.sum()
        if (rejected > 0) {
            append(", rejected $rejected (")
            append(r.rejected.entries.sortedByDescending { it.value }.joinToString { "${forReason(it.key)} ${it.value}" })
            append(")")
        }
        if (r.error != null) append(". ").append(forError(r.error, 422))
    }
}
