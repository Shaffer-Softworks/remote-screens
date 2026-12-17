package tech.shaffersoftworks.remotescreens.server.data.security

import tech.shaffersoftworks.remotescreens.shared.Protocol
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerCertificateTest {
    @Test
    fun theKeyIsMadeOnceAndKeptAcrossRestarts() {
        val dataDir = Files.createTempDirectory("tls").toFile()
        val first = ServerCertificate(dataDir)
        val pin = first.publicKeyPin
        val restarted = ServerCertificate(dataDir)

        assertEquals(pin, restarted.publicKeyPin)
        assertEquals(first.certificateSha256, restarted.certificateSha256)
    }

    @Test
    fun theCertificateIsAnEcKeyNamedForTheTabletsServerName() {
        val certificate = ServerCertificate(Files.createTempDirectory("tls").toFile()).certificate

        assertEquals("EC", certificate.publicKey.algorithm)
        assertTrue(certificate.sigAlgName.contains("ECDSA"), certificate.sigAlgName)

        val names = certificate.subjectAlternativeNames.orEmpty().map { it[1] }
        assertTrue(Protocol.TLS_SERVER_NAME in names, names.toString())
    }

    @Test
    fun theShortFingerprintIsSixHexCharacters() {
        val certificate = ServerCertificate(Files.createTempDirectory("tls").toFile())

        assertTrue(Regex("[0-9A-F]{6}").matches(certificate.shortFingerprint), certificate.shortFingerprint)
        assertEquals(64, certificate.certificateSha256.length)
    }
}
