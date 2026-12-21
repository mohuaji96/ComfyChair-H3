package sh.hnet.comfychair.queue

import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import sh.hnet.comfychair.viewmodel.ContentType
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Item 12: `updateFromServerQueue` and `registerJob` are serialized, so a concurrent poll cannot drop a fresh job. */
class JobRegistryConcurrencyTest {

    @Before
    fun setUp() {
        JobRegistry.clear()
    }

    @After
    fun tearDown() {
        JobRegistry.clear()
    }

    @Test
    fun concurrentQueueUpdateAndRegistrationKeepTheNewJob() {
        repeat(80) {
            JobRegistry.clear()
            val start = CountDownLatch(1)
            val done = CountDownLatch(2)
            val snapshot = QueueSnapshot(running = emptyList(), pending = listOf("new-job"))

            val registrar = Thread {
                start.await()
                try {
                    JobRegistry.registerJob("new-job", "TEXT_TO_IMAGE", ContentType.IMAGE)
                } finally {
                    done.countDown()
                }
            }
            val updater = Thread {
                start.await()
                try {
                    JobRegistry.updateFromServerQueue(snapshot)
                } finally {
                    done.countDown()
                }
            }
            registrar.start()
            updater.start()
            start.countDown()
            assertTrue("both operations must finish", done.await(5, TimeUnit.SECONDS))
            registrar.join()
            updater.join()
            assertTrue(
                "a job registered while a queue snapshot was applied must not be lost",
                JobRegistry.queueState.value.ownJobs.containsKey("new-job")
            )
            assertTrue("the snapshot's size must be applied", JobRegistry.queueState.value.totalQueueSize == 1)
        }
    }
}
