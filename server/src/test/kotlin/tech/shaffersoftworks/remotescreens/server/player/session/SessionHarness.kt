package tech.shaffersoftworks.remotescreens.server.player.session

import io.ktor.client.HttpClient
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.data.pictures.BackgroundStore
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureRepository
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.screensaver.ScreensaverPhotos
import tech.shaffersoftworks.remotescreens.server.di.ServerFeatures
import tech.shaffersoftworks.remotescreens.server.i18n.LanguageRepository
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub
import tech.shaffersoftworks.remotescreens.server.player.PlayerSession
import tech.shaffersoftworks.remotescreens.server.player.PlayerSessionContext
import tech.shaffersoftworks.remotescreens.server.player.PlayerTokens
import tech.shaffersoftworks.remotescreens.server.player.ScreenClock
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.service.CameraStreamService
import tech.shaffersoftworks.remotescreens.server.service.ScreenService
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TlsEndpoint
import java.nio.file.Files
import kotlin.coroutines.CoroutineContext

/**
 * A tablet's WebSocket with no network: [receive] queues what the tablet sends, and [sent] is every message the
 * add-on has written to it so far, in order.
 */
class FakePlayerSocket : WebSocketSession {
    private val inbox = Channel<Frame>(Channel.UNLIMITED)
    private val outbox = Channel<Frame>(Channel.UNLIMITED)
    private val received = mutableListOf<ServerMessage>()

    override val coroutineContext: CoroutineContext = Job()
    override var masking: Boolean = false
    override var maxFrameSize: Long = Long.MAX_VALUE
    override val incoming = inbox
    override val outgoing = outbox
    override val extensions: List<WebSocketExtension<*>> = emptyList()

    override suspend fun flush() = Unit

    @Deprecated("Use cancel() instead.", ReplaceWith("cancel()", "kotlinx.coroutines.cancel"))
    override fun terminate() = Unit

    /** Queues [message] as if the tablet had sent it. */
    fun receive(message: PlayerMessage) {
        inbox.trySend(Frame.Text(Protocol.encode(message)))
    }

    /** The tablet hangs up: [PlayerHub.serve] sees the end of its messages. */
    fun hangUp() {
        inbox.close()
    }

    /** Every message sent to the tablet so far, oldest first. */
    fun sent(): List<ServerMessage> {
        while (true) {
            val frame = outbox.tryReceive().getOrNull() ?: break
            (frame as? Frame.Text)?.let { text -> Protocol.decodeServer(text.readText())?.let(received::add) }
        }

        return received.toList()
    }

    /** Forgets what was sent so far, so a test can look at what one step sends. */
    fun clearSent() {
        sent()
        received.clear()
    }
}

/**
 * One [PlayerSession] wired to the demo home and real services, talking to a [FakePlayerSocket]. A test drives
 * it like the hub does and reads [socket]'s sent messages.
 */
class SessionHarness(
    val screen: Screen = SCREEN,
    isPaired: Boolean = true,
    capabilities: List<String> = ALL_CAPABILITIES,
    /** The Home Assistant the services talk to: the demo home, or a test's wrapper around it. */
    wrapHome: (DemoHome) -> HomeAssistant = { it },
) {
    val homeAssistant = DemoHome()
    private val home = wrapHome(homeAssistant)
    val socket = FakePlayerSocket()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dataDir = Files.createTempDirectory("session").toFile()
    private val httpClient = HttpClient()
    val layoutRepository = LayoutRepository(dataDir)

    val hello = PlayerMessage.Hello(
        deviceId = DEVICE_ID,
        deviceName = "Hallway",
        token = TOKEN,
        widthDp = 1280,
        heightDp = 800,
        density = 1.5f,
        appVersion = 1,
        capabilities = capabilities,
    )

    val context: PlayerSessionContext

    init {
        layoutRepository.update { layout ->
            layout.copy(
                screens = listOf(screen),
                players = if (isPaired) {
                    listOf(
                        PlayerRecord(
                            deviceId = DEVICE_ID,
                            name = "Hallway",
                            screenId = screen.id,
                            tokenHash = PlayerTokens.hash(TOKEN),
                        ),
                    )
                } else {
                    emptyList()
                },
            )
        }

        val languageRepository = LanguageRepository(home, layoutRepository)
        val renderDataRepository = RenderDataRepository(home)

        context = PlayerSessionContext(
            serverVersion = "test",
            serverId = SERVER_ID,
            tls = TLS,
            homeAssistant = home,
            layoutRepository = layoutRepository,
            screenService = ScreenService(layoutRepository, BackgroundStore(dataDir)),
            renderDataRepository = renderDataRepository,
            pictureRepository = PictureRepository(homeAssistant = home, httpClient = httpClient),
            cameraStreamService = CameraStreamService(home),
            languageRepository = languageRepository,
            playerApkRepository = PlayerApkRepository(null),
            actionRouter = ActionRouter(
                homeAssistant = home,
                i18n = { languageRepository.current() },
                features = ServerFeatures.actions(
                    homeAssistant = home,
                    renderData = renderDataRepository,
                    i18n = { languageRepository.current() },
                ),
            ),
            screenClock = ScreenClock(home, languageRepository),
            scope = scope,
            screensaverPhotos = ScreensaverPhotos(homeAssistant = home, httpClient = httpClient),
        )
    }

    /** A session for [hello], built the way [PlayerHub.serve] builds one. */
    val session by lazy {
        PlayerSession(socket = socket, hello = hello, context = context, newPairingCode = { PAIRING_CODE })
    }

    /** What the tablet can do, as the session read it. */
    val playerCapabilities: PlayerCapabilities get() = session.capabilities

    /** The messages of type [T] sent so far. */
    inline fun <reified T : ServerMessage> sent(): List<T> = socket.sent().filterIsInstance<T>()

    fun close() {
        session.stop()
        scope.cancel()
        httpClient.close()
        dataDir.deleteRecursively()
    }

    companion object {
        const val DEVICE_ID = "hall"
        const val TOKEN = "token"
        const val PAIRING_CODE = "123456"
        const val SERVER_ID = "addon-under-test"
        const val LIGHT = "light.living_room"
        const val SENSOR = "sensor.kitchen_temperature"

        val TLS = TlsEndpoint(publicKeyPin = "cGlu", shortFingerprint = "A1B2C3")

        val ALL_CAPABILITIES = listOf(
            Protocol.CAPABILITY_TLS,
            Protocol.CAPABILITY_NOTIFICATIONS,
            Protocol.CAPABILITY_VIDEO,
            Protocol.CAPABILITY_MAP,
        )

        /** One page: a light to tap and a sensor whose value is a var. */
        val SCREEN = Screen(
            id = "home",
            name = "Home",
            pages = listOf(
                Page(
                    id = "main",
                    title = "Main",
                    tiles = listOf(
                        Tile(id = "lamp", entityId = LIGHT, col = 0, row = 0),
                        Tile(id = "temp", entityId = SENSOR, col = 1, row = 0),
                    ),
                ),
            ),
        )
    }
}
