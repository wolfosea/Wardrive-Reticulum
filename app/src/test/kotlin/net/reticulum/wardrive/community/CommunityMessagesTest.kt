package net.reticulum.wardrive.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityMessagesTest {
    @Test fun knownCodesGetSentences() {
        assertTrue(CommunityMessages.forError("quota_rows", 429).contains("tomorrow"))
        assertTrue(CommunityMessages.forError("unauthorized", 401).contains("token"))
        assertTrue(CommunityMessages.forError("bad_invite", 403).contains("invite"))
    }

    @Test fun unknownCodesFallBackToTheStatus() {
        assertTrue(CommunityMessages.forError(null, 404).contains("no community map"))
        assertTrue(CommunityMessages.forError(null, 503).contains("Try again later"))
        assertTrue(CommunityMessages.forError("brand_new", 418).contains("418"))
    }

    @Test fun summaryListsReasonsLargestFirst() {
        val s = CommunityMessages.summary(UploadOutcome(7, 100, 2, mapOf("speed" to 1, "bad_signal" to 4), null))
        assertEquals("accepted 100, already there 2, rejected 5 (signal value out of range 4, moved impossibly fast 1)", s)
    }

    @Test fun summaryOfAThrownOutBatchSaysWhy() {
        val s = CommunityMessages.summary(UploadOutcome(8, 0, 0, mapOf("speed" to 60), "too_many_invalid"))
        assertTrue(s.startsWith("accepted 0"))
        assertTrue(s.contains("nothing was published"))
    }
}
