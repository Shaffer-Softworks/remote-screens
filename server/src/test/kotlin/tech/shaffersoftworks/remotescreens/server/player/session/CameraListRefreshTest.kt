package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureSource
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHarness.Companion.SCREEN
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** The cameras page's stills are fetched again when the page is opened, and never while another page is on show. */
class CameraListRefreshTest {
    /** A clock the test moves, so a refresh interval passes at once. */
    private class MovableClock : Clock() {
        @Volatile
        var time: Instant = Instant.parse("2026-12-30T19:00:00Z")

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = fixed(time, zone)

        override fun instant(): Instant = time
    }

    private val clock = MovableClock()

    private val harness = SessionHarness(
        screen = SCREEN.copy(pages = SCREEN.pages + DemoLayout.camerasPage()),
        clock = clock,
    )
    private val camerasPage = SCREEN.pages.size

    @After
    fun tearDown() = harness.close()

    private fun listStills(): Int =
        harness.socket.sent().count { it is ServerMessage.Bitmap && it.name.startsWith("cam.list.") }

    /** Runs the once-a-second work until a list still is sent; null when none is within [WAIT]. */
    private suspend fun awaitStill(): Unit? = withTimeoutOrNull(WAIT) {
        while (listStills() == 0) {
            harness.session.advanceTimedContent(harness.homeAssistant.states.value)
            delay(POLL)
        }
    }

    @Test
    fun staleStillsAreFetchedWhenThePageOpensAndNotBefore() = runBlocking {
        harness.session.greetPlayer()
        assertNotNull(awaitStill(), "the stills come with the document")
        delay(SETTLE)
        clock.time += PAST_REFRESH
        harness.socket.clearSent()

        repeat(TICKS) {
            harness.session.advanceTimedContent(harness.homeAssistant.states.value)
            delay(POLL)
        }

        assertEquals(0, listStills(), "nothing is refreshed while another page is on show")

        harness.session.handlePlayerMessage(PlayerMessage.PageShown(camerasPage))

        assertNotNull(awaitStill(), "opening the page fetches new stills")
    }

    @Test
    fun aPictureWithoutAPageIsRefreshedOnEveryPage() {
        val slot = PictureSlot(
            name = "cam",
            source = PictureSource.Camera("camera.front_door"),
            widthPx = 1,
            heightPx = 1,
            refreshSeconds = 5,
        )

        assertEquals(5, slot.refreshSecondsOn(page = 0))
        assertEquals(5, slot.refreshSecondsOn(page = 3))
    }

    private companion object {
        const val TICKS = 10
        val POLL = 50.milliseconds
        val WAIT = 5.seconds

        /** Lets the document's own pictures all arrive before the clock moves. */
        val SETTLE = 500.milliseconds

        /** Longer than the list's refresh interval. */
        val PAST_REFRESH: Duration = Duration.ofMinutes(1)
    }
}
