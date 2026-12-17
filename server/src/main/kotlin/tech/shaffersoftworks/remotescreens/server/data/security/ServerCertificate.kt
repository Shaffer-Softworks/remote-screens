package tech.shaffersoftworks.remotescreens.server.data.security

import io.ktor.network.tls.certificates.buildKeyStore
import io.ktor.network.tls.certificates.saveToFile
import io.ktor.network.tls.extensions.HashAlgorithm
import io.ktor.network.tls.extensions.SignatureAlgorithm
import tech.shaffersoftworks.remotescreens.shared.Protocol
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Base64
import javax.security.auth.x500.X500Principal

private const val KEY_STORE_FILE = "tls.p12"
private const val EC_KEY_BITS = 256
private const val VALID_DAYS = 20L * 365
private const val SHORT_FINGERPRINT_CHARS = 6

/**
 * The add-on's own TLS key and self-signed certificate, made once and kept in [dataDir] across restarts, updates
 * and backups. A paired tablet pins [publicKeyPin]; the integration pins [certificateSha256], because aiohttp can
 * only check the whole certificate. The certificate names [Protocol.TLS_SERVER_NAME], which the tablet sends as
 * the server name whatever address it dials, so no LAN address has to be in it.
 */
class ServerCertificate(dataDir: File) {
    private val file = File(dataDir, KEY_STORE_FILE)

    val keyStore: KeyStore by lazy { load() ?: create() }

    val certificate: X509Certificate
        get() = keyStore.getCertificate(ALIAS) as X509Certificate

    /** SHA-256 of the public key (SubjectPublicKeyInfo), standard Base64. A remade certificate keeps it. */
    val publicKeyPin: String by lazy { publicKeyPin(certificate) }

    /** SHA-256 of the certificate's DER bytes, lowercase hex. */
    val certificateSha256: String by lazy { sha256(certificate.encoded).toHex() }

    /** The first characters of [publicKeyPin]'s hex, for a person to compare at pairing. */
    val shortFingerprint: String by lazy { shortFingerprint(publicKeyPin) }

    private fun load(): KeyStore? {
        if (!file.exists()) return null

        return runCatching {
            KeyStore.getInstance("PKCS12").apply {
                file.inputStream().use { load(it, PASSWORD.toCharArray()) }
            }.takeIf { it.containsAlias(ALIAS) }
        }.getOrNull()
    }

    private fun create(): KeyStore {
        val created = buildKeyStore {
            certificate(ALIAS) {
                password = PASSWORD
                hash = HashAlgorithm.SHA256
                sign = SignatureAlgorithm.ECDSA
                keySizeInBits = EC_KEY_BITS
                daysValid = VALID_DAYS
                subject = X500Principal("CN=${Protocol.TLS_SERVER_NAME}, O=Remote Screens")
                domains = listOf(Protocol.TLS_SERVER_NAME)
                ipAddresses = emptyList()
            }
        }

        created.saveToFile(file, PASSWORD)
        file.setReadable(false, false)
        file.setReadable(true, true)

        return created
    }

    companion object {
        const val ALIAS = "remote-screens"

        /** The key store sits in the add-on's private `/data`; the password only satisfies the PKCS12 format. */
        const val PASSWORD = "remote-screens"

        fun publicKeyPin(certificate: X509Certificate): String =
            Base64.getEncoder().encodeToString(sha256(certificate.publicKey.encoded))

        fun shortFingerprint(publicKeyPin: String): String =
            Base64.getDecoder().decode(publicKeyPin).toHex().take(SHORT_FINGERPRINT_CHARS).uppercase()

        private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

        private fun ByteArray.toHex(): String = joinToString(separator = "") { byte -> "%02x".format(byte) }
    }
}
