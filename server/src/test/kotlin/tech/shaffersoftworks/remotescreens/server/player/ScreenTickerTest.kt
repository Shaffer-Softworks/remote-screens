package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.runBlocking
import org.junit.Test
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.i18n.LanguageRepository
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.shared.ScreenSettings
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.nio.file.Files
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZonedDateTime
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class ScreenTickerTest {
    private val homeAssistant = DemoHome()
    private val layoutRepository = LayoutRepository(Files.createTempDirectory("ticker").toFile())
    private val languages = LanguageRepository(homeAssistant, layoutRepository)
    private val zone = ScreenClock(homeAssistant, languages).zone()

    private fun clockAt(hour: Int, minute: Int): ScreenClock {
        val local = LocalDateTime.of(2026, 12, 2, hour, minute, 30)
        val clock = Clock.fixed(local.atZone(zone).toInstant(), zone)

        return ScreenClock(homeAssistant, languages, clock)
    }

    private class FakeScreen(
        override val deviceId: String = "tablet",
        private val fails: Boolean = false,
        private val failsAtNight: Boolean = false,
    ) : TickedScreen {
        val sent = mutableListOf<List<VarValue>>()
        var nightChecks = 0
        var timedUpdates = 0

        override suspend fun sendVars(vars: List<VarValue>) {
            sent += vars
        }

        override suspend fun applyNightSchedule() {
            nightChecks++
            check(!failsAtNight) { "rebuild failed" }
        }

        override suspend fun advanceTimedContent(states: Map<String, EntityState>) {
            timedUpdates++
            check(!fails) { "socket closed" }
        }
    }

    private val night = ScreenSettings(
        nightStart = "22:00",
        nightEnd = "07:00",
        nightDark = true,
        darkTheme = "midnight",
    )

    @Test
    fun theNightThemeIsWornOnlyInsideTheNightWindow() {
        assertEquals("midnight", clockAt(hour = 23, minute = 0).themeIdFor(night))
        assertEquals("midnight", clockAt(hour = 6, minute = 59).themeIdFor(night))
        assertEquals(night.theme, clockAt(hour = 7, minute = 0).themeIdFor(night))
        assertEquals(night.theme, clockAt(hour = 21, minute = 59).themeIdFor(night))
    }

    @Test
    fun aPanelGetsTheNightBrightnessOnlyInsideTheNightWindow() {
        val settings = night.copy(brightness = 80, nightBrightness = 5)

        assertEquals(5, clockAt(hour = 23, minute = 0).panelSettingsFor(settings).brightness)
        assertEquals(5, clockAt(hour = 6, minute = 59).panelSettingsFor(settings).brightness)
        assertEquals(settings, clockAt(hour = 7, minute = 0).panelSettingsFor(settings))
        assertEquals(settings, clockAt(hour = 21, minute = 59).panelSettingsFor(settings))
        val withoutNight = settings.copy(nightStart = null, nightEnd = null)
        assertEquals(withoutNight, clockAt(hour = 23, minute = 0).panelSettingsFor(withoutNight))
    }

    @Test
    fun aPanelInUseIsNeverDarkAtNight() {
        val settings = night.copy(nightBrightness = 0)

        assertEquals(1, clockAt(hour = 23, minute = 0).panelSettingsFor(settings).brightness)
    }

    @Test
    fun everyMinuteSendsTheTimeAndChecksTheNightSchedule() = runBlocking {
        val ticker = ScreenTicker(clockAt(hour = 22, minute = 0)) { emptyMap() }
        val screens = listOf(FakeScreen(), FakeScreen())

        ticker.onMinute(screens)

        for (screen in screens) {
            assertEquals(1, screen.nightChecks)
            assertEquals(listOf(Vars.TIME, Vars.DATE, Vars.DAY), screen.sent.single().map { it.name })
        }
    }

    @Test
    fun oneTabletFailingItsNightSwitchDoesNotStopTheMinute() = runBlocking {
        val ticker = ScreenTicker(clockAt(hour = 22, minute = 0)) { emptyMap() }
        val broken = FakeScreen(deviceId = "hall", failsAtNight = true)
        val fine = FakeScreen(deviceId = "desk")

        ticker.onMinute(listOf(broken, fine))
        ticker.onMinute(listOf(broken, fine))

        assertEquals(2, broken.nightChecks)
        assertEquals(2, fine.nightChecks)
        assertEquals(2, fine.sent.size)
    }

    @Test
    fun oneFailingTabletDoesNotStopTheTick() = runBlocking {
        val ticker = ScreenTicker(clockAt(hour = 12, minute = 0)) { emptyMap() }
        val broken = FakeScreen(fails = true)
        val fine = FakeScreen()

        ticker.onSecond(listOf(broken, fine))

        assertEquals(1, broken.timedUpdates)
        assertEquals(1, fine.timedUpdates)
    }

    @Test
    fun theClockWaitsForTheStartOfTheNextMinute() {
        val now = ZonedDateTime.of(2026, 12, 2, 12, 0, 45, 500_000_000, zone)

        assertEquals(14_500.milliseconds, ScreenTicker.untilNextMinute(now))
        assertEquals(200.milliseconds, ScreenTicker.untilNextMinute(now.withSecond(59).withNano(900_000_000)))
        assertEquals(60.seconds, ScreenTicker.untilNextMinute(now.withSecond(0).withNano(0)))
    }
}
