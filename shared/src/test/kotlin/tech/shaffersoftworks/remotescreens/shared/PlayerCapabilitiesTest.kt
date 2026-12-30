package tech.shaffersoftworks.remotescreens.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerCapabilitiesTest {
    /** Every capability the add-on reads. */
    private val everything = listOf(
        Protocol.CAPABILITY_DEFLATE,
        Protocol.CAPABILITY_VIDEO,
        Protocol.CAPABILITY_MAP,
        Protocol.CAPABILITY_MUSIC_SEARCH,
        Protocol.CAPABILITY_CALENDAR_DIALOGS,
        Protocol.CAPABILITY_ENERGY_DASHBOARD,
        Protocol.CAPABILITY_INTERCOM,
        Protocol.CAPABILITY_ASSIST,
        Protocol.CAPABILITY_NOTIFICATIONS,
        Protocol.CAPABILITY_SENTRY_TEST,
        Protocol.CAPABILITY_SCREENSAVER,
        Protocol.CAPABILITY_MEDIA_PLAYER,
        Protocol.CAPABILITY_NOTIFICATION_SHADE,
        Protocol.CAPABILITY_PANEL,
        Protocol.CAPABILITY_PANEL_SCROLL,
        Protocol.CAPABILITY_PANEL_CARDS,
        Protocol.CAPABILITY_PANEL_PICTURES,
        Protocol.CAPABILITY_PANEL_SIGNAL,
    )

    @Test
    fun aHelloWithEveryCapabilityTurnsEveryFieldOn() {
        val all = PlayerCapabilities(
            deflate = true,
            video = true,
            map = true,
            musicSearch = true,
            calendarDialogs = true,
            energyDashboard = true,
            assist = true,
            intercom = true,
            notifications = true,
            screensaver = true,
            sentryTest = true,
            mediaPlayer = true,
            notificationShade = true,
            panel = true,
            panelScroll = true,
            panelCards = true,
            panelPictures = true,
            panelSignal = true,
        )

        assertEquals(all, PlayerCapabilities.from(everything))
    }

    @Test
    fun aHelloWithNoCapabilitiesIsNone() {
        assertEquals(PlayerCapabilities.NONE, PlayerCapabilities.from(emptyList()))
    }

    /** Players before Dec 2026 also sent `predictions`, `telemetry` and others that no add-on read. */
    @Test
    fun unknownStringsAreIgnored() {
        val caps = PlayerCapabilities.from(listOf("predictions", "VIDEO", Protocol.CAPABILITY_MAP, "telemetry"))

        assertEquals(PlayerCapabilities(map = true), caps)
    }

    /** An October 2026 APK: before the Energy dashboard, Assist, the screensaver and the crash-report test. */
    @Test
    fun anOlderPlayerKeepsTheLaterFeaturesOff() {
        val caps = PlayerCapabilities.from(
            listOf(
                Protocol.CAPABILITY_DEFLATE,
                Protocol.CAPABILITY_VIDEO,
                Protocol.CAPABILITY_MAP,
                Protocol.CAPABILITY_CALENDAR_DIALOGS,
            ),
        )

        assertEquals(PlayerCapabilities(deflate = true, video = true, map = true, calendarDialogs = true), caps)
    }

    @Test
    fun theDefaultIsNone() {
        assertEquals(PlayerCapabilities.NONE, PlayerCapabilities())
    }
}
