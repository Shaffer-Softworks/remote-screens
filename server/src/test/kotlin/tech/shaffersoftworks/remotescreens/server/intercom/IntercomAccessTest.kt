package tech.shaffersoftworks.remotescreens.server.intercom

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IntercomAccessTest {
    private val access = IntercomAccess(
        isTrustedToken = { token -> token == TABLET_TOKEN },
        apiKey = { API_KEY },
    )

    @Test
    fun aPairedTabletsTokenIsAllowed() {
        assertTrue(access.allows("Bearer $TABLET_TOKEN"))
    }

    @Test
    fun theIntegrationsApiKeyIsAllowed() {
        assertTrue(access.allows("Bearer $API_KEY"))
    }

    @Test
    fun aMissingWrongOrMalformedSecretIsRefused() {
        assertFalse(access.allows(null))
        assertFalse(access.allows(""))
        assertFalse(access.allows("Bearer "))
        assertFalse(access.allows("Bearer someone-else"))
        assertFalse(access.allows(TABLET_TOKEN))
        assertFalse(access.allows("Basic $API_KEY"))
    }

    @Test
    fun anEmptyApiKeyMatchesNothing() {
        val withoutKey = IntercomAccess(isTrustedToken = { false }, apiKey = { "" })

        assertFalse(withoutKey.allows("Bearer "))
        assertFalse(withoutKey.allows("Bearer x"))
    }

    private companion object {
        const val TABLET_TOKEN = "tablet-token"
        const val API_KEY = "integration-key"
    }
}
