package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.Job
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Session timers are added from several threads at once, while finished ones are pruned. */
class SessionJobsTest {
    @Test
    fun jobsAddedFromManyThreadsAreAllKeptAndCancelled() {
        val jobs = SessionJobs()
        val added = List(THREADS * PER_THREAD) { Job() }
        val pool = Executors.newFixedThreadPool(THREADS + 1)
        val start = CountDownLatch(1)

        repeat(THREADS) { thread ->
            pool.execute {
                start.await()

                for (index in 0 until PER_THREAD) jobs += added[thread * PER_THREAD + index]
            }
        }

        pool.execute {
            start.await()
            repeat(PER_THREAD) { jobs.prune() }
        }

        start.countDown()
        pool.shutdown()
        assertTrue(pool.awaitTermination(TIMEOUT_S, TimeUnit.SECONDS))

        assertEquals(THREADS * PER_THREAD, jobs.size, "no add is lost, and pruning keeps running jobs")
        jobs.cancelAll()
        assertTrue(added.all { it.isCancelled })
        assertEquals(0, jobs.size)
    }

    private companion object {
        const val THREADS = 8
        const val PER_THREAD = 2_000
        const val TIMEOUT_S = 30L
    }
}
