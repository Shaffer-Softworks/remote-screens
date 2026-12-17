package tech.shaffersoftworks.remotescreens.player.data.security

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.X509TrustManager

private const val SHORT_FINGERPRINT_CHARS = 6

/** The add-on answered with another key than the one this tablet pinned: another server, not a network error. */
class AddOnKeyMismatchException(message: String) : CertificateException(message)

/**
 * Trusts only the add-on key this tablet pinned ([pin], the SHA-256 of its public key, standard Base64). No pin
 * trusts nothing: the player never opens TLS before it has one. The certificate's names and dates are not checked;
 * the add-on's certificate is self-signed and the pin is the whole check.
 */
class PinnedTrustManager(private val pin: () -> String?) : X509TrustManager {
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val expected = pin()
        val presented = chain?.firstOrNull()

        if (expected == null || presented == null) {
            throw CertificateException("No add-on key is pinned, or the add-on sent no certificate")
        }

        if (publicKeyPin(presented) != expected) {
            throw AddOnKeyMismatchException("The add-on's key is not the one this tablet paired with")
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("The player accepts no client certificates")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        /** SHA-256 of [certificate]'s SubjectPublicKeyInfo, standard Base64, as the add-on computes it. */
        fun publicKeyPin(certificate: X509Certificate): String = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded),
        )

        /** The first hex characters of [pin], as the editor shows them, for a person to compare at pairing. */
        fun shortFingerprint(pin: String): String = runCatching {
            Base64.getDecoder().decode(pin)
                .joinToString(separator = "") { byte -> "%02x".format(byte) }
                .take(SHORT_FINGERPRINT_CHARS)
                .uppercase()
        }.getOrDefault("")
    }
}
