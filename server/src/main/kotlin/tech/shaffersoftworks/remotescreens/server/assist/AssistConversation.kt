package tech.shaffersoftworks.remotescreens.server.assist

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withTimeoutOrNull
import tech.shaffersoftworks.remotescreens.shared.AssistPhases
import tech.shaffersoftworks.remotescreens.shared.AssistWakeWords
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.seconds

private val READY_TIMEOUT = 20.seconds
private const val RUN_FAILED = "Assist failed"

/** The tablet side of one Assist socket. Audio is PCM until [stopAudio]; speech bytes are the reply. */
interface AssistPlayerLink {
    /** Shows `hearing`, `thinking` or `speaking` on the tablet. */
    suspend fun phase(phase: String)
    /** What speech-to-text heard. */
    suspend fun transcript(text: String)
    /** The reply's text, and whether Home Assistant wants a follow-up. */
    suspend fun reply(text: String, followUp: Boolean)
    /** The spoken reply's bytes (empty when it could not be fetched). */
    suspend fun speech(mimeType: String, audio: ByteArray)
    /** The conversation is over; the tablet goes back to its own wake word. */
    suspend fun ended()
    /** The pipeline reported an error, shown on the tablet. */
    suspend fun failed(message: String)
    /** The tablet's PCM for this turn; a new channel after [stopAudio] closed the last one. */
    fun openAudio(): ReceiveChannel<ByteArray>
    /** Closes this turn's audio once speech has ended; later PCM from the tablet is dropped. */
    fun stopAudio()

    /** Suspends until the tablet has finished playing the reply and is ready for a follow-up. */
    suspend fun awaitReady(): Boolean
}

/**
 * One command, then a follow-up each time the reply asks for one. A follow-up starts again at speech-to-text with the
 * same conversation, after the tablet says it is ready (within 20 seconds, or the conversation ends). After the socket
 * ends, the tablet listens locally. This does not start a wake-word run.
 */
class AssistConversation(
    private val session: AssistPipelineSession,
    private val fetchSpeech: suspend (String) -> ByteArray?,
) {
    private val logger = LoggerFactory.getLogger(AssistConversation::class.java)

    /**
     * Runs the turns and sends `Ended` after the last. Only the first run carries the wake word phrase. A turn whose
     * pipeline failed is never followed up. A run that throws (failed authentication, a dropped Home Assistant
     * socket) is sent to the tablet as `Failed`, then `Ended`; cancellation still propagates.
     */
    suspend fun talk(link: AssistPlayerLink, pipelineId: String?, wakeWordId: String) {
        val turn = TurnState()
        var isFirst = true
        var isContinuing = true

        while (isContinuing) {
            if (isFirst || awaitReady(link)) {
                isContinuing = speak(
                    link = link,
                    pipelineId = pipelineId,
                    wakeWordId = wakeWordId,
                    isFirst = isFirst,
                    turn = turn,
                )

                isFirst = false
            } else {
                isContinuing = false
            }
        }

        link.ended()
    }

    private suspend fun speak(
        link: AssistPlayerLink,
        pipelineId: String?,
        wakeWordId: String,
        isFirst: Boolean,
        turn: TurnState,
    ): Boolean {
        val phrase = if (isFirst) AssistWakeWords.phrase(wakeWordId) else null
        turn.isFollowUp = false
        turn.hasFailed = false
        link.phase(AssistPhases.HEARING)

        try {
            session.execute(
                pipelineId = pipelineId,
                conversationId = turn.conversationId,
                wakeWordPhrase = phrase,
                audio = link.openAudio(),
            ) { notice ->
                turn.apply(notice = notice, link = link, fetchSpeech = fetchSpeech)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
            // Failed authentication, a dropped Home Assistant socket, or any other run error: tell the tablet,
            // then [talk] sends Ended, so the turn closes the way the player expects.
            logger.warn("Assist run failed: {}", error.message)
            turn.hasFailed = true
            link.failed(error.message ?: RUN_FAILED)
        }

        return turn.isFollowUp && !turn.hasFailed
    }

    private suspend fun awaitReady(link: AssistPlayerLink): Boolean =
        withTimeoutOrNull(READY_TIMEOUT) { link.awaitReady() } == true
}

private class TurnState {
    var conversationId: String? = null
    var isFollowUp: Boolean = false
    var hasFailed: Boolean = false

    /** Passes [notice] on to the tablet, and remembers the conversation id, follow-up and failure. */
    suspend fun apply(
        notice: PipelineNotice,
        link: AssistPlayerLink,
        fetchSpeech: suspend (String) -> ByteArray?,
    ) {
        when (notice) {
            is PipelineNotice.Handler, PipelineNotice.Ignored, PipelineNotice.Finished -> Unit
            PipelineNotice.Hearing -> link.phase(AssistPhases.HEARING)
            PipelineNotice.StopAudio -> {
                link.stopAudio()
                link.phase(AssistPhases.THINKING)
            }
            is PipelineNotice.Transcript -> link.transcript(notice.text)
            is PipelineNotice.Reply -> rememberReply(notice = notice, link = link)
            is PipelineNotice.Speech -> playSpeech(notice = notice, link = link, fetchSpeech = fetchSpeech)
            is PipelineNotice.Failed -> {
                hasFailed = true
                link.failed(notice.message)
            }
        }
    }

    private suspend fun rememberReply(notice: PipelineNotice.Reply, link: AssistPlayerLink) {
        conversationId = notice.conversationId ?: conversationId
        isFollowUp = notice.followUp
        link.reply(text = notice.text, followUp = notice.followUp)
    }

    private suspend fun playSpeech(
        notice: PipelineNotice.Speech,
        link: AssistPlayerLink,
        fetchSpeech: suspend (String) -> ByteArray?,
    ) {
        link.phase(AssistPhases.SPEAKING)
        val bytes = fetchedSpeech(path = notice.path, fetchSpeech = fetchSpeech)
        link.speech(mimeType = notice.mimeType, audio = bytes)
    }

    private suspend fun fetchedSpeech(path: String, fetchSpeech: suspend (String) -> ByteArray?): ByteArray {
        val audio = if (path.isEmpty()) null else fetchSpeech(path)

        return audio ?: ByteArray(0)
    }
}
