package tech.shaffersoftworks.remotescreens.server.esp32

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.di.serverIoDispatcher
import java.security.SecureRandom
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private const val DEVICE_ID_BYTES = 8
private const val MAX_NAME_LENGTH = 60
private const val MAX_ADDRESS_LENGTH = 200
private const val MAX_PORT = 65_535
private const val SCREEN_ATTEMPTS = 60
private const val DEFAULT_NAME = "ESP32 panel"
private val SCREEN_INTERVAL = 500.milliseconds
private val ADDRESS = Regex("[A-Za-z0-9][A-Za-z0-9.-]*(:[0-9]{1,5})?")
private val CODE = Regex("[0-9]{6}")

/** What the boards need from the players: the bridge of each is one. */
interface Esp32Players {
    fun hasScreen(screenId: String): Boolean

    /** Gives the connected, unpaired player [deviceId] its screen. False while it is not there yet. */
    suspend fun adopt(deviceId: String, screenId: String, name: String): Boolean

    /** Tells whether the board of the player [deviceId] is out of reach, so that nobody sees what is sent to it. */
    suspend fun setBoardAway(deviceId: String, isAway: Boolean)

    /** Forgets the player [deviceId] and its token. */
    suspend fun remove(deviceId: String)
}

/**
 * The ESP32 boards: finding one on the network, adding it by its address, pairing it with the code it shows,
 * and removing it. Each saved board has a bridge process of its own, see [Esp32Bridge].
 *
 * Pairing makes a key that is never sent: the board and the bridge each work it out, and the six digits prove that
 * nobody sits between them. The board allows one attempt at a time, each for two minutes, with a growing wait after a
 * failed one. Here only one board is paired at a time.
 *
 * Without a [launcher], as on a computer without the bridge program, there is nothing to add and nothing runs.
 */
class Esp32PanelService(
    private val repository: Esp32PanelRepository,
    private val launcher: Esp32BridgeLauncher?,
    private val players: Esp32Players,
    private val playerPort: Int,
    private val finder: Esp32PanelFinder,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = serverIoDispatcher(),
) {
    private class Running(val bridge: Esp32Bridge, val job: Job)

    private val logger = LoggerFactory.getLogger(Esp32PanelService::class.java)
    private val running = ConcurrentHashMap<String, Running>()
    private val states = ConcurrentHashMap<String, Esp32BridgeEvent.State>()
    private val sizes = ConcurrentHashMap<String, Esp32BridgeEvent.Size>()
    private val calibrations = ConcurrentHashMap<String, Esp32CalibrationState>()
    private val mutex = Mutex()
    private val boards = Mutex()

    /** Whether boards can be added here. */
    val isAvailable: Boolean get() = launcher != null

    /** Starts the bridges of the saved boards. */
    fun start() {
        for (panel in repository.panels.value) {
            run(panel.deviceId)
        }
    }

    fun statuses(): List<Esp32PanelStatus> = repository.panels.value.map(::status)

    /**
     * The boards that announce themselves on the network, those that were added already among them. This takes some
     * seconds.
     */
    suspend fun find(): List<FoundEsp32Panel> = if (isAvailable) finder.find() else emptyList()

    /** Saves a board at [address] and asks it for a code. It gets the screen [screenId] once it is paired. */
    suspend fun add(address: String, name: String, screenId: String): Esp32PanelStatus = mutex.withLock {
        check(isAvailable) { "This server has no bridge for ESP32 panels" }
        val trimmedAddress = address.trim()
        requireAddress(trimmedAddress)
        require(players.hasScreen(screenId)) { "Choose a screen for the panel" }

        check(repository.panels.value.none { it.address.equals(trimmedAddress, ignoreCase = true) }) {
            "There is a panel at this address already"
        }

        checkNobodyPairs(exceptDeviceId = null)

        val panel = Esp32Panel(
            deviceId = newDeviceId(),
            name = name.trim().take(MAX_NAME_LENGTH).ifEmpty { DEFAULT_NAME },
            address = trimmedAddress,
            screenId = screenId,
        )

        repository.add(panel)
        run(panel.deviceId)?.pair()

        status(panel)
    }

    /** Asks the board [deviceId] for a new code. */
    suspend fun pair(deviceId: String): Esp32PanelStatus = mutex.withLock {
        val panel = requirePanel(deviceId)
        checkNobodyPairs(exceptDeviceId = deviceId)
        check(stateOf(deviceId).state != Esp32PanelState.CONNECTED) { "The panel is paired already" }
        running[deviceId]?.bridge?.pair()

        status(panel)
    }

    /** Checks the [code] that somebody read on the board [deviceId]. The state says what came of it. */
    suspend fun typeCode(deviceId: String, code: String): Esp32PanelStatus {
        val panel = requirePanel(deviceId)
        require(CODE.matches(code)) { "Enter the six digits that the panel shows" }
        check(stateOf(deviceId).state == Esp32PanelState.WAITING_FOR_CODE) { "The panel shows no code now" }
        running[deviceId]?.bridge?.typeCode(code)

        return status(panel)
    }

    /** Gives the board [deviceId] another name. Does nothing for a tablet. */
    fun rename(deviceId: String, name: String) =
        repository.update(deviceId) { it.copy(name = name.trim().take(MAX_NAME_LENGTH)) }

    /**
     * Turns the page on the board [deviceId] to [rotation] degrees. It stays paired, and gets its page again in the new
     * shape.
     */
    fun rotate(deviceId: String, rotation: Int): Esp32PanelStatus {
        requirePanel(deviceId)
        require(rotation in Esp32Panel.ROTATIONS) { "Choose 0, 90, 180 or 270 degrees" }
        repository.update(deviceId) { it.copy(rotation = rotation) }
        running[deviceId]?.bridge?.rotate(rotation)

        return status(requirePanel(deviceId))
    }

    /**
     * Shows crosses on the board [deviceId], for somebody to tap. Its touch changes only when all of them were tapped
     * right, and the page comes back by itself. The status says how it goes.
     */
    suspend fun calibrate(deviceId: String): Esp32PanelStatus {
        val panel = requirePanel(deviceId)
        check(stateOf(deviceId).state == Esp32PanelState.CONNECTED) { "The panel is not connected" }
        calibrations.remove(deviceId)
        running[deviceId]?.bridge?.calibrate()

        return status(panel)
    }

    /** Brings the page back on the board [deviceId]. Its touch stays as it was before the calibration. */
    suspend fun stopCalibration(deviceId: String): Esp32PanelStatus {
        val panel = requirePanel(deviceId)

        if (calibrations[deviceId] == Esp32CalibrationState.RUNNING) running[deviceId]?.bridge?.stopCalibration()

        return status(panel)
    }

    /** Forgets what a calibration of the board [deviceId] came to. */
    fun resetCalibration(deviceId: String): Esp32PanelStatus {
        requirePanel(deviceId)
        repository.update(deviceId) { it.copy(correction = null) }
        calibrations.remove(deviceId)
        running[deviceId]?.bridge?.dropCorrection()

        return status(requirePanel(deviceId))
    }

    /** Stops the bridge of the board [deviceId] and forgets its key and its token. Does nothing for a tablet. */
    suspend fun remove(deviceId: String): Unit = mutex.withLock {
        if (repository.panel(deviceId) == null) return

        // First the bridge, or it would come back as a new player.
        running.remove(deviceId)?.job?.cancelAndJoin()
        repository.remove(deviceId)
        states.remove(deviceId)
        sizes.remove(deviceId)
        calibrations.remove(deviceId)
        players.remove(deviceId)
    }

    private fun run(deviceId: String): Esp32Bridge? {
        val program = launcher ?: return null

        val bridge = Esp32Bridge(
            launcher = program,
            panel = { repository.panel(deviceId) },
            playerPort = playerPort,
            ioDispatcher = ioDispatcher,
            onEvent = { event -> handle(deviceId, event) },
        )

        running[deviceId] = Running(bridge = bridge, job = scope.launch { bridge.keepRunning() })

        return bridge
    }

    private fun handle(deviceId: String, event: Esp32BridgeEvent) {
        when (event) {
            is Esp32BridgeEvent.State -> {
                states[deviceId] = event
                followBoard(deviceId)

                // A bridge that crashed cannot say that its calibration is over.
                if (event.state == Esp32PanelState.OFFLINE) {
                    calibrations.replace(deviceId, Esp32CalibrationState.RUNNING, Esp32CalibrationState.STOPPED)
                }

                if (event.state == Esp32PanelState.CONNECTED) giveScreen(deviceId)
            }

            is Esp32BridgeEvent.Size -> sizes[deviceId] = event

            is Esp32BridgeEvent.Calibration -> calibrations[deviceId] = event.state

            is Esp32BridgeEvent.Correction -> repository.update(deviceId) { it.copy(correction = event.correction) }

            is Esp32BridgeEvent.Key -> repository.update(deviceId) { it.copy(key = event.key) }

            is Esp32BridgeEvent.Token -> repository.update(deviceId) { panel ->
                panel.copy(token = event.token.ifEmpty { null }, serverId = event.serverId.ifEmpty { null })
            }
        }
    }

    /** Tells the players of the state as it is by then, so a state that is already over is never the last word. */
    private fun followBoard(deviceId: String) {
        scope.launch {
            boards.withLock {
                val isAway = stateOf(deviceId).state != Esp32PanelState.CONNECTED

                if (states.containsKey(deviceId)) players.setBoardAway(deviceId = deviceId, isAway = isAway)
            }
        }
    }

    /** The board was paired just now, so its bridge comes in as a new player. That one needs no second code. */
    private fun giveScreen(deviceId: String) {
        val panel = repository.panel(deviceId)?.takeIf { it.token == null } ?: return

        scope.launch {
            repeat(SCREEN_ATTEMPTS) {
                if (players.adopt(deviceId = deviceId, screenId = panel.screenId, name = panel.name)) return@launch

                delay(SCREEN_INTERVAL)
            }

            logger.warn("ESP32 panel {} is paired but got no screen; choose one in the editor", panel.name)
        }
    }

    private fun checkNobodyPairs(exceptDeviceId: String?) {
        val others = repository.panels.value.filter { it.deviceId != exceptDeviceId }
        val isBusy = others.any { stateOf(it.deviceId).state.isPairing }

        check(!isBusy) { "Finish pairing the other panel first" }
    }

    private fun requirePanel(deviceId: String): Esp32Panel =
        requireNotNull(repository.panel(deviceId)) { "There is no such panel" }

    private fun stateOf(deviceId: String): Esp32BridgeEvent.State =
        states[deviceId] ?: Esp32BridgeEvent.State(Esp32PanelState.STARTING, waitSeconds = 0)

    private fun status(panel: Esp32Panel): Esp32PanelStatus {
        val current = stateOf(panel.deviceId)
        val size = sizes[panel.deviceId]

        return Esp32PanelStatus(
            deviceId = panel.deviceId,
            name = panel.name,
            address = panel.address,
            state = current.state,
            waitSeconds = current.waitSeconds,
            isPaired = panel.key != null,
            rotation = panel.rotation,
            width = size?.width ?: 0,
            height = size?.height ?: 0,
            isCalibrated = panel.correction != null,
            calibration = calibrations[panel.deviceId],
        )
    }
}

/** The bridge itself refuses an address outside the local network. */
private fun requireAddress(address: String) {
    val port = address.substringAfter(':', missingDelimiterValue = "1").toIntOrNull()
    val isRight = address.length <= MAX_ADDRESS_LENGTH && ADDRESS.matches(address) && port in 1..MAX_PORT

    require(isRight) { "Enter the address that the panel shows, such as 192.168.1.50" }
}

private fun newDeviceId(): String {
    val bytes = ByteArray(DEVICE_ID_BYTES).also(SecureRandom()::nextBytes)

    return "esp32-" + HexFormat.of().formatHex(bytes)
}
