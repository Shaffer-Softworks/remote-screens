package tech.shaffersoftworks.remotescreens.server.routes

import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.routing.route
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import io.ktor.server.websocket.WebSockets
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.ListSerializer
import tech.shaffersoftworks.remotescreens.server.config.ServerConfig
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantEvent
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.di.ServerDependencies
import tech.shaffersoftworks.remotescreens.server.player.PLAYERS_CHANGED_EVENT
import tech.shaffersoftworks.remotescreens.server.player.PlayerStatus
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.plugins.ApiJson
import tech.shaffersoftworks.remotescreens.server.plugins.configureSerialization
import tech.shaffersoftworks.remotescreens.server.service.CameraStreamService
import tech.shaffersoftworks.remotescreens.server.service.StreamingHome
import tech.shaffersoftworks.remotescreens.shared.AppLogEntry
import tech.shaffersoftworks.remotescreens.shared.AppLogLevel
import tech.shaffersoftworks.remotescreens.shared.DeviceTelemetry
import tech.shaffersoftworks.remotescreens.shared.EnvironmentTelemetry
import tech.shaffersoftworks.remotescreens.shared.LocationTelemetry
import tech.shaffersoftworks.remotescreens.shared.MediaAction
import tech.shaffersoftworks.remotescreens.shared.MediaState
import tech.shaffersoftworks.remotescreens.shared.MotionTelemetry
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.TabletMedia
import tech.shaffersoftworks.remotescreens.shared.ThermalTelemetry
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import io.ktor.client.plugins.websocket.WebSockets as ClientWebSockets

private const val TABLET_TOKEN = "tablet-token"
private const val POLL_ATTEMPTS = 50
private const val POLL_DELAY_MS = 20L
private val EVENT_TIMEOUT = 5.seconds
private val QUIET_PERIOD = 1.seconds
private const val IDENTIFY_SECONDS = 5
private const val TTS_URL = "http://homeassistant.local:8123/api/tts_proxy/abc.mp3"

class IntegrationPlayersRouteTest {
    private val config = ServerConfig(
        isSupervisor = false,
        isDemo = true,
        homeAssistantWebSocketUrl = "",
        homeAssistantRestUrl = "",
        accessToken = "",
        dataDir = Files.createTempDirectory("data").toFile(),
        staticDir = null,
        apkDir = null,
        ingressHost = "127.0.0.1",
        ingressPort = 0,
        playerPort = 0,
        hostname = "localhost",
        version = "test",
    )
    private val dependencies = ServerDependencies(
        config,
        HttpClient(),
        CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    init {
        val tablets = listOf(
            PlayerRecord("tablet", "Hallway", screenId = "home", tokenHash = PlayerTokens.hash(TABLET_TOKEN)),
            PlayerRecord("spare", "Spare tablet", screenId = null),
        )

        dependencies.layoutRepository.update { layout -> layout.copy(players = tablets) }
    }

    private fun withRoutes(test: suspend ApplicationTestBuilder.(HttpClient) -> Unit) = testApplication {
        install(WebSockets)
        application { configureSerialization() }

        routing {
            playerRoutes(
                dependencies.playerHub,
                dependencies.playerApkRepository,
                dependencies.enrollmentService,
                CameraStreamService(StreamingHome()),
                dependencies.assistRuns,
            )

            route("/integration") { integrationRoutes(dependencies.screenService, dependencies.playerHub) }
        }

        test(createClient { install(ClientWebSockets) })
    }

    private suspend fun players(client: HttpClient): List<PlayerStatus> {
        val response = client.get("/integration/players")
        assertEquals(HttpStatusCode.OK, response.status)

        return ApiJson.decodeFromString(ListSerializer(PlayerStatus.serializer()), response.bodyAsText())
    }

    @Test
    fun logsAreAcknowledgedAndDeduplicatedAcrossReconnects() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        val id = java.util.UUID.randomUUID().toString()

        val logger = org.slf4j.LoggerFactory.getLogger(
            tech.shaffersoftworks.remotescreens.server.player.PlayerSession::class.java,
        ) as ch.qos.logback.classic.Logger

        val appender = ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)

        val error = AppLogEntry(
            eventId = id,
            timestampMs = 123L,
            level = AppLogLevel.ERROR,
            tag = "Test",
            message = "persisted-$id\nsecond line",
        )

        val warning = error.copy(eventId = "$id-warning", level = AppLogLevel.WARNING, message = "persisted-$id warn")
        val entry = PlayerMessage.AppLog(listOf(error, warning))

        try {
            repeat(2) {
                client.webSocket("/player") {
                    send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))

                    repeat(2) {
                        send(Frame.Text(Protocol.encode(entry)))

                        val ack = kotlinx.coroutines.withTimeout(5.seconds) {
                            var received: ServerMessage? = null

                            while (received !is ServerMessage.AppLogAck) {
                                val frame = incoming.receive() as? Frame.Text ?: continue
                                received = Protocol.decodeServer(frame.readText())
                            }

                            received
                        }

                        assertEquals(ServerMessage.AppLogAck(listOf(error.eventId, warning.eventId)), ack)
                    }
                }
            }

            val logged = appender.list.filter { it.formattedMessage.contains("persisted-$id") }
            assertEquals(2, logged.size)
            assertTrue(logged.all { it.formattedMessage.contains("Tablet tablet") })
            assertTrue(logged.none { it.formattedMessage.contains('\n') })

            assertEquals(
                listOf(ch.qos.logback.classic.Level.ERROR, ch.qos.logback.classic.Level.WARN),
                logged.map { it.level },
            )
        } finally {
            logger.detachAppender(appender)
            appender.stop()
        }
    }

    @Test
    fun everyTabletIsListedEvenWithoutAScreen() = withRoutes { client ->
        val tablets = players(client)

        assertEquals(setOf("tablet", "spare"), tablets.map { it.deviceId }.toSet())
        assertTrue(tablets.none { it.isOnline })
        assertTrue(tablets.all { it.telemetry == null })
    }

    @Test
    fun aConnectedTabletsTelemetryIsServed() = withRoutes { client ->
        val telemetry = DeviceTelemetry(
            hardware = listOf("light"),
            environment = EnvironmentTelemetry(illuminanceLux = 182f),
            thermal = ThermalTelemetry(cpuTemperatureC = 45.7f, isFanOn = true),
            location = LocationTelemetry(latitude = 52.1, longitude = 4.3, fixedAt = 1L),
        )

        client.webSocket("/player") {
            val hello = PlayerMessage.Hello(
                deviceId = "tablet",
                deviceName = "Hallway",
                token = TABLET_TOKEN,
                widthDp = 800,
                heightDp = 480,
                density = 1f,
                appVersion = 1,
            )

            send(Frame.Text(Protocol.encode(hello)))
            send(Frame.Text(Protocol.encode(PlayerMessage.Telemetry(telemetry))))

            var reported = players(client).first { it.deviceId == "tablet" }
            var attempts = 0

            while (reported.telemetry == null && attempts++ < POLL_ATTEMPTS) {
                delay(POLL_DELAY_MS.milliseconds)
                reported = players(client).first { it.deviceId == "tablet" }
            }

            assertTrue(reported.isOnline)
            assertEquals(telemetry, reported.telemetry)
            assertNotNull(reported.telemetryAt)
            assertNull(players(client).first { it.deviceId == "spare" }.telemetry)
        }
    }

    @Test
    fun homeAssistantHearsAConnectAndAKioskChangeButNotABatteryLevel() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        dependencies.playerHub.start()
        val home = dependencies.homeAssistant as DemoHome
        val fired = Channel<HomeAssistantEvent>(Channel.UNLIMITED)

        val listener = CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.UNDISPATCHED) {
            home.events.filter { event -> event.type == PLAYERS_CHANGED_EVENT }.collect { fired.send(it) }
        }

        try {
            client.webSocket("/player") {
                send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }

                val locked = PlayerMessage.DeviceState(awake = true, page = 0, battery = 80, kiosk = "locked")
                send(Frame.Text(Protocol.encode(locked)))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }

                send(Frame.Text(Protocol.encode(locked.copy(battery = 79))))
                assertNull(withTimeoutOrNull(QUIET_PERIOD) { fired.receive() })

                send(Frame.Text(Protocol.encode(locked.copy(kiosk = "off"))))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }
            }
        } finally {
            listener.cancel()
        }
    }

    @Test
    fun homeAssistantHearsMotionAndProximityButNotALightLevel() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        dependencies.playerHub.start()
        val home = dependencies.homeAssistant as DemoHome
        val fired = Channel<HomeAssistantEvent>(Channel.UNLIMITED)

        val listener = CoroutineScope(Dispatchers.Default).launch(start = CoroutineStart.UNDISPATCHED) {
            home.events.filter { event -> event.type == PLAYERS_CHANGED_EVENT }.collect { fired.send(it) }
        }

        fun report(lux: Float, isNear: Boolean, isMoving: Boolean) = PlayerMessage.Telemetry(
            DeviceTelemetry(
                environment = EnvironmentTelemetry(illuminanceLux = lux, isNear = isNear),
                motion = MotionTelemetry(isMoving = isMoving),
            ),
        )

        try {
            client.webSocket("/player") {
                send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }

                send(Frame.Text(Protocol.encode(report(lux = 100f, isNear = false, isMoving = false))))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }

                send(Frame.Text(Protocol.encode(report(lux = 300f, isNear = false, isMoving = false))))
                assertNull(withTimeoutOrNull(QUIET_PERIOD) { fired.receive() })

                send(Frame.Text(Protocol.encode(report(lux = 300f, isNear = true, isMoving = false))))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }

                send(Frame.Text(Protocol.encode(report(lux = 300f, isNear = true, isMoving = true))))
                withTimeout(EVENT_TIMEOUT) { fired.receive() }
            }
        } finally {
            listener.cancel()
        }
    }

    @Test
    fun theIntegrationCanIdentifyAndReloadATablet() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        client.webSocket("/player") {
            send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))
            val first = awaitMessage<ServerMessage.Document>()

            val identified = postTargets(client = client, path = "identify", target = "tablet")
            assertEquals(HttpStatusCode.NoContent, identified.status)
            assertEquals(IDENTIFY_SECONDS, awaitMessage<ServerMessage.Identify>().seconds)

            // The same screen builds the same bytes, which a layout save would not send again; a reload does.
            val reloadedResponse = postTargets(client = client, path = "reload", target = "tablet")
            assertEquals(HttpStatusCode.NoContent, reloadedResponse.status)
            val reloaded = awaitMessage<ServerMessage.Document>()

            assertEquals(Slot.MAIN, reloaded.slot)
            assertEquals(first.data, reloaded.data)
        }
    }

    @Test
    fun theIntegrationPlaysMediaOnATabletWithASpeaker() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        client.webSocket("/player") {
            val hello = hello(deviceId = "tablet", token = TABLET_TOKEN)
                .copy(capabilities = listOf(Protocol.CAPABILITY_MEDIA_PLAYER))

            send(Frame.Text(Protocol.encode(hello)))
            awaitMessage<ServerMessage.Document>()
            assertEquals(TabletMedia(), players(client).first { it.deviceId == "tablet" }.media)

            val announce = """{"action": "announce", "targets": ["tablet"], "url": "$TTS_URL"}"""
            assertEquals(HttpStatusCode.NoContent, postMedia(client = client, body = announce).status)

            assertEquals(
                ServerMessage.Media(action = MediaAction.ANNOUNCE, url = TTS_URL),
                awaitMessage<ServerMessage.Media>(),
            )

            val noUrl = postMedia(client = client, body = """{"action": "play", "targets": ["tablet"]}""")
            assertEquals(HttpStatusCode.BadRequest, noUrl.status)

            val playing = TabletMedia(state = MediaState.PLAYING, title = "Radio", volume = 0.5f)
            send(Frame.Text(Protocol.encode(PlayerMessage.MediaStatus(playing))))
            var reported = players(client).first { it.deviceId == "tablet" }
            var attempts = 0

            while (reported.media != playing && attempts++ < POLL_ATTEMPTS) {
                delay(POLL_DELAY_MS.milliseconds)
                reported = players(client).first { it.deviceId == "tablet" }
            }

            assertEquals(playing, reported.media)
        }
    }

    @Test
    fun onlyATabletThatCanRestartIsOfferedAndSentARestart() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        client.webSocket("/player") {
            val hello = hello(deviceId = "tablet", token = TABLET_TOKEN)
                .copy(capabilities = listOf(Protocol.CAPABILITY_RESTART))

            send(Frame.Text(Protocol.encode(hello)))
            awaitMessage<ServerMessage.Document>()
            assertTrue(players(client).first { it.deviceId == "tablet" }.canRestart)

            val restarted = postTargets(client = client, path = "restart", target = "tablet")
            assertEquals(HttpStatusCode.NoContent, restarted.status)
            assertEquals(ServerMessage.Restart, awaitMessage<ServerMessage.Restart>())
        }
    }

    @Test
    fun anOlderTabletCannotRestart() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        client.webSocket("/player") {
            send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))
            awaitMessage<ServerMessage.Document>()

            assertFalse(players(client).first { it.deviceId == "tablet" }.canRestart)
        }
    }

    @Test
    fun aTabletWithoutASpeakerHasNoMediaPlayer() = withRoutes { client ->
        dependencies.layoutRepository.update { layout ->
            layout.copy(screens = listOf(tech.shaffersoftworks.remotescreens.shared.Screen("home", "Home")))
        }

        client.webSocket("/player") {
            send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))
            awaitMessage<ServerMessage.Document>()

            assertNull(players(client).first { it.deviceId == "tablet" }.media)
        }
    }

    @Test
    fun invalidCredentialsDoNotEraseAPairedTablet() = withRoutes { client ->
        client.webSocket("/player") {
            send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = "wrong"))))
        }

        val record = dependencies.layoutRepository.layout.value.players.first { it.deviceId == "tablet" }
        assertEquals("home", record.screenId)
        assertEquals(PlayerTokens.hash(TABLET_TOKEN), record.tokenHash)
        assertTrue(players(client).none { it.deviceId == "tablet" && it.isOnline })
    }

    @Test
    fun invalidCredentialsDoNotDisplaceAnActiveSession() = withRoutes { client ->
        client.webSocket("/player") {
            send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = TABLET_TOKEN))))
            incoming.receive()
            var reported = players(client).first { it.deviceId == "tablet" }
            var attempts = 0

            while (!reported.isOnline && attempts++ < POLL_ATTEMPTS) {
                delay(POLL_DELAY_MS.milliseconds)
                reported = players(client).first { it.deviceId == "tablet" }
            }

            assertTrue(reported.isOnline)

            client.webSocket("/player") {
                send(Frame.Text(Protocol.encode(hello(deviceId = "tablet", token = "wrong"))))
            }

            assertTrue(players(client).first { it.deviceId == "tablet" }.isOnline)
            send(Frame.Text(Protocol.encode(PlayerMessage.Ping)))
            val pong = incoming.receive() as Frame.Text
            assertEquals(ServerMessage.Pong, Protocol.decodeServer(pong.readText()))
        }
    }

    @Test
    fun anUnpairedClientCannotCreateCalendarEvents() = withRoutes { client ->
        val home = dependencies.homeAssistant as DemoHome
        val callsBefore = home.calls.size

        client.webSocket("/player") {
            send(Frame.Text(Protocol.encode(hello(deviceId = "intruder", token = null))))
            incoming.receive()

            send(
                Frame.Text(
                    Protocol.encode(
                        PlayerMessage.CalendarCreate(
                            tileId = "cal",
                            entityId = "calendar.family",
                            summary = "Pwned",
                            startDate = "2026-07-15",
                            endDate = "2026-07-15",
                        ),
                    ),
                ),
            )

            delay(POLL_DELAY_MS.milliseconds)
        }

        assertTrue(home.calls.drop(callsBefore).none { it.first == "calendar" })
    }

    private suspend fun postTargets(client: HttpClient, path: String, target: String): HttpResponse =
        client.post("/integration/$path") {
            contentType(ContentType.Application.Json)
            setBody("""{"targets": ["$target"]}""")
        }

    private suspend fun postMedia(client: HttpClient, body: String): HttpResponse =
        client.post("/integration/media") {
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    /** Skips other messages until one of type [T] arrives. */
    private suspend inline fun <reified T : ServerMessage> DefaultClientWebSocketSession.awaitMessage(): T =
        withTimeout(EVENT_TIMEOUT) {
            var received: ServerMessage? = null

            while (received !is T) {
                val frame = incoming.receive() as? Frame.Text ?: continue
                received = Protocol.decodeServer(frame.readText())
            }

            received
        }

    private fun hello(deviceId: String, token: String?): PlayerMessage.Hello = PlayerMessage.Hello(
        deviceId = deviceId,
        deviceName = deviceId,
        token = token,
        widthDp = 800,
        heightDp = 480,
        density = 1f,
        appVersion = 1,
    )
}
