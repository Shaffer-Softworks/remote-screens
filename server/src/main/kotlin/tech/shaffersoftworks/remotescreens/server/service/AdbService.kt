package tech.shaffersoftworks.remotescreens.server.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.di.serverIoDispatcher
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

private const val PLAYER_PACKAGE = "tech.shaffersoftworks.remotescreens.player"
private const val OUTPUT_LIMIT = 16 * 1024 * 1024
private const val COMMAND_TIMEOUT_SECONDS = 120L
private const val MAX_IDENTIFIER_LENGTH = 200
private const val MAX_PORT = 65535
private const val ERROR_LIMIT = 2000
private const val READ_BUFFER_SIZE = 8192
private const val NETWORK_PORT = 5555
private const val NETWORK_CONNECT_ATTEMPTS = 6
private val NETWORK_CONNECT_INTERVAL = 2.seconds
private val INET_ADDRESS_LINE = Regex("^\\d+:\\s+(\\S+)\\s+inet\\s+(\\d+(?:\\.\\d+){3})/")
private val NETWORK_INTERFACE_PREFIXES = listOf("eth", "wlan")

/** A device line of `adb devices -l`: its [serial], [state] such as `device` or `offline`, and the rest. */
@Serializable
data class AdbDevice(val serial: String, val state: String, val description: String)

/** The devices ADB sees, and which device serial each tablet (by player id) is tied to. */
@Serializable
data class AdbStatus(val devices: List<AdbDevice>, val associations: Map<String, String>)

/**
 * Fixed ADB operations only. A private ADB server keeps add-on keys separate from workstation keys.
 *
 * Every command runs the `adb` binary (or `REMOTE_SCREENS_ADB`) against its own server on port 5038, with its home
 * and keys under the add-on's `adb` folder. Input is checked before it reaches the command line: endpoints must be
 * `host:port` with a port from 1 to 65535, serials are up to 200 safe characters and never start with `-`. A command
 * fails when it exits non-zero, runs past 120 seconds or prints more than 16 MB; the message is ADB's error output,
 * cut to 2000 characters. The tablet-to-serial links are kept in `adb/tablets.json`.
 */
class AdbService(
    dataDir: File,
    private val apks: PlayerApkRepository,
    private val executable: String = System.getenv("REMOTE_SCREENS_ADB") ?: "adb",
    private val commandRunner: (suspend (List<String>, String) -> ByteArray)? = null,
    private val ioDispatcher: CoroutineDispatcher = serverIoDispatcher(),
) {
    private val home = File(dataDir, "adb").also { it.mkdirs() }
    private val associationsFile = File(home, "tablets.json")
    private val mutex = Mutex()
    private val associations = if (associationsFile.exists()) {
        Json.decodeFromString<Map<String, String>>(associationsFile.readText()).toMutableMap()
    } else {
        mutableMapOf()
    }

    /** The devices `adb devices -l` lists, and the saved tablet links. */
    suspend fun status(): AdbStatus = mutex.withLock {
        val lines = run(listOf("devices", "-l")).decodeToString().lineSequence()

        val devices = lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("List ") }
            .mapNotNull { line ->
                val parts = line.split(Regex("\\s+"), limit = 3)

                if (parts.size < 2) {
                    null
                } else {
                    AdbDevice(
                        serial = parts[0],
                        state = parts[1],
                        description = parts.getOrElse(2) { "" }
                    )
                }
            }.toList()

        AdbStatus(devices, associations.toMap())
    }

    /**
     * Pairs with a tablet's wireless debugging: `adb pair` to the pairing [endpoint], with the six-digit [code] it
     * shows. Returns ADB's output. Pairing does not connect; [connect] to the tablet's debug port after.
     */
    suspend fun pair(endpoint: String, code: String): String {
        require(code.matches(Regex("[0-9]{6}"))) { "Enter the six-digit pairing code" }

        return run(listOf("pair", endpoint(endpoint)), code + "\n").decodeToString()
    }

    /** `adb connect` to a paired tablet at `host:port`; returns ADB's output. */
    suspend fun connect(endpoint: String): String =
        run(listOf("connect", endpoint(endpoint))).decodeToString()

    /** `adb disconnect` from a network device; [serial] is its `host:port`. */
    suspend fun disconnect(serial: String): String =
        run(listOf("disconnect", endpoint(serial))).decodeToString()

    /**
     * Moves the USB device [serial] to the network, so its cable can come out: finds its Wi-Fi or Ethernet address,
     * restarts its ADB on port 5555 and connects there. A tablet tied to [serial] is tied to the new address. Without
     * root, the tablet goes back to USB only when it restarts.
     */
    suspend fun switchToNetwork(serial: String): String {
        require(!serial.contains(':')) { "This tablet is already on the network" }

        val addressLines = device(serial, listOf("shell", "ip", "-o", "-4", "addr", "show")).decodeToString()
        val host = checkNotNull(networkAddress(addressLines)) { "Connect the tablet to Wi-Fi or Ethernet first" }
        val networkSerial = "$host:$NETWORK_PORT"
        device(serial, listOf("tcpip", NETWORK_PORT.toString()))

        check(connectWithRetries(networkSerial)) {
            "Network debugging is on at $networkSerial, but the add-on could not connect. Check that it can reach " +
                "the tablet, choose Allow if the tablet asks, then use Connect with that address."
        }

        val playerId = mutex.withLock { associations.entries.firstOrNull { it.value == serial }?.key }
        playerId?.let { associate(it, networkSerial) }

        return "Connected to $networkSerial. You can unplug the USB cable."
    }

    /** ADB restarts on the tablet first, and `adb connect` reports a failure in its output, not its exit code. */
    private suspend fun connectWithRetries(networkSerial: String): Boolean {
        repeat(NETWORK_CONNECT_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(NETWORK_CONNECT_INTERVAL)

            val output = runCatching { connect(networkSerial) }
                .onFailure { exception -> if (exception is CancellationException) throw exception }
                .getOrDefault("")

            if (output.startsWith("connected to") || output.startsWith("already connected to")) return true
        }

        return false
    }

    /** The IPv4 address of the first Ethernet or Wi-Fi interface in `ip -o -4 addr show`. */
    private fun networkAddress(addressLines: String): String? {
        val addresses = addressLines.lineSequence().mapNotNull { line ->
            INET_ADDRESS_LINE.find(line.trim())?.destructured?.let { (name, address) -> name to address }
        }.toList()

        return NETWORK_INTERFACE_PREFIXES.firstNotNullOfOrNull { prefix ->
            addresses.firstOrNull { (name, _) -> name.startsWith(prefix) }?.second
        }
    }

    /**
     * Ties the tablet [playerId] to the device [serial], or unties it when [serial] is blank, and saves the links
     * (written to a temporary file, then moved over the old one).
     */
    suspend fun associate(playerId: String, serial: String): Unit = mutex.withLock {
        require(playerId.isNotBlank() && playerId.length <= MAX_IDENTIFIER_LENGTH) { "Invalid tablet" }

        if (serial.isBlank()) associations.remove(playerId) else associations[playerId] = serial(serial)

        withContext(ioDispatcher) {
            val temporary = File(home, "tablets.json.tmp")
            temporary.writeText(Json.encodeToString(associations.toMap()))

            java.nio.file.Files.move(
                temporary.toPath(),
                associationsFile.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        }
    }

    /** Force-stops the player app on the device and starts it again, waiting for it to launch. */
    suspend fun restart(serial: String): String {
        device(serial, listOf("shell", "am", "force-stop", PLAYER_PACKAGE))

        return device(serial, listOf("shell", "am", "start", "-W", "-n", "$PLAYER_PACKAGE/.MainActivity"))
            .decodeToString()
    }

    /** Installs the player APK the add-on carries over the one on the device (`install -r`), keeping its data. */
    suspend fun install(serial: String): String {
        val apk = checkNotNull(apks.current()) { "No packaged player APK is available" }

        return device(serial, listOf("install", "-r", apk.file.absolutePath)).decodeToString()
    }

    /**
     * Makes the player app the device owner, see [DeviceOwnerSetup]. [shouldReinstall] uninstalls it first, which
     * clears its data and pairing.
     */
    suspend fun makeDeviceOwner(serial: String, shouldReinstall: Boolean): String {
        checkNotNull(apks.current()) { "No packaged player APK is available" }

        return DeviceOwnerSetup(
            adb = { args -> device(serial, args).decodeToString() },
            installPlayer = { install(serial) },
        ).run(shouldReinstall)
    }

    /** The device's screen as PNG bytes. */
    suspend fun screenshot(serial: String): ByteArray =
        device(serial, listOf("exec-out", "screencap", "-p"))

    /** The device's last 500 logcat lines, with thread and time. */
    suspend fun logs(serial: String): ByteArray =
        device(serial, listOf("logcat", "-d", "-t", "500", "-v", "threadtime"))

    private suspend fun device(serial: String, args: List<String>): ByteArray =
        run(listOf("-s", serial(serial)) + args)

    private fun serial(value: String): String {
        require(value.matches(Regex("[A-Za-z0-9._:\\[\\]%-]{1,200}")) && !value.startsWith("-")) {
            "Invalid ADB device serial"
        }

        return value
    }

    private fun endpoint(value: String): String {
        require(value.matches(Regex("[A-Za-z0-9][A-Za-z0-9.-]*:[0-9]{1,5}"))) {
            "Enter a tablet address as host:port"
        }

        require(value.substringAfterLast(':').toInt() in 1..MAX_PORT) { "Invalid port" }

        return value
    }

    /** Drain both pipes concurrently, cap output, and always terminate unfinished processes. */
    private suspend fun run(args: List<String>, input: String = ""): ByteArray = coroutineScope {
        commandRunner?.let { return@coroutineScope it(args, input) }

        withContext(ioDispatcher) {
            val process = ProcessBuilder(listOf(executable, "-P", "5038") + args).apply {
                environment()["ANDROID_USER_HOME"] = home.absolutePath
                environment()["HOME"] = home.absolutePath
                environment().remove("ADB_SERVER_SOCKET")
                environment().remove("ADB_VENDOR_KEYS")
            }.start()

            try {
                val stdout = async(ioDispatcher) { readOutput(process.inputStream, process) }
                val stderr = async(ioDispatcher) { readOutput(process.errorStream, process) }
                process.outputStream.bufferedWriter().use { it.write(input) }
                check(process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "ADB command timed out" }
                val output = stdout.await()
                val error = stderr.await().decodeToString()
                check(process.exitValue() == 0) { error.ifBlank { output.decodeToString() }.take(ERROR_LIMIT) }
                output
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }
    }

    private fun readOutput(stream: java.io.InputStream, process: Process): ByteArray = stream.use {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_SIZE)

        while (true) {
            val count = it.read(buffer)

            if (count < 0) break

            if (output.size() + count > OUTPUT_LIMIT) {
                process.destroyForcibly()
                error("ADB output exceeded the size limit")
            }

            output.write(buffer, 0, count)
        }

        output.toByteArray()
    }
}
