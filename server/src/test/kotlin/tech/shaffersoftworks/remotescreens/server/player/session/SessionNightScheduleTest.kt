package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.ScreenSettings
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.assertEquals

/** Night for a player that stays connected: a panel is told its brightness, and a tablet goes by its own clock. */
class SessionNightScheduleTest {
    private class SettableClock : Clock() {
        var now: Instant = Instant.EPOCH

        override fun instant(): Instant = now

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId): Clock = fixed(now, zone)
    }

    private val clock = SettableClock()
    private val harnesses = mutableListOf<SessionHarness>()

    @After
    fun tearDown() = harnesses.forEach { it.close() }

    @Test
    fun aPanelDimsWhenNightBeginsAndBrightensWhenItEnds() = runBlocking {
        val harness = harnessOf(PANEL)
        harness.setTime(hour = 21, minute = 59)
        harness.session.greetPlayer()
        assertEquals(listOf(DAY_PERCENT), harness.brightness())

        assertEquals(emptyList(), harness.brightnessAfterMinute(hour = 21, minute = 59))
        assertEquals(listOf(NIGHT_PERCENT), harness.brightnessAfterMinute(hour = 22, minute = 0))
        assertEquals(emptyList(), harness.brightnessAfterMinute(hour = 22, minute = 1))
        assertEquals(listOf(DAY_PERCENT), harness.brightnessAfterMinute(hour = 7, minute = 0))
    }

    @Test
    fun aPanelThatConnectsAtNightStartsDimmed() = runBlocking {
        val harness = harnessOf(PANEL)
        harness.setTime(hour = 23, minute = 0)
        harness.session.greetPlayer()

        assertEquals(listOf(NIGHT_PERCENT), harness.brightness())
    }

    @Test
    fun aTabletGetsItsSettingsAsTheyAre() = runBlocking {
        val harness = harnessOf(SessionHarness.ALL_CAPABILITIES)
        harness.setTime(hour = 21, minute = 59)
        harness.session.greetPlayer()

        assertEquals(emptyList(), harness.brightnessAfterMinute(hour = 22, minute = 0))
        harness.session.reload()
        assertEquals(SETTINGS, harness.sent<ServerMessage.Settings>().single().settings)
    }

    private fun harnessOf(capabilities: List<String>): SessionHarness = SessionHarness(
        screen = SessionHarness.SCREEN.copy(settings = SETTINGS),
        capabilities = capabilities,
        clock = clock,
    ).also(harnesses::add)

    private fun SessionHarness.setTime(hour: Int, minute: Int) {
        val zone = context.screenClock.zone()
        clock.now = LocalDateTime.of(2026, 12, 2, hour, minute).atZone(zone).toInstant()
    }

    private suspend fun SessionHarness.brightnessAfterMinute(hour: Int, minute: Int): List<Int> {
        socket.clearSent()
        setTime(hour = hour, minute = minute)
        session.applyNightSchedule()

        return brightness()
    }

    private fun SessionHarness.brightness(): List<Int> =
        sent<ServerMessage.Settings>().map { it.settings.brightness }

    private companion object {
        const val DAY_PERCENT = 80
        const val NIGHT_PERCENT = 5
        val PANEL = listOf(Protocol.CAPABILITY_PANEL)
        val SETTINGS = ScreenSettings(
            brightness = DAY_PERCENT,
            nightStart = "22:00",
            nightEnd = "07:00",
            nightBrightness = NIGHT_PERCENT,
        )
    }
}
