package tech.shaffersoftworks.remotescreens.server.player

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.shared.AppLogEntry
import tech.shaffersoftworks.remotescreens.shared.AppLogLevel
import tech.shaffersoftworks.remotescreens.shared.Protocol
import kotlin.test.Test
import kotlin.test.assertEquals
import java.io.File
import java.nio.file.Files

class PlayerAppLogsTest {
    private fun entry(eventId: String, message: String = "message") = AppLogEntry(
        eventId = eventId,
        timestampMs = 1L,
        level = AppLogLevel.WARNING,
        tag = "Player",
        message = message,
    )

    @Test
    fun invalidIdsAreLeftOutOfTheAcknowledgement() {
        val acknowledged = PlayerAppLogs().write("tablet", listOf(entry("ok"), entry(" "), entry("x".repeat(101))))
        assertEquals(listOf("ok"), acknowledged)
    }

    @Test
    fun aBatchOverTheLimitIsNotAcknowledged() {
        val batch = List(Protocol.MAX_APP_LOG_BATCH + 1) { index -> entry("event-$index") }
        assertEquals(emptyList(), PlayerAppLogs().write("tablet", batch))
    }

    @Test
    fun repeatedIdsAreAcknowledgedOnceAndAnotherTabletsSameIdIsNew() {
        val appLogs = PlayerAppLogs()
        assertEquals(listOf("same"), appLogs.write("tablet", listOf(entry("same"), entry("same"))))
        assertEquals(listOf("same"), appLogs.write("tablet", listOf(entry("same"))))
        assertEquals(listOf("same"), appLogs.write("other", listOf(entry("same"))))
    }

    @Test
    fun withARetracerEntriesAreAcknowledgedAtOnceAndWrittenInOrderWithSourceNames() = runTest {
        val mapId = "0".repeat(64)
        val directory: File = Files.createTempDirectory("mappings").toFile()

        File(directory, "build.txt").writeText(
            "# {\"id\":\"com.android.tools.r8.mapping\",\"version\":\"2.2\"}\n" +
                "# pg_map_id: $mapId\n" +
                "tech.shaffersoftworks.remotescreens.player.Widget -> a:\n" +
                "# {\"id\":\"sourceFile\",\"fileName\":\"Widget.kt\"}\n" +
                "    1:1:void render():10:10 -> b\n",
        )

        val logger = LoggerFactory.getLogger(PlayerSession::class.java) as Logger
        val appender = ListAppender<ILoggingEvent>().apply { start() }
        logger.addAppender(appender)
        val worker = StandardTestDispatcher(testScheduler)

        try {
            val appLogs = PlayerAppLogs(
                retracer = TabletStackRetracer(directory),
                scope = backgroundScope,
                ioDispatcher = worker,
            )

            val trace = entry(eventId = "trace", message = "Failed\n\tat a.b(r8-map-id-$mapId:1)")
            assertEquals(listOf("trace", "plain"), appLogs.write("tablet", listOf(trace, entry("plain"))))
            assertEquals(emptyList(), appender.list)

            testScheduler.runCurrent()

            assertEquals(
                listOf(
                    "Tablet tablet [Player] at 1: Failed  at tech.shaffersoftworks.remotescreens.player.Widget" +
                        ".render(Widget.kt:10)",
                    "Tablet tablet [Player] at 1: message",
                ),
                appender.list.map { it.formattedMessage },
            )
        } finally {
            logger.detachAppender(appender)
            directory.deleteRecursively()
        }
    }
}
