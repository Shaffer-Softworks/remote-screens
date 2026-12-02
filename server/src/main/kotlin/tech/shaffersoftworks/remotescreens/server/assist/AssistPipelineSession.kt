package tech.shaffersoftworks.remotescreens.server.assist

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private const val AUTH = "auth"
private const val PIPELINE_RUN = "assist_pipeline/run"
private const val COMMAND_ID = 1

/** Why a run ended when Home Assistant closed its socket. */
internal const val ASSIST_SOCKET_CLOSED = "Home Assistant closed the Assist connection"

/** One Home Assistant websocket used only for an Assist run, so binary audio stays off the state socket. */
interface AssistHaSocket {
    /** Sends a JSON command. */
    suspend fun sendText(text: String)

    /** Sends a binary frame: the handler id byte, then PCM. */
    suspend fun sendBinary(bytes: ByteArray)

    /** The next text message; fails with [ASSIST_SOCKET_CLOSED] when the socket closes. */
    suspend fun receiveText(): String
}

/**
 * Opens a websocket, authenticates, and runs speech-to-text through to the spoken reply.
 *
 * Audio that arrives before `run-start` names the handler is held and sent once it does; the end of the audio
 * channel sends the empty frame that ends the utterance. The run returns on `run-end` or an error notice, which
 * stops sending audio. A broken greeting or failed authentication throws.
 */
class AssistPipelineSession(
    private val accessToken: String,
    private val open: suspend (suspend AssistHaSocket.() -> Unit) -> Unit,
) {
    /**
     * One run of [pipelineId] (Home Assistant's preferred one when null), from speech-to-text to text-to-speech at 16
     * kHz, continuing [conversationId] when given. [wakeWordPhrase] tells Home Assistant which phrase was heard.
     * Every notice goes to [onNotice], including the last.
     */
    suspend fun execute(
        pipelineId: String?,
        conversationId: String?,
        wakeWordPhrase: String?,
        audio: ReceiveChannel<ByteArray>,
        onNotice: suspend (PipelineNotice) -> Unit,
    ) {
        open {
            check(receiveText().contains("auth_required")) { "unexpected Assist greeting" }
            sendText(authMessage())
            check(receiveText().contains("auth_ok")) { "Assist authentication failed" }
            sendText(runMessage(pipelineId, conversationId, wakeWordPhrase))
            readRun(audio, onNotice)
        }
    }

    private suspend fun AssistHaSocket.readRun(
        audio: ReceiveChannel<ByteArray>,
        onNotice: suspend (PipelineNotice) -> Unit,
    ) {
        coroutineScope {
            // The pump and the read loop below can run on different threads; the lock keeps the handler id, the
            // held chunks and the end flag consistent, so no chunk is held after the flush or sent out of order.
            val lock = Mutex()
            var handlerId: Int? = null
            val pending = ArrayDeque<ByteArray>()
            var audioEnded = false

            val pump = launch {
                for (chunk in audio) {
                    lock.withLock {
                        val id = handlerId

                        if (id == null) pending.addLast(chunk) else sendPcm(id, chunk)
                    }
                }

                lock.withLock {
                    audioEnded = true
                    handlerId?.let { id -> sendEnd(id) }
                }
            }

            while (true) {
                when (val notice = parsePipelineMessage(receiveText())) {
                    is PipelineNotice.Handler -> lock.withLock {
                        handlerId = notice.id
                        pending.forEach { chunk -> sendPcm(notice.id, chunk) }
                        pending.clear()

                        if (audioEnded) sendEnd(notice.id)
                    }
                    is PipelineNotice.Finished -> {
                        onNotice(notice)
                        pump.cancel()

                        return@coroutineScope
                    }
                    is PipelineNotice.Failed -> {
                        onNotice(notice)
                        pump.cancel()

                        return@coroutineScope
                    }
                    else -> onNotice(notice)
                }
            }
        }
    }

    private suspend fun AssistHaSocket.sendPcm(handlerId: Int, pcm: ByteArray) {
        val frame = ByteArray(1 + pcm.size)
        frame[0] = handlerId.toByte()
        pcm.copyInto(frame, destinationOffset = 1)
        sendBinary(frame)
    }

    private suspend fun AssistHaSocket.sendEnd(handlerId: Int) {
        sendBinary(byteArrayOf(handlerId.toByte()))
    }

    private fun authMessage(): String = buildJsonObject {
        put("type", AUTH)
        put("access_token", accessToken)
    }.toString()

    private fun runMessage(pipelineId: String?, conversationId: String?, wakeWordPhrase: String?): String {
        val input = buildJsonObject {
            put("sample_rate", ASSIST_SAMPLE_RATE)
            wakeWordPhrase?.let { put("wake_word_phrase", it) }
        }

        val payload = buildJsonObject {
            put("id", COMMAND_ID)
            put("type", PIPELINE_RUN)
            put("start_stage", ASSIST_START_STAGE)
            put("end_stage", ASSIST_END_STAGE)
            put("input", input)
            pipelineId?.let { put("pipeline", it) }
            conversationId?.let { put("conversation_id", it) }
        }

        return payload.toString()
    }
}

/** The real Home Assistant socket. Each run gets its own connection and closes it when the run returns. */
class KtorAssistSockets(
    private val webSocketUrl: String,
    private val accessToken: String,
) {
    private val httpClient = HttpClient(CIO) { install(WebSockets) }

    /** A session whose socket opens when it runs and closes when the run returns or fails. */
    fun session(): AssistPipelineSession = AssistPipelineSession(accessToken) { block ->
        httpClient.webSocket(urlString = webSocketUrl) {
            val socket = object : AssistHaSocket {
                override suspend fun sendText(text: String) = send(Frame.Text(text))
                override suspend fun sendBinary(bytes: ByteArray) = send(Frame.Binary(fin = true, bytes))
                override suspend fun receiveText(): String = incoming.receiveText()
            }

            socket.block()
        }
    }
}

/**
 * The next text frame's content. Binary, ping and pong frames are skipped, since a pipeline run sends only JSON.
 * A Close frame, or the socket ending, fails with a clear message so the run ends as closed.
 */
internal suspend fun ReceiveChannel<Frame>.receiveText(): String {
    while (true) {
        val frame = receiveCatching().getOrNull() ?: error(ASSIST_SOCKET_CLOSED)

        when (frame) {
            is Frame.Text -> return frame.readText()
            is Frame.Close -> error(ASSIST_SOCKET_CLOSED)
            else -> Unit
        }
    }
}
