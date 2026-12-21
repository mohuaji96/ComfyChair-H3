package sh.hnet.comfychair.viewmodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Item 11: `execution_start` may only be claimed while a submission is in flight, and only once. After the prompt_id
 * arrived (or one claim was made) a later job on a shared server must not be adopted as ours.
 */
class PendingSubmissionClaimTest {

    @Test
    fun nothingCanBeClaimedWithoutAnInFlightSubmission() {
        val claim = PendingSubmissionClaim()
        assertFalse(claim.isInFlight())
        assertNull(claim.claim())
    }

    @Test
    fun oneClaimIsAllowedAndConsumedImmediately() {
        val claim = PendingSubmissionClaim()
        claim.begin("TEXT_TO_VIDEO", ContentType.VIDEO)
        assertTrue(claim.isInFlight())
        assertEquals("TEXT_TO_VIDEO" to ContentType.VIDEO, claim.claim())
        assertFalse(claim.isInFlight())
        assertNull("a second execution_start must not be claimed", claim.claim())
    }

    @Test
    fun promptIdAnswerClearsTheMarker() {
        val claim = PendingSubmissionClaim()
        claim.begin("TEXT_TO_IMAGE", ContentType.IMAGE)
        claim.clear("TEXT_TO_IMAGE")
        assertFalse(claim.isInFlight())
        assertNull(claim.claim())
    }

    @Test
    fun clearForAnotherOwnerKeepsThisSubmission() {
        val claim = PendingSubmissionClaim()
        claim.begin("TEXT_TO_IMAGE", ContentType.IMAGE)
        claim.clear("IMAGE_TO_VIDEO")
        assertTrue(claim.isInFlight())
        assertEquals("TEXT_TO_IMAGE" to ContentType.IMAGE, claim.claim())
    }

    @Test
    fun clearWithoutOwnerClearsAnySubmission() {
        val claim = PendingSubmissionClaim()
        claim.begin("TEXT_TO_IMAGE", ContentType.IMAGE)
        claim.clear()
        assertFalse(claim.isInFlight())
        assertNull(claim.claim())
    }

    @Test
    fun aNewSubmissionReplacesTheOldPendingOne() {
        val claim = PendingSubmissionClaim()
        claim.begin("TEXT_TO_IMAGE", ContentType.IMAGE)
        claim.begin("H3_WORKSPACE", ContentType.VIDEO)
        assertEquals("H3_WORKSPACE" to ContentType.VIDEO, claim.claim())
        assertNull(claim.claim())
    }
}
