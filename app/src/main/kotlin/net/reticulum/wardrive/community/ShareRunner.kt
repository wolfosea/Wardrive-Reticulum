package net.reticulum.wardrive.community

/**
 * How sending one session's files went. [complete] means every file is on the server (newly, or
 * already there). [stopAll] means the rest of a multi-session run should not be attempted: the token
 * is no longer accepted, a limit was reached, or the network is down.
 */
class ShareResult(
    val accepted: Int,
    val duplicates: Int,
    val complete: Boolean,
    val stopAll: Boolean,
    val message: String,
)

/** Sends the files of an [UploadPlan] one after another. Knows nothing about Android or HTTP, so it is tested with a lambda. */
object ShareRunner {
    fun run(plan: UploadPlan, upload: (fileName: String, body: ByteArray) -> ApiResult<UploadOutcome>): ShareResult {
        var accepted = 0
        var duplicates = 0
        val rejected = HashMap<String, Int>()
        var alreadyThere = 0
        var complete = true
        var stopAll = false
        var stopMessage: String? = null

        for (batch in plan.batches) {
            when (val r = upload(batch.fileName, batch.body)) {
                is ApiResult.Ok -> {
                    val o = r.value
                    accepted += o.accepted
                    duplicates += o.duplicates
                    o.rejected.forEach { (k, v) -> rejected.merge(k, v, Int::plus) }
                    if (o.error != null) {
                        complete = false
                        stopMessage = CommunityMessages.forError(o.error, 422)
                        break                       // the same data would be refused again; the rest of the session is no better
                    }
                }
                is ApiResult.ServerError -> {
                    if (r.code == "duplicate_file") {
                        alreadyThere++
                        continue
                    }
                    complete = false
                    stopMessage = r.message
                    // 401/403: token no longer valid. 429: a daily limit. Neither improves by trying the next session.
                    stopAll = r.http == 401 || r.http == 403 || r.http == 429 || r.http >= 500
                    break
                }
                is ApiResult.NetworkError -> {
                    complete = false
                    stopMessage = r.message
                    stopAll = true
                    break
                }
            }
        }

        val nothingNew = accepted == 0 && duplicates == 0 && rejected.isEmpty()
        val text = buildString {
            if (alreadyThere > 0 && nothingNew) {
                append("Already shared")
            } else {
                append(CommunityMessages.summary(UploadOutcome(null, accepted, duplicates, rejected, null)))
                if (alreadyThere > 0) append(", $alreadyThere file(s) already shared")
            }
            if (stopMessage != null) append(". ").append(stopMessage)
        }
        return ShareResult(accepted, duplicates, complete, stopAll, text)
    }
}
