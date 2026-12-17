package tech.shaffersoftworks.remotescreens.player.data.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verifyBlocking
import tech.shaffersoftworks.remotescreens.player.data.preferences.PinnedAddOn
import tech.shaffersoftworks.remotescreens.player.data.preferences.PlayerPreferencesRepository
import tech.shaffersoftworks.remotescreens.shared.TlsEndpoint

class AddOnTrustTest {
    private val tls = TlsEndpoint(port = 8101, intercomPort = 8767, publicKeyPin = "pin")
    private val pinned = PinnedAddOn(publicKeyPin = "pin", port = 8101, intercomPort = 8767)

    @Test
    fun anUnpairedTabletPinsTheFirstAddOnKey() = runTest {
        val preferences = preferences(token = null, pairedServerId = null)

        assertTrue(AddOnTrust(preferences).learn(tls, serverId = "addon"))
        verifyBlocking(preferences) { setPinnedAddOn(pinned) }
    }

    @Test
    fun aPairedTabletPinsOnlyTheKeyOfTheAddOnHoldingItsToken() = runTest {
        val own = preferences(token = "token", pairedServerId = "addon")
        assertTrue(AddOnTrust(own).learn(tls, serverId = "addon"))

        val other = preferences(token = "token", pairedServerId = "addon")
        assertFalse(AddOnTrust(other).learn(tls, serverId = "test-addon"))
        verifyBlocking(other, never()) { setPinnedAddOn(any()) }
    }

    @Test
    fun aHeldPinIsNeverReplaced() = runTest {
        val preferences = preferences(token = null, pairedServerId = null, pin = pinned)
        val trust = AddOnTrust(preferences)

        assertFalse(trust.learn(tls.copy(publicKeyPin = "another"), serverId = "addon"))
        assertEquals("pin", trust.currentPin)
    }

    @Test
    fun anotherKeyMakesAnUnpairedTabletForgetThePin() = runTest {
        val preferences = preferences(token = null, pairedServerId = null, pin = pinned)
        val trust = AddOnTrust(preferences)
        trust.current()

        trust.onKeyMismatch("10.0.0.5:8100")

        verifyBlocking(preferences) { setPinnedAddOn(null) }
        assertNull(trust.currentPin)
    }

    @Test
    fun anotherKeyLeavesAPairedTabletsPin() = runTest {
        val preferences = preferences(token = "token", pairedServerId = "addon", pin = pinned)
        val trust = AddOnTrust(preferences)
        trust.current()

        trust.onKeyMismatch("10.0.0.5:8100")

        verifyBlocking(preferences, never()) { setPinnedAddOn(any()) }
        assertEquals("pin", trust.currentPin)
    }

    private fun preferences(
        token: String?,
        pairedServerId: String?,
        pin: PinnedAddOn? = null,
    ): PlayerPreferencesRepository = mock {
        on { this.token } doReturn flowOf(token)
        on { this.pairedServerId } doReturn flowOf(pairedServerId)
        on { pinnedAddOn } doReturn MutableStateFlow(pin)
    }
}
