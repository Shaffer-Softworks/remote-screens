package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Tile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** A picture, camera or Assist fetch belongs to its session: once the tablet is gone, nothing more is sent to it. */
class SessionMediaScopeTest {
    private val fetchStarted = CompletableDeferred<Unit>()
    private val fetchMayFinish = CompletableDeferred<Unit>()

    /** The demo home, but a picture fetch waits until the test lets it finish. */
    private class SlowPictures(
        private val home: DemoHome,
        private val started: CompletableDeferred<Unit>,
        private val mayFinish: CompletableDeferred<Unit>,
    ) : HomeAssistant by home {
        override suspend fun fetch(path: String): ByteArray? {
            if (CAMERA in path) {
                started.complete(Unit)
                mayFinish.await()
            }

            return home.fetch(path)
        }
    }

    private val harness = SessionHarness(
        screen = CAMERA_SCREEN,
        wrapHome = { home -> SlowPictures(home = home, started = fetchStarted, mayFinish = fetchMayFinish) },
    )

    @After
    fun tearDown() = harness.close()

    @Test
    fun aPictureStillLoadingWhenTheTabletLeavesIsNeverSent() = runBlocking {
        harness.session.greetPlayer()
        withTimeout(FETCH_TIMEOUT) { fetchStarted.await() }

        harness.session.stop()
        harness.socket.clearSent()
        fetchMayFinish.complete(Unit)
        delay(SETTLE)

        val afterStop = harness.socket.sent()
        assertTrue(afterStop.none { it is ServerMessage.Bitmap }, "sent after stop: $afterStop")
    }

    private companion object {
        const val CAMERA = "camera.front_door"
        val FETCH_TIMEOUT = 5.seconds
        val SETTLE = 300.milliseconds

        val CAMERA_SCREEN = Screen(
            id = "home",
            name = "Home",
            pages = listOf(
                Page(
                    id = "main",
                    title = "Main",
                    tiles = listOf(Tile(id = "cam", entityId = CAMERA, col = 0, row = 0)),
                ),
            ),
        )
    }
}
