package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.di.serverIoDispatcher
import tech.shaffersoftworks.remotescreens.shared.AppLogEntry
import tech.shaffersoftworks.remotescreens.shared.AppLogLevel
import tech.shaffersoftworks.remotescreens.shared.Protocol

private const val MAX_DEVICE_ID = 100
private const val MAX_TAG = 100
private const val MAX_EVENT_ID = 100
private const val MAX_MESSAGE = 4_000
private const val MAX_RETRACED_MESSAGE = 16_000
private const val RETRACE_QUEUE = 1_024
private const val REMEMBERED_EVENTS = 4_096
private val CONTROL_CHARACTERS = Regex("[\\r\\n\\p{Cntrl}]")

/**
 * Writes tablets' warnings and errors to the add-on log. Event IDs are remembered across reconnects so a retried
 * entry is acknowledged without being written twice; the memory is bounded and lasts until the add-on restarts.
 *
 * With a [retracer] and a [scope], entries are written in order by one worker on [ioDispatcher], with R8-renamed
 * stack frames turned back into source names. The first trace from a build takes seconds, so acknowledging never
 * waits for it. An entry that does not fit the worker's queue is written at once, unretraced.
 */
class PlayerAppLogs(
    private val retracer: TabletStackRetracer? = null,
    scope: CoroutineScope? = null,
    ioDispatcher: CoroutineDispatcher = serverIoDispatcher(),
) {
    private val logger = LoggerFactory.getLogger(PlayerSession::class.java)
    private val written = LinkedHashMap<Pair<String, String>, Unit>()
    private val pending = Channel<TabletLogLine>(RETRACE_QUEUE)

    init {
        if (retracer != null && scope != null) {
            scope.launch(ioDispatcher) {
                for (line in pending) log(line, retracer.retrace(line.message))
            }
        } else {
            pending.close()
        }
    }

    /** Returns the event IDs to acknowledge: entries written now or earlier. A batch over the limit gets none. */
    fun write(deviceId: String, entries: List<AppLogEntry>): List<String> {
        if (entries.size > Protocol.MAX_APP_LOG_BATCH) return emptyList()

        return synchronized(written) {
            entries.filter { entry -> entry.eventId.isNotBlank() && entry.eventId.length <= MAX_EVENT_ID }
                .onEach { entry ->
                    val key = deviceId to entry.eventId

                    if (key !in written) {
                        val line = TabletLogLine(deviceId = deviceId, entry = entry)

                        if (!pending.trySend(line).isSuccess) log(line, line.message)

                        remember(key)
                    }
                }
                .map { it.eventId }
                .distinct()
        }
    }

    /** Writes [line] with [message], its text or the retraced text, on one line. */
    private fun log(line: TabletLogLine, message: String) {
        val entry = line.entry

        val text = "Tablet ${clean(line.deviceId, MAX_DEVICE_ID)} [${clean(entry.tag, MAX_TAG)}] " +
            "at ${entry.timestampMs}: ${clean(message, MAX_RETRACED_MESSAGE)}"

        when (entry.level) {
            AppLogLevel.ERROR -> logger.error("{}", text)
            AppLogLevel.WARNING -> logger.warn("{}", text)
        }
    }

    /** Called under the [written] lock. */
    private fun remember(key: Pair<String, String>) {
        written[key] = Unit

        if (written.size > REMEMBERED_EVENTS) written.remove(written.keys.first())
    }

    /** Keeps each event on one line and bounds client-supplied fields. */
    private fun clean(value: String, limit: Int) = value.take(limit).replace(CONTROL_CHARACTERS, " ")

    /** The message keeps its line breaks until it is written, so retrace can read the frames. */
    private class TabletLogLine(val deviceId: String, val entry: AppLogEntry) {
        val message: String = entry.message.take(MAX_MESSAGE)
    }
}
