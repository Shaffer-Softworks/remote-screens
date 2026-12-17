package tech.shaffersoftworks.remotescreens.server.intercom

import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.routing.routing
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tech.shaffersoftworks.remotescreens.server.intercomModule
import tech.shaffersoftworks.remotescreens.server.plugins.OnlyIngress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets

/** Port 8766 needs a paired tablet's token or the integration's API key; the ingress panel route does not. */
class IntercomPortAuthTest {
    @Test
    fun aTabletWithItsTokenRegisters() = testApplication {
        intercomPort()
        val client = createClient { install(ClientWebSockets) }

        client.webSocket(
            urlString = "/webrtc",
            request = { header(HttpHeaders.Authorization, "Bearer $TABLET_TOKEN") },
        ) {
            send(Frame.Text(REGISTER))
            val reply = (incoming.receive() as Frame.Text).readText()

            assertTrue(reply.contains(""""type":"registered""""), reply)
        }
    }

    @Test
    fun theIntegrationWithTheApiKeyRegisters() = testApplication {
        intercomPort()
        val client = createClient { install(ClientWebSockets) }

        client.webSocket(
            urlString = "/webrtc",
            request = { header(HttpHeaders.Authorization, "Bearer $API_KEY") },
        ) {
            send(Frame.Text("""{"type":"register","clientId":"ha-card","displayName":"Mike"}"""))
            val reply = (incoming.receive() as Frame.Text).readText()

            assertTrue(reply.contains(""""type":"registered""""), reply)
        }
    }

    @Test
    fun aSocketWithoutATokenIsRefused() = testApplication {
        intercomPort()
        val client = createClient { install(ClientWebSockets) }

        assertFailsWith<Exception> {
            client.webSocket("/webrtc") { send(Frame.Text(REGISTER)) }
        }
    }

    @Test
    fun aSocketWithAWrongTokenIsRefused() = testApplication {
        intercomPort()
        val client = createClient { install(ClientWebSockets) }

        assertFailsWith<Exception> {
            client.webSocket(
                urlString = "/webrtc",
                request = { header(HttpHeaders.Authorization, "Bearer not-a-tablet") },
            ) { send(Frame.Text(REGISTER)) }
        }
    }

    @Test
    fun theRosterNeedsATokenOrTheApiKey() = testApplication {
        intercomPort()

        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/clients").status)

        val wrong = client.get("/api/clients") { header(HttpHeaders.Authorization, "Bearer wrong") }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)

        val asTablet = client.get("/api/clients") { header(HttpHeaders.Authorization, "Bearer $TABLET_TOKEN") }
        assertEquals(HttpStatusCode.OK, asTablet.status)
        assertEquals("""{"clients":[]}""", asTablet.bodyAsText())

        val asIntegration = client.get("/api/clients") { header(HttpHeaders.Authorization, "Bearer $API_KEY") }
        assertEquals(HttpStatusCode.OK, asIntegration.status)
    }

    @Test
    fun thePanelRouteBehindIngressNeedsNoToken() = testApplication {
        val signaling = SignalingService(CoroutineScope(SupervisorJob() + Dispatchers.Default))

        application {
            install(WebSockets)

            routing {
                install(OnlyIngress) { isEnforced = false }
                signalingRoutes(signaling)
            }
        }

        val client = createClient { install(ClientWebSockets) }

        client.webSocket("/webrtc") {
            send(Frame.Text("""{"type":"register","clientId":"ha-panel","displayName":"Home Assistant"}"""))
            val reply = (incoming.receive() as Frame.Text).readText()

            assertTrue(reply.contains(""""type":"registered""""), reply)
        }

        assertEquals(HttpStatusCode.OK, client.get("/api/clients").status)
    }

    private fun ApplicationTestBuilder.intercomPort() {
        val signaling = SignalingService(CoroutineScope(SupervisorJob() + Dispatchers.Default))

        val access = IntercomAccess(
            isTrustedToken = { token -> token == TABLET_TOKEN },
            apiKey = { API_KEY },
        )

        application { intercomModule(signaling = signaling, access = access) }
    }

    private companion object {
        const val TABLET_TOKEN = "tablet-token"
        const val API_KEY = "integration-key"
        const val REGISTER = """{"type":"register","clientId":"station-kitchen","displayName":"Kitchen"}"""
    }
}
