package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Protocol

/** The hello sends exactly what the add-on reads: nothing it ignores, and nothing it reads left out. */
class PlayerCapabilitiesHelloTest {
    @Test
    fun theHelloSendsTheseCapabilities() {
        val expected = listOf(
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
            Protocol.CAPABILITY_RESTART,
            Protocol.CAPABILITY_NOTIFICATION_SHADE,
            Protocol.CAPABILITY_NOTIFICATION_BAR,
            Protocol.CAPABILITY_TEXT_INPUT_CLIP_PATH,
            Protocol.CAPABILITY_TLS,
        )

        assertEquals(expected, PLAYER_CAPABILITIES)
    }

    @Test
    fun theAddOnReadsEveryCapabilityTheHelloSends() {
        for (capability in PLAYER_CAPABILITIES) {
            assertNotEquals(capability, PlayerCapabilities.NONE, PlayerCapabilities.from(listOf(capability)))
        }
    }

    @Test
    fun theHelloTurnsOnEveryCapabilityTheAddOnReads() {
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
            restart = true,
            notificationShade = true,
            notificationBar = true,
            textInputClipPath = true,
            tls = true,
        )

        assertEquals(all, PlayerCapabilities.from(PLAYER_CAPABILITIES))
    }
}
