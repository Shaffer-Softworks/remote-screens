package tech.shaffersoftworks.remotescreens.server.intercom

import java.security.MessageDigest

/**
 * Who may use the intercom port (8766): a paired tablet sending its player token, or the Home Assistant integration
 * sending the add-on's API key. Either arrives as `Authorization: Bearer <secret>` on the request. The ingress panel
 * does not come through here; [OnlyIngress][tech.shaffersoftworks.remotescreens.server.plugins.OnlyIngress] guards it.
 */
class IntercomAccess(
    private val isTrustedToken: (String) -> Boolean,
    private val apiKey: () -> String,
) {
    /** Whether [authorization], the request's `Authorization` header, names a paired tablet or the integration. */
    fun allows(authorization: String?): Boolean {
        val secret = authorization
            ?.takeIf { it.startsWith(BEARER_PREFIX) }
            ?.removePrefix(BEARER_PREFIX)
            ?.trim()
            .orEmpty()

        return secret.isNotEmpty() && (isApiKey(secret) || isTrustedToken(secret))
    }

    private fun isApiKey(secret: String): Boolean {
        val expected = apiKey()

        return expected.isNotEmpty() &&
            MessageDigest.isEqual(secret.toByteArray(), expected.toByteArray())
    }

    private companion object {
        const val BEARER_PREFIX = "Bearer "
    }
}
