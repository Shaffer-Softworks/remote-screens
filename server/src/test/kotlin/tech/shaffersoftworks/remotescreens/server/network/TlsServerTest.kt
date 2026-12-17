package tech.shaffersoftworks.remotescreens.server.network

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.server.application.install
import io.ktor.server.plugins.origin
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.security.ServerCertificate
import tech.shaffersoftworks.remotescreens.shared.Protocol
import java.net.ServerSocket
import java.nio.file.Files
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import io.ktor.client.engine.cio.CIO as ClientCIO
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets

/** The Netty server a tablet reaches, with the same client engine and pinning the player uses. */
class TlsServerTest {
    private val certificate = ServerCertificate(Files.createTempDirectory("tls").toFile())
    private val plainPort = freePort()
    private val tlsPort = freePort()

    private val server = plainAndTlsServer(plainPort = plainPort, tlsPort = tlsPort, certificate = certificate) {
        install(WebSockets)

        routing {
            get("/health") { call.respondText("ok") }
            get("/scheme") { call.respondText(call.request.origin.scheme) }

            webSocket("/echo") {
                val text = (incoming.receive() as Frame.Text).readText()
                send(Frame.Text("echo $text"))
            }
        }
    }

    @BeforeTest
    fun start() {
        server.start(wait = false)
    }

    @AfterTest
    fun stop() {
        server.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
    }

    @Test
    fun aClientPinningTheKeyReachesHttpsAndWss() = runBlocking {
        val client = pinnedClient(certificate.publicKeyPin)

        assertEquals("ok", client.get("https://127.0.0.1:$tlsPort/health").bodyAsText())
        assertEquals("https", client.get("https://127.0.0.1:$tlsPort/scheme").bodyAsText())

        client.webSocket("wss://127.0.0.1:$tlsPort/echo") {
            send(Frame.Text("hello"))
            assertEquals("echo hello", (incoming.receive() as Frame.Text).readText())
        }

        client.close()
    }

    @Test
    fun aClientPinningAnotherKeyIsRefused() = runBlocking {
        val client = pinnedClient("c29tZW9uZSBlbHNl")

        assertFails { client.get("https://127.0.0.1:$tlsPort/health") }
        client.close()
    }

    @Test
    fun thePlainPortStillAnswersOlderTablets() = runBlocking {
        val client = HttpClient(ClientCIO)

        assertEquals("ok", client.get("http://127.0.0.1:$plainPort/health").bodyAsText())
        assertEquals("http", client.get("http://127.0.0.1:$plainPort/scheme").bodyAsText())
        client.close()
    }

    private fun pinnedClient(pin: String): HttpClient = HttpClient(ClientCIO) {
        engine {
            https {
                serverName = Protocol.TLS_SERVER_NAME
                trustManager = PinTrustManager(pin)
            }
        }

        install(ClientWebSockets)
    }

    private class PinTrustManager(private val pin: String) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String?) {
            if (ServerCertificate.publicKeyPin(chain.first()) != pin) {
                throw CertificateException("Not the paired add-on")
            }
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String?) =
            throw CertificateException("No client certificates")

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    private companion object {
        fun freePort(): Int = ServerSocket(0).use { it.localPort }
    }
}
