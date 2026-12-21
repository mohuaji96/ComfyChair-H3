package sh.hnet.comfychair.queue

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import sh.hnet.comfychair.viewmodel.ContentType

/** Items 27 and 32: failure details reach `lastFailure`, and a late error still clears the executing state. */
class JobRegistryFailureTest {

    @Before
    fun setUp() {
        JobRegistry.clear()
    }

    @After
    fun tearDown() {
        JobRegistry.clear()
    }

    private fun runningSnapshot(promptId: String) =
        QueueSnapshot(running = listOf(promptId), pending = emptyList())

    @Test
    fun failureDetailsAreKeptAsLastFailure() {
        JobRegistry.registerJob("p1", "H3_WORKSPACE", ContentType.VIDEO)
        JobRegistry.updateFromServerQueue(runningSnapshot("p1"))
        assertEquals("p1", JobRegistry.queueState.value.executingPromptId)

        val failure = JobFailure(
            promptId = "p1",
            ownerId = "H3_WORKSPACE",
            nodeId = "7",
            nodeType = "KSampler",
            message = "CUDA out of memory",
            exceptionType = "RuntimeError"
        )
        JobRegistry.markFailed("p1", failure)

        val state = JobRegistry.queueState.value
        assertEquals(failure, state.lastFailure)
        assertEquals("H3_WORKSPACE", state.lastFailure?.ownerId)
        assertEquals("7", state.lastFailure?.nodeId)
        assertEquals("KSampler", state.lastFailure?.nodeType)
        assertEquals("RuntimeError", state.lastFailure?.exceptionType)
        assertEquals("CUDA out of memory", state.lastFailure?.message)
        assertNull(state.executingPromptId)
        assertNull(state.executingOwnerId)
        assertNull(state.executingContentType)
        assertTrue(state.ownJobs.isEmpty())
    }

    @Test
    fun lateErrorAfterJobWasPrunedClearsExecutingState() {
        JobRegistry.registerJob("p1", "TEXT_TO_VIDEO", ContentType.VIDEO)
        JobRegistry.updateFromServerQueue(runningSnapshot("p1"))
        assertNotNull(JobRegistry.queueState.value.executingPromptId)

        // A queue poll dropped the job while the server still reports it as executing
        JobRegistry.removeJob("p1")
        assertTrue(JobRegistry.queueState.value.ownJobs.isEmpty())
        assertEquals("p1", JobRegistry.queueState.value.executingPromptId)

        // The execution_error arrives late: no job in ownJobs, yet executing must be cleared
        JobRegistry.markFailed("p1")

        val state = JobRegistry.queueState.value
        assertNull(state.executingPromptId)
        assertNull(state.executingOwnerId)
        assertNull(state.executingContentType)
    }

    @Test
    fun lateErrorWithKnownOwnerIsStillRemembered() {
        JobRegistry.registerJob("p1", "TEXT_TO_VIDEO", ContentType.VIDEO)
        JobRegistry.updateFromServerQueue(runningSnapshot("p1"))
        JobRegistry.removeJob("p1")

        val failure = JobFailure("p1", "TEXT_TO_VIDEO", "3", "SaveVideo", "disk full")
        JobRegistry.markFailed("p1", failure)

        val state = JobRegistry.queueState.value
        assertNull(state.executingPromptId)
        assertEquals(failure, state.lastFailure)
    }

    @Test
    fun anotherClientsFailureIsNotShownAsOurLastFailure() {
        JobRegistry.updateFromServerQueue(runningSnapshot("ext"))
        assertEquals("ext", JobRegistry.queueState.value.executingPromptId)

        JobRegistry.markFailed("ext", JobFailure("ext", null, "1", "SomeNode", "boom"))

        val state = JobRegistry.queueState.value
        assertNull("another client's error must not fill lastFailure", state.lastFailure)
        assertNull("its executing state is still cleared", state.executingPromptId)
    }

    @Test
    fun newSubmissionSupersedesTheFailureNotice() {
        JobRegistry.registerJob("p1", "TEXT_TO_IMAGE", ContentType.IMAGE)
        JobRegistry.markFailed("p1", JobFailure("p1", "TEXT_TO_IMAGE", null, null, "boom"))
        assertNotNull(JobRegistry.queueState.value.lastFailure)

        JobRegistry.registerJob("p2", "TEXT_TO_IMAGE", ContentType.IMAGE)
        assertNull(JobRegistry.queueState.value.lastFailure)
    }
}
