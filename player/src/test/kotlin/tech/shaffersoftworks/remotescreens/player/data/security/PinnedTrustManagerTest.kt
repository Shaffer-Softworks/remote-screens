package tech.shaffersoftworks.remotescreens.player.data.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class PinnedTrustManagerTest {
    @Test
    fun theAddOnWithThePinnedKeyIsTrusted() {
        PinnedTrustManager { PIN_A }.checkServerTrusted(arrayOf(certificate(CERTIFICATE_A)), "ECDHE_ECDSA")
    }

    @Test
    fun anotherKeyIsAnotherServer() {
        assertThrows(AddOnKeyMismatchException::class.java) {
            PinnedTrustManager { PIN_A }.checkServerTrusted(arrayOf(certificate(CERTIFICATE_B)), "ECDHE_ECDSA")
        }
    }

    @Test
    fun withNoPinNothingIsTrusted() {
        val error = assertThrows(CertificateException::class.java) {
            PinnedTrustManager { null }.checkServerTrusted(arrayOf(certificate(CERTIFICATE_A)), "ECDHE_ECDSA")
        }

        assertEquals(CertificateException::class.java, error.javaClass)
    }

    @Test
    fun thePinIsTheSha256OfThePublicKeyAndItsStartIsTheFingerprint() {
        assertEquals(PIN_A, PinnedTrustManager.publicKeyPin(certificate(CERTIFICATE_A)))
        assertEquals("331F44", PinnedTrustManager.shortFingerprint(PIN_A))
        assertEquals("", PinnedTrustManager.shortFingerprint("not base64!"))
    }

    private fun certificate(pem: String): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(pem.trimIndent().byteInputStream()) as X509Certificate

    private companion object {
        /** `openssl x509 -pubkey | openssl pkey -pubin -outform DER | openssl dgst -sha256 -binary | base64` */
        const val PIN_A = "Mx9E2kdo+hXtNvVUS2xYSFxCZh6jXZ9LbzVh/IMTapM="

        const val CERTIFICATE_A = """
            -----BEGIN CERTIFICATE-----
            MIIBcTCCARigAwIBAgIUPlqRUsRGUJCMzADMf7/GkbyYr9EwCgYIKoZIzj0EAwIw
            HzEdMBsGA1UEAwwUcmVtb3RlLXNjcmVlbnMubG9jYWwwHhcNMjYxMjE3MDA0MjUy
            WhcNNDYxMjEyMDA0MjUyWjAfMR0wGwYDVQQDDBRyZW1vdGUtc2NyZWVucy5sb2Nh
            bDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABE2sqR0E5ssnNRw7G7P/7Hd94NGg
            BgRbZTprPxYuNqiodgrmosFs/IjA7TN3+b+WP+w83WZhbiRgs2jmZaUmynejMjAw
            MB0GA1UdDgQWBBSXkNTtJx+Bdu2mHhnJeOnwyumuDjAPBgNVHRMBAf8EBTADAQH/
            MAoGCCqGSM49BAMCA0cAMEQCIFWErfgTh/D4fYE16LaY7rrhBKi7Dg1D1/MitlU5
            78trAiA0hM5Rli1pA0T1W4ouaKPDb0F5vwY2VCjH7x5ek/EZCA==
            -----END CERTIFICATE-----
        """

        const val CERTIFICATE_B = """
            -----BEGIN CERTIFICATE-----
            MIIBcjCCARigAwIBAgIUBy3VCEpouSRaNyCmljYefB0HbokwCgYIKoZIzj0EAwIw
            HzEdMBsGA1UEAwwUcmVtb3RlLXNjcmVlbnMubG9jYWwwHhcNMjYxMjE3MDA0MjUy
            WhcNNDYxMjEyMDA0MjUyWjAfMR0wGwYDVQQDDBRyZW1vdGUtc2NyZWVucy5sb2Nh
            bDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABD+n7jjp2wfkWud0tFnO1GNSMeaq
            BVvloWKQAO4tsKmKEygAhrlzE2b0ioCZuaThL027/YzT9v7Mm9N/LE7v3/+jMjAw
            MB0GA1UdDgQWBBSpGzBphuGU3z5jmNPr8lxm6t5eVjAPBgNVHRMBAf8EBTADAQH/
            MAoGCCqGSM49BAMCA0gAMEUCIAkUooAYpSGgPAdbTsLHub0vtDl+kOkZdmcsHWuk
            m3j8AiEA3i7cEMw2qQNjQiTHe9Yz+k+eeCfjGGL76jzaeLIjiko=
            -----END CERTIFICATE-----
        """
    }
}
