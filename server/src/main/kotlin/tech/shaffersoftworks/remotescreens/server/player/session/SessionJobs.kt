package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.Job

/**
 * The timers and feeds one session starts (a confirm prompt clearing itself, a resend after a failed tap, an agenda
 * notice, the screensaver feed), so [cancelAll] can stop them when the tablet goes. Taps, state changes and the
 * timers themselves add from different coroutines and threads, so every access holds the same lock.
 */
internal class SessionJobs {
    private val jobs = mutableListOf<Job>()

    /** Keeps [job] until it finishes or [cancelAll]. */
    operator fun plusAssign(job: Job) {
        synchronized(jobs) { jobs += job }
    }

    /** Forgets the jobs that have finished. */
    fun prune() {
        synchronized(jobs) { jobs.removeAll { !it.isActive } }
    }

    /** Cancels every job still kept. */
    fun cancelAll() {
        val running = synchronized(jobs) { jobs.toList().also { jobs.clear() } }

        running.forEach { it.cancel() }
    }

    /** How many jobs are kept, finished or not. */
    val size: Int get() = synchronized(jobs) { jobs.size }

    /** A copy of the jobs kept now, for tests. */
    fun snapshot(): List<Job> = synchronized(jobs) { jobs.toList() }
}
