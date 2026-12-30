package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.time.ZonedDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

private const val TICK_INTERVAL_MS = 1000L
private const val MIN_CLOCK_DELAY_MS = 200L
private const val SECONDS_PER_MINUTE = 60
private const val MS_PER_SECOND = 1000L
private const val NANOS_PER_MS = 1_000_000

/** What [ScreenTicker] drives on each connected tablet. [PlayerSession] is one. */
interface TickedScreen {
    /** The tablet, for the log. */
    val deviceId: String

    /** Sends [vars] when the tablet shows a screen. */
    suspend fun sendVars(vars: List<VarValue>)

    /** Switches to the screen's dark or day theme, and dims or brightens a panel, when night begins or ends. */
    suspend fun applyNightSchedule()

    /** Timed rebuilds, camera stills that are due, and time-driven vars such as a music playhead. */
    suspend fun advanceTimedContent(states: Map<String, EntityState>)
}

/**
 * The time-driven loops: at the start of every minute the clock vars and the night schedule, and once a
 * second each tablet's timed content. [start] runs them on the connected tablets that [PlayerHub] lists.
 *
 * See docs/SERVER.md.
 */
class ScreenTicker(
    private val screenClock: ScreenClock,
    private val states: () -> Map<String, EntityState>,
) {
    private val logger = LoggerFactory.getLogger(ScreenTicker::class.java)

    /** Runs the minute clock and the one-second tick in [scope] on [screens], read again on every tick. */
    fun start(scope: CoroutineScope, screens: () -> Collection<TickedScreen>) {
        scope.launch {
            while (isActive) {
                delay(untilNextMinute(screenClock.now()))
                onMinute(screens())
            }
        }

        scope.launch {
            while (isActive) {
                delay(TICK_INTERVAL_MS.milliseconds)
                onSecond(screens())
            }
        }
    }

    /** Sends the time and switches themes as night begins or ends. One tablet failing does not stop the others. */
    suspend fun onMinute(screens: Collection<TickedScreen>) {
        val clockVars = screenClock.clockVars()

        for (screen in screens) {
            runCatching {
                screen.sendVars(clockVars)
                screen.applyNightSchedule()
            }.onFailure { exception ->
                if (exception is CancellationException) throw exception

                logger.warn("Minute update for {} failed: {}", screen.deviceId, exception.toString())
            }
        }
    }

    /** Advances each tablet's timed content. One tablet failing does not stop the others. */
    suspend fun onSecond(screens: Collection<TickedScreen>) {
        val current = states()

        for (screen in screens) {
            runCatching { screen.advanceTimedContent(current) }.onFailure { exception ->
                if (exception is CancellationException) throw exception

                logger.debug("Timed update for {} failed: {}", screen.deviceId, exception.message)
            }
        }
    }

    companion object {
        /** How long from [now] to the start of the next minute, at least 200 ms. */
        fun untilNextMinute(now: ZonedDateTime): Duration {
            val untilNextMinuteMs = (SECONDS_PER_MINUTE - now.second) * MS_PER_SECOND - now.nano / NANOS_PER_MS

            return untilNextMinuteMs.coerceAtLeast(MIN_CLOCK_DELAY_MS).milliseconds
        }
    }
}
