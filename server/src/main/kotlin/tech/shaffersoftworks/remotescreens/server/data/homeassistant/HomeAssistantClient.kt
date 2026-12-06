package tech.shaffersoftworks.remotescreens.server.data.homeassistant

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.player.FollowedEvent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

private const val WEBSOCKET_PING_INTERVAL_MS = 30_000L
private const val REQUEST_TIMEOUT_MS = 20_000L
private const val COMMAND_TIMEOUT_MS = 30_000L
private const val INITIAL_BACKOFF_MS = 1_000L
private const val MAX_BACKOFF_MS = 30_000L
private const val EVENT_BUFFER_CAPACITY = 64
private const val REMOTE_SCREENS_DOMAIN = "remote_screens"
private const val COMPONENT_LOADED_EVENT = "component_loaded"
private const val STATE_CHANGED_EVENT = "state_changed"
private const val AUTH = "auth"

/**
 * Home Assistant over its WebSocket API, reconnecting with backoff. States are kept from `state_changed`.
 *
 * Connecting: [start] opens the WebSocket at [webSocketUrl], waits for `auth_required`, sends [accessToken], and
 * gives up on that attempt unless the answer is `auth_ok`. It then loads the config and every state, and subscribes
 * to `component_loaded`, `state_changed` and each [FollowedEvent] type. [isConnected] turns true only after that.
 *
 * Retry: a failed authentication, Home Assistant not answering while the connection is set up, or a dropped socket
 * ends the attempt. [isConnected] turns false, every command still waiting fails with "disconnected", and the next
 * attempt starts after a backoff that doubles from 1 second to at most 30 seconds. A connection that ends normally
 * resets the backoff. Only cancelling [scope] stops it. A command sent with [send] waits at most 30 seconds for its
 * answer; that timeout fails only the command.
 *
 * Subscriptions belong to one socket, so they are not carried over: each new connection subscribes again and
 * reloads every state. [states] keeps the last known states while disconnected, and they are replaced in full on
 * reconnect, except the renderings of the templates still followed, which stay until each renders again. REST calls
 * ([fetch], [stream]) use the same token over plain HTTP and do not need the socket.
 *
 * Templates: [followTemplates] keeps one `render_template` subscription per template on the socket, started and
 * ended as the set changes and started again on each new connection. Their events carry no event type, so they are
 * told apart by command id and go to [states] as [templateState]s, not to [events].
 */
class HomeAssistantClient(
    private val webSocketUrl: String,
    private val restBaseUrl: String,
    private val accessToken: String,
    private val scope: CoroutineScope,
) : HomeAssistant {
    private val logger = LoggerFactory.getLogger(HomeAssistantClient::class.java)
    private val httpClient = HttpClient(CIO) {
        install(WebSockets) { pingIntervalMillis = WEBSOCKET_PING_INTERVAL_MS }
        engine { requestTimeout = REQUEST_TIMEOUT_MS }
    }

    private val _isConnected = MutableStateFlow(false)
    private val _states = MutableStateFlow<Map<String, EntityState>>(emptyMap())
    private val _events = MutableSharedFlow<HomeAssistantEvent>(
        extraBufferCapacity = EVENT_BUFFER_CAPACITY,
    )
    private val _config = MutableStateFlow(HomeAssistantConfig())
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    override val states: StateFlow<Map<String, EntityState>> = _states.asStateFlow()
    override val events: SharedFlow<HomeAssistantEvent> = _events.asSharedFlow()
    override val config: StateFlow<HomeAssistantConfig> = _config.asStateFlow()

    private val nextCommandId = AtomicInteger(1)
    private val pendingCommands = ConcurrentHashMap<Int, CompletableDeferred<HaInbound.Result>>()
    private val sendMutex = Mutex()

    @Volatile
    private var session: DefaultClientWebSocketSession? = null

    private val followedTemplates = MutableStateFlow<Set<String>>(emptySet())

    /** The template each `render_template` subscription on this socket renders, by subscription (command) id. */
    private val templateSubscriptions = ConcurrentHashMap<Int, String>()

    /** Connects in [scope], and reconnects with backoff whenever the connection ends. Call once. */
    // Any failure must end in a reconnect rather than ending the loop; only cancelling the scope stops it.
    @Suppress("TooGenericExceptionCaught")
    fun start() {
        scope.launch {
            var backoffMs = INITIAL_BACKOFF_MS

            while (isActive) {
                try {
                    connectAndListen()
                    backoffMs = INITIAL_BACKOFF_MS
                } catch (timeout: TimeoutCancellationException) {
                    logger.warn("Home Assistant did not answer: {}", timeout.message)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (e: Exception) {
                    logger.warn("Home Assistant connection lost: {}", e.message)
                }

                _isConnected.value = false
                session = null

                pendingCommands.values.forEach {
                    it.completeExceptionally(IllegalStateException("disconnected"))
                }

                pendingCommands.clear()
                templateSubscriptions.clear()
                delay(backoffMs.milliseconds)
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    /**
     * One connection: authenticates, loads the initial state, then reads messages until the socket closes.
     * Throws when the greeting or the authentication answer is not the expected one.
     */
    private suspend fun connectAndListen() {
        httpClient.webSocket(urlString = webSocketUrl) {
            check(readInbound() is HaInbound.AuthRequired) { "unexpected greeting" }

            send(Frame.Text(outbound(type = AUTH, payload = encodePayload(HaAuth.serializer(), HaAuth(accessToken)))))
            val answer = readInbound()

            check(
                answer is HaInbound.AuthOk,
            ) { "authentication failed: ${(answer as? HaInbound.AuthInvalid)?.message}" }

            session = this
            logger.info("Connected to Home Assistant {}", answer.haVersion)

            val reader = launch {
                for (frame in incoming) {
                    if (frame is Frame.Text) decodeInbound(frame.readText())?.let(::handleMessage)
                }
            }

            loadInitialState()
            _isConnected.value = true
            val templates = launch { followedTemplates.collect { wanted -> syncTemplates(wanted) } }
            reader.join()
            templates.cancel()
        }
    }

    /**
     * Config, every state, then the events we follow. `component_loaded` is subscribed first so the integration
     * loading during this step is not missed.
     */
    private suspend fun loadInitialState() {
        send(SubscribeEvents(COMPONENT_LOADED_EVENT))
        _config.value = send(GetConfig).toConfig(REMOTE_SCREENS_DOMAIN)
        val followed = followedTemplates.value.mapTo(HashSet(), ::templateEntityId)
        val renderings = _states.value.filterKeys { it in followed }
        _states.value = send(GetStates).map(EntityStateDto::toEntityState).associateBy { it.entityId } + renderings
        send(SubscribeEvents(STATE_CHANGED_EVENT))

        for (eventType in FollowedEvent.TYPES) send(SubscribeEvents(eventType))
    }

    /** Completes the command a `result` answers, or applies an event. Other messages are ignored. */
    private fun handleMessage(message: HaInbound) {
        when (message) {
            is HaInbound.Result -> pendingCommands.remove(message.id)?.complete(message)
            is HaInbound.Event -> {
                val template = message.id?.let(templateSubscriptions::get)

                if (template != null) applyTemplate(template, message.event) else handleEvent(message.event)
            }
            else -> Unit
        }
    }

    /**
     * Applies `state_changed` to [states] (a null new state removes the entity) and notes when the Remote Screens
     * integration loads. Every event, followed or not, is then passed on in [events]; a full buffer drops it.
     */
    private fun handleEvent(event: HaEventEnvelope) {
        when (event.eventType) {
            STATE_CHANGED_EVENT -> readEventData(StateChangedData.serializer(), event)?.let { change ->
                val newState = change.newState?.toEntityState()

                _states.update { states ->
                    if (newState == null) states - change.entityId else states + (change.entityId to newState)
                }
            }
            COMPONENT_LOADED_EVENT -> if (readEventData(ComponentLoadedData.serializer(), event)?.component ==
                REMOTE_SCREENS_DOMAIN
            ) {
                _config.update { homeAssistantConfig -> homeAssistantConfig.copy(isIntegrationLoaded = true) }
            }
        }

        _events.tryEmit(HomeAssistantEvent(event.eventType, event.data))
    }

    /** The event's `data` as [T], or null (logged at debug) when it does not decode. */
    private fun <T> readEventData(serializer: KSerializer<T>, event: HaEventEnvelope): T? =
        runCatching { HA_JSON.decodeFromJsonElement(serializer, event.data) }
            .onFailure { logger.debug("Unreadable {} event: {}", event.eventType, it.message) }
            .getOrNull()

    override suspend fun <R> send(request: HaRequest<R>): R =
        send(request = request, id = nextCommandId.getAndIncrement())

    /** [request] under command [id], which a subscription's events will carry. */
    private suspend fun <R> send(request: HaRequest<R>, id: Int): R {
        val activeSession = checkNotNull(session) { "not connected to Home Assistant" }
        val response = CompletableDeferred<HaInbound.Result>()
        pendingCommands[id] = response

        sendMutex.withLock { activeSession.send(
            Frame.Text(outbound(type = request.type, payload = request.payload(), id = id))
        ) }

        val result = withTimeout(COMMAND_TIMEOUT_MS.milliseconds) { response.await() }

        if (!result.success) {
            val error = result.error ?: HaError()
            throw HomeAssistantException(code = error.code, message = error.message)
        }

        return HA_JSON.decodeFromJsonElement(request.resultSerializer, result.result ?: JsonNull)
    }

    override fun followTemplates(templates: Set<String>) {
        followedTemplates.value = templates
    }

    /** Subscribes the [wanted] templates not yet rendering on this socket and ends the ones no longer wanted. */
    private suspend fun syncTemplates(wanted: Set<String>) {
        for ((subscription, template) in templateSubscriptions.toMap()) {
            if (template in wanted) continue

            templateSubscriptions.remove(subscription)
            _states.update { states -> states - templateEntityId(template) }
            runCatching { send(UnsubscribeEvents(subscription)) }
        }

        val rendering = templateSubscriptions.values.toSet()

        for (template in wanted - rendering) {
            val id = nextCommandId.getAndIncrement()
            templateSubscriptions[id] = template

            runCatching { send(request = RenderTemplate(template = template, reportErrors = true), id = id) }
                .onFailure { error ->
                    templateSubscriptions.remove(id)
                    logger.warn("Home Assistant refused template {}: {}", template, error.message)
                }
        }
    }

    /** Keeps a rendering of [template] in [states]. A failed rendering is logged and keeps the last text. */
    private fun applyTemplate(template: String, event: HaEventEnvelope) {
        if (event.error != null) {
            logger.warn("Template {} failed: {}", template, event.error)

            return
        }

        val rendered = templateState(template = template, text = templateText(event.result))
        _states.update { states -> states + (rendered.entityId to rendered) }
    }

    override suspend fun callService(
        service: ServiceRef,
        target: List<EntityId>,
        data: ServiceData,
        returnResponse: Boolean,
    ): JsonElement? {
        val entityIds = target.ifEmpty { data.entityIds }

        return send(
            CallService(
                domain = service.domain.value,
                service = service.service,
                serviceData = data.withoutTarget().fields,
                target = entityIds.takeIf { it.isNotEmpty() }?.let { ids -> ServiceTarget(ids.map { it.value }) },
                returnResponse = returnResponse.takeIf { it },
            ),
        )
    }

    override suspend fun fetch(path: String): ByteArray? {
        val response = httpClient.get(
            restBaseUrl.removeSuffix("/api") + path,
        ) { bearerAuth(accessToken) }

        return if (response.status.isSuccess()) response.readRawBytes() else null
    }

    override suspend fun stream(
        path: String,
        onBody: suspend (contentType: String?, body: ByteReadChannel) -> Unit,
    ): Int = httpClient.prepareGet(
        restBaseUrl.removeSuffix("/api") + path,
    ) { bearerAuth(accessToken) }
        .execute { response ->
            if (response.status.isSuccess()) {
                onBody(
                    response.headers[HttpHeaders.ContentType],
                    response.bodyAsChannel(),
                )
            }

            response.status.value
        }

    private suspend fun DefaultClientWebSocketSession.readInbound(): HaInbound? =
        decodeInbound((incoming.receive() as Frame.Text).readText())

    /** Null for a message type this client does not know. */
    private fun decodeInbound(text: String): HaInbound? =
        runCatching { HA_JSON.decodeFromString(HaInbound.serializer(), text) }
            .onFailure { logger.debug("Unread Home Assistant message: {}", it.message) }
            .getOrNull()

    private fun outbound(type: String, payload: JsonObject, id: Int? = null): String {
        val header = buildMap {
            id?.let { put("id", JsonPrimitive(it)) }
            put("type", JsonPrimitive(type))
        }

        return JsonObject(payload + header).toString()
    }
}
