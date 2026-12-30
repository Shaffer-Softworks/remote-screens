package tech.shaffersoftworks.remotescreens.server.esp32

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private val FIRST_RESTART_DELAY = 1.seconds
private val LONGEST_RESTART_DELAY = 60.seconds

/** A bridge that ran this long was fine, so the next restart is a quick one again. */
private val STEADY_AFTER = 60.seconds
private const val PENDING_COMMANDS = 8
private const val FRAME_LOG = "frame "

/** What the bridge says that the add-on has to act on. */
sealed interface Esp32BridgeEvent {
    data class State(val state: Esp32PanelState, val waitSeconds: Int) : Esp32BridgeEvent

    /** The board connected. This is its own size in pixels, whichever way the page is turned. */
    data class Size(val width: Int, val height: Int) : Esp32BridgeEvent

    /** Both sides agreed on a key. */
    class Key(val key: String) : Esp32BridgeEvent

    /** The add-on gave the bridge a token as a player, or took it back when [token] is empty. */
    class Token(val token: String, val serverId: String) : Esp32BridgeEvent

    data class Calibration(val state: Esp32CalibrationState) : Esp32BridgeEvent

    /** A calibration went well. The bridge wants [correction] back when it starts again. */
    data class Correction(val correction: String) : Esp32BridgeEvent
}

/** Starts the bridge program, or something that behaves like it in a test. */
fun interface Esp32BridgeLauncher {
    fun launch(): Process
}

/**
 * The real program at [executable], which draws with [font]. It gets none of the add-on's environment, as that holds
 * the Supervisor's token.
 */
fun esp32BridgeLauncher(executable: File, font: File): Esp32BridgeLauncher = Esp32BridgeLauncher {
    ProcessBuilder(executable.absolutePath, font.absolutePath)
        .redirectErrorStream(true)
        .apply { environment().clear() }
        .start()
}

/** The bridge program in [folder], or null when it is not there. */
fun findEsp32Bridge(folder: File?): Esp32BridgeLauncher? {
    val executable = File(folder ?: return null, "mirror_bridge")
    val font = File(folder, "Roboto-Regular.ttf")

    return if (executable.canExecute() && font.isFile) esp32BridgeLauncher(executable, font) else null
}

/**
 * Keeps the bridge process of one board running. They talk over its standard input and output, one line at a time, as
 * `firmware/esphome-mirror/bridge/main.cpp` describes. The process ends when its input closes, so it does not outlive
 * the add-on.
 *
 * A bridge that crashes takes nothing with it: it is started again, after a delay that doubles up to a minute.
 */
class Esp32Bridge(
    private val launcher: Esp32BridgeLauncher,
    private val panel: () -> Esp32Panel?,
    private val playerPort: Int,
    private val ioDispatcher: CoroutineDispatcher,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val onEvent: suspend (Esp32BridgeEvent) -> Unit,
) {
    private val logger = LoggerFactory.getLogger(Esp32Bridge::class.java)
    private val commands = Channel<String>(PENDING_COMMANDS)

    /** Makes the board show a new code. */
    suspend fun pair() = commands.send("pair")

    /** Hands over the [code] that somebody read on the board. It has to be six digits. */
    suspend fun typeCode(code: String) = commands.send("code $code")

    /** Turns the page to [degrees]. One that does not run now reads it from the saved board when it starts. */
    fun rotate(degrees: Int) {
        commands.trySend("rotation $degrees")
    }

    /** Shows the crosses on the board, for somebody to tap. */
    suspend fun calibrate() = commands.send("calibrate")

    /** Brings the page back before all crosses were tapped. */
    suspend fun stopCalibration() = commands.send("stop_calibration")

    /** Takes taps as the board says them from now on. */
    fun dropCorrection() {
        commands.trySend("correction")
    }

    /** Runs the bridge until it is cancelled, or the board is no longer saved. */
    suspend fun keepRunning() {
        var restartDelay = FIRST_RESTART_DELAY

        while (currentCoroutineContext().isActive) {
            val current = panel() ?: return
            val started = timeSource.markNow()

            try {
                runOnce(current)
                logger.warn("The bridge of ESP32 panel {} stopped", current.name)
            } catch (exception: IOException) {
                logger.warn("The bridge of ESP32 panel {} failed: {}", current.name, exception.message)
            }

            onEvent(Esp32BridgeEvent.State(Esp32PanelState.OFFLINE, waitSeconds = 0))
            restartDelay = delayAfter(started, restartDelay)
            delay(restartDelay)
            restartDelay = (restartDelay * 2).coerceAtMost(LONGEST_RESTART_DELAY)
        }
    }

    private fun delayAfter(started: TimeMark, planned: Duration): Duration =
        if (started.elapsedNow() > STEADY_AFTER) FIRST_RESTART_DELAY else planned

    private suspend fun runOnce(panel: Esp32Panel) = coroutineScope {
        val process = withContext(ioDispatcher) { launcher.launch() }

        // Reading waits in the operating system and cannot be cancelled, but it ends when the process does.
        val guard = launch {
            try {
                awaitCancellation()
            } finally {
                process.destroy()
            }
        }

        val writer = launch(ioDispatcher) {
            val output = process.outputStream.bufferedWriter()

            try {
                output.write(settings(panel))
                output.flush()

                for (command in commands) {
                    output.write(command + "\n")
                    output.flush()
                }
            } catch (exception: IOException) {
                // It has ended. Reading notices that too, and that is where it is handled.
                logger.debug("The bridge of ESP32 panel {} takes no input: {}", panel.name, exception.message)
            }
        }

        try {
            withContext(ioDispatcher) { process.inputStream.bufferedReader().use { listen(it, panel) } }
        } finally {
            writer.cancel()
            guard.cancel()
        }
    }

    private suspend fun listen(output: BufferedReader, panel: Esp32Panel) {
        while (true) {
            val line = output.readLine() ?: return
            handle(line, panel)
        }
    }

    private suspend fun handle(line: String, panel: Esp32Panel) {
        val rest = line.substringAfter(' ', missingDelimiterValue = "")

        when (line.substringBefore(' ')) {
            "status" -> Esp32PanelState.of(rest.substringBefore(' '))?.let { state ->
                val seconds = rest.substringAfter(' ', missingDelimiterValue = "0").toIntOrNull() ?: 0
                onEvent(Esp32BridgeEvent.State(state, seconds))
            }

            "size" -> {
                val sides = rest.split(' ').mapNotNull(String::toIntOrNull)

                if (sides.size == 2) onEvent(Esp32BridgeEvent.Size(width = sides[0], height = sides[1]))
            }

            "key" -> onEvent(Esp32BridgeEvent.Key(rest))
            "token" -> onEvent(Esp32BridgeEvent.Token(rest.substringBefore(' '), rest.substringAfter(' ')))
            "calibration" -> Esp32CalibrationState.of(rest)?.let { onEvent(Esp32BridgeEvent.Calibration(it)) }
            "correction" -> onEvent(Esp32BridgeEvent.Correction(rest))
            "log" -> if (rest.startsWith(FRAME_LOG)) {
                logger.debug("ESP32 panel {}: {}", panel.name, rest)
            } else {
                logger.info("ESP32 panel {}: {}", panel.name, rest)
            }

            else -> logger.warn("The bridge of ESP32 panel {} says: {}", panel.name, line)
        }
    }

    /** What the bridge has to know before it starts. A line break in a value would start another setting. */
    private fun settings(panel: Esp32Panel): String {
        val values = listOf(
            "server" to "127.0.0.1:$playerPort",
            "device" to panel.deviceId,
            "name" to panel.name,
            "board" to panel.address,
            "key" to panel.key,
            "token" to panel.token,
            "server_id" to panel.serverId,
            "rotation" to panel.rotation.toString(),
            "correction" to panel.correction,
        )

        val lines = values.mapNotNull { (name, value) ->
            value?.takeIf(String::isNotEmpty)?.let { "$name ${it.replace(LINE_BREAK, " ")}\n" }
        }

        return lines.joinToString(separator = "") + "start\n"
    }

    private companion object {
        val LINE_BREAK = Regex("[\\r\\n]+")
    }
}
