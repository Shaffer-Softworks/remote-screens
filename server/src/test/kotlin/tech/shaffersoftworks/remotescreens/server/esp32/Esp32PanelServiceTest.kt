package tech.shaffersoftworks.remotescreens.server.esp32

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Stands in for the bridge program: it shows a code, takes 123456, and can be told to crash. */
private const val FAKE_BRIDGE = """
echo run >> "${"$"}0.runs"
while read -r name value; do
  echo "${"$"}name ${"$"}value" >> "${"$"}0.input"
  case "${"$"}name" in
    key) paired=1 ;;
    start) if [ -n "${"$"}paired" ]; then echo "size 320 480"; echo "status connected"; else echo "status unpaired"; fi ;;
    pair) echo "status waiting_for_code" ;;
    calibrate)
      echo "calibration running"
      if [ -e "${"$"}0.tapped" ]; then echo "correction 320 480 1 0 5 0 1 5"; echo "calibration done"; fi ;;
    stop_calibration) echo "calibration stopped" ;;
    code)
      if [ "${"$"}value" = 123456 ]; then
        echo "status waiting_for_tap"; echo "key abc123"; echo "status connected"; echo "token tok server-1"
      else
        echo "status wrong_code"; echo "status wait 5"
      fi ;;
  esac
  if [ -e "${"$"}0.crash" ]; then rm "${"$"}0.crash"; exit 3; fi
done
echo ended >> "${"$"}0.ended"
"""

private val FOUND = FoundEsp32Panel(name = "remote-screens-78d5f8", address = "10.0.0.5", board = "E32R32P")

class Esp32PanelServiceTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val players = FakePlayers()
    private val script by lazy { File(folder.root, "bridge.sh").apply { writeText(FAKE_BRIDGE) } }

    @After
    fun stop() = scope.cancel()

    @Test
    fun `a panel is paired with its code and gets its screen`() = runBlocking {
        val service = service()
        val id = service.add(address = " 10.0.0.5 ", name = "Porch", screenId = "porch").deviceId
        service.waitFor(id, Esp32PanelState.WAITING_FOR_CODE)

        service.typeCode(id, "123456")
        service.waitFor(id, Esp32PanelState.CONNECTED)
        waitUntil { players.screens[id] == "porch" && repository().panel(id)?.token != null }

        val saved = repository().panel(id)
        assertEquals("10.0.0.5", saved?.address)
        assertEquals("abc123", saved?.key)
        assertEquals("tok", saved?.token)
        assertEquals("server-1", saved?.serverId)
        assertTrue(service.statuses().single().isPaired)
    }

    @Test
    fun `a wrong code gives no key and says how long to wait`() = runBlocking {
        val service = service()
        val id = service.add(address = "10.0.0.5", name = "", screenId = "porch").deviceId
        service.waitFor(id, Esp32PanelState.WAITING_FOR_CODE)
        service.typeCode(id, "111111")
        service.waitFor(id, Esp32PanelState.WAIT)

        assertEquals(5, service.statuses().single().waitSeconds)
        assertNull(repository().panel(id)?.key)
        assertFailsWith<IllegalStateException> { service.typeCode(id, "123456") }
        assertTrue(players.screens.isEmpty())
    }

    @Test
    fun `bad input reaches no bridge`() = runBlocking {
        val service = service()

        for (address in listOf("", "panel;reboot", "10.0.0.5\nkey 00", "http://10.0.0.5", "10.0.0.5:99999", "-f")) {
            assertFailsWith<IllegalArgumentException>(address) { service.add(address, name = "", screenId = "porch") }
        }

        assertFailsWith<IllegalArgumentException> { service.add("10.0.0.5", name = "", screenId = "missing") }
        assertEquals(emptyList(), service.statuses())

        val id = service.add(address = "10.0.0.5", name = "Porch\ntoken stolen", screenId = "porch").deviceId
        service.waitFor(id, Esp32PanelState.WAITING_FOR_CODE)
        assertFailsWith<IllegalArgumentException> { service.typeCode(id, "123456\npair") }
        assertFailsWith<IllegalStateException> { service.add("10.0.0.5", name = "", screenId = "porch") }
        assertFalse(File("$script.input").readLines().any { it.startsWith("token") })
    }

    @Test
    fun `only one panel is paired at a time`() = runBlocking {
        val service = service()
        val first = service.add(address = "10.0.0.5", name = "", screenId = "porch").deviceId
        service.waitFor(first, Esp32PanelState.WAITING_FOR_CODE)

        assertFailsWith<IllegalStateException> { service.add(address = "10.0.0.6", name = "", screenId = "porch") }
        assertEquals(1, service.statuses().size)
    }

    @Test
    fun `a bridge that crashes is started again with the saved key`() = runBlocking {
        repository().add(pairedPanel())
        File("$script.crash").createNewFile()
        val service = service()
        service.start()

        waitUntil { File("$script.runs").takeIf(File::exists)?.readLines()?.size == 2 }
        service.waitFor("esp32-1", Esp32PanelState.CONNECTED)
        assertTrue(File("$script.input").readLines().contains("key abc123"))
        // It was paired before, so it keeps the screen that somebody may have given it since.
        assertTrue(players.screens.isEmpty())
        waitUntil { players.away["esp32-1"] == false }
    }

    @Test
    fun `a removed panel loses its bridge, its key and its player`() = runBlocking {
        repository().add(pairedPanel())
        val service = service()
        service.start()
        service.waitFor("esp32-1", Esp32PanelState.CONNECTED)
        service.remove("esp32-1")

        assertEquals(emptyList(), service.statuses())
        assertEquals(emptyList(), repository().panels.value)
        assertEquals(listOf("esp32-1"), players.removed)
        delay(1_500.milliseconds)
        assertEquals(1, File("$script.runs").readLines().size)
    }

    @Test
    fun `a new name shows and is kept`() {
        repository().add(pairedPanel())
        val service = service()
        service.rename("esp32-1", " Back door ")
        service.rename("tablet", "Hall")

        assertEquals("Back door", service.statuses().single().name)
        assertEquals("Back door", repository().panels.value.single().name)
    }

    @Test
    fun `a turned page is kept and reaches the running bridge`() = runBlocking {
        repository().add(pairedPanel())
        val service = service()
        service.start()
        service.waitFor("esp32-1", Esp32PanelState.CONNECTED)

        assertEquals(0, service.statuses().single().rotation)
        assertEquals(320 to 480, service.statuses().single().let { it.width to it.height })
        assertEquals(90, service.rotate("esp32-1", rotation = 90).rotation)
        waitUntil { File("$script.input").readLines().contains("rotation 90") }
        assertEquals(pairedPanel().copy(rotation = 90), repository().panels.value.single())
        assertEquals(1, File("$script.runs").readLines().size)

        for (rotation in listOf(-90, 45, 360)) {
            assertFailsWith<IllegalArgumentException> { service.rotate("esp32-1", rotation) }
        }

        assertFailsWith<IllegalArgumentException> { service.rotate("tablet", rotation = 90) }
        assertEquals(90, repository().panels.value.single().rotation)
    }

    @Test
    fun `a calibration is kept and reaches the next bridge until it is reset`() = runBlocking {
        repository().add(pairedPanel())
        val service = service()
        assertFailsWith<IllegalStateException> { service.calibrate("esp32-1") }
        assertFailsWith<IllegalArgumentException> { service.calibrate("tablet") }
        service.start()
        service.waitFor("esp32-1", Esp32PanelState.CONNECTED)
        assertFalse(service.statuses().single().isCalibrated)

        File("$script.tapped").createNewFile()
        service.calibrate("esp32-1")
        waitUntil { service.statuses().single().calibration == Esp32CalibrationState.DONE }
        assertTrue(service.statuses().single().isCalibrated)
        assertEquals("320 480 1 0 5 0 1 5", repository().panels.value.single().correction)

        File("$script.crash").createNewFile()
        service.rotate("esp32-1", rotation = 90)
        waitUntil { File("$script.input").readLines().contains("correction 320 480 1 0 5 0 1 5") }
        service.waitFor("esp32-1", Esp32PanelState.CONNECTED)

        assertFalse(service.resetCalibration("esp32-1").isCalibrated)
        waitUntil { File("$script.input").readLines().contains("correction ") }
        assertNull(service.statuses().single().calibration)
        assertEquals(pairedPanel().copy(rotation = 90), repository().panels.value.single())
    }

    @Test
    fun `a calibration that is broken off changes nothing`() = runBlocking {
        repository().add(pairedPanel())
        val service = service()
        service.start()
        service.waitFor("esp32-1", Esp32PanelState.CONNECTED)

        service.stopCalibration("esp32-1")
        service.calibrate("esp32-1")
        waitUntil { service.statuses().single().calibration == Esp32CalibrationState.RUNNING }
        service.stopCalibration("esp32-1")
        waitUntil { service.statuses().single().calibration == Esp32CalibrationState.STOPPED }
        assertEquals(1, File("$script.input").readLines().count { it.startsWith("stop_calibration") })

        service.calibrate("esp32-1")
        waitUntil { service.statuses().single().calibration == Esp32CalibrationState.RUNNING }
        File("$script.crash").createNewFile()
        service.rotate("esp32-1", rotation = 90)
        waitUntil { service.statuses().single().calibration == Esp32CalibrationState.STOPPED }
        assertFalse(service.statuses().single().isCalibrated)
    }

    @Test
    fun `looking for panels adds none and starts no bridge`() = runBlocking {
        val service = service()

        assertEquals(listOf(FOUND), service.find())
        assertEquals(emptyList(), service.statuses())
        assertFalse(File("$script.runs").exists())
    }

    @Test
    fun `removing a tablet is left to the player hub`() = runBlocking {
        service().remove("tablet")

        assertTrue(players.removed.isEmpty())
    }

    @Test
    fun `nothing can be added without the bridge program`() = runBlocking {
        val service = service(launcher = null)
        service.start()

        assertFalse(service.isAvailable)
        assertTrue(service.find().isEmpty())
        assertFailsWith<IllegalStateException> { service.add("10.0.0.5", name = "", screenId = "porch") }
        assertNull(findEsp32Bridge(folder.root))
    }

    private fun pairedPanel() = Esp32Panel(
        deviceId = "esp32-1",
        name = "Porch",
        address = "10.0.0.5",
        screenId = "porch",
        key = "abc123",
        token = "tok",
        serverId = "server-1",
    )

    private fun repository() = Esp32PanelRepository(folder.root)

    private fun service(
        launcher: Esp32BridgeLauncher? = Esp32BridgeLauncher { ProcessBuilder("/bin/sh", script.path).start() },
    ) = Esp32PanelService(
        repository = repository(),
        launcher = launcher,
        players = players,
        playerPort = 1,
        finder = Esp32PanelFinder { listOf(FOUND) },
        scope = scope,
        ioDispatcher = Dispatchers.IO,
    )

    private suspend fun Esp32PanelService.waitFor(deviceId: String, state: Esp32PanelState) =
        waitUntil { statuses().any { it.deviceId == deviceId && it.state == state } }

    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10.seconds) {
        while (!condition()) delay(20.milliseconds)
    }

    private class FakePlayers : Esp32Players {
        val screens = ConcurrentHashMap<String, String>()
        val removed = mutableListOf<String>()

        /** Whether each board was away, as it was told. */
        val away = ConcurrentHashMap<String, Boolean>()

        override fun hasScreen(screenId: String): Boolean = screenId == "porch"

        override suspend fun adopt(deviceId: String, screenId: String, name: String): Boolean {
            screens[deviceId] = screenId

            return true
        }

        override suspend fun setBoardAway(deviceId: String, isAway: Boolean) {
            away[deviceId] = isAway
        }

        override suspend fun remove(deviceId: String) {
            removed += deviceId
        }
    }
}
