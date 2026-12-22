package tech.shaffersoftworks.remotescreens.player.data.device.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import tech.shaffersoftworks.remotescreens.shared.TelemetryHardware
import tech.shaffersoftworks.remotescreens.shared.ThermalTelemetry
import java.io.File

class ThermalReaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun addDevice(name: String, vararg files: Pair<String, String>) {
        val device = folder.newFolder(name)
        files.forEach { (file, content) -> File(device, file).writeText("$content\n") }
    }

    @Test
    fun aRaspberryPiReportsItsCpuTemperatureAndFan() {
        addDevice("thermal_zone0", "type" to "cpu-thermal", "temp" to "45764")
        addDevice("cooling_device0", "type" to "gpio-fan", "cur_state" to "0")
        val reader = ThermalReader(folder.root)

        assertEquals(listOf(TelemetryHardware.CPU_TEMPERATURE, TelemetryHardware.FAN), reader.hardware)
        assertEquals(ThermalTelemetry(cpuTemperatureC = 45.764f, isFanOn = false), reader.read())

        File(folder.root, "thermal_zone0/temp").writeText("50100\n")
        File(folder.root, "cooling_device0/cur_state").writeText("1\n")

        assertEquals(ThermalTelemetry(cpuTemperatureC = 50.1f, isFanOn = true), reader.read())
    }

    @Test
    fun aTabletThatHidesTheFilesReportsNothing() {
        val reader = ThermalReader(File(folder.root, "missing"))

        assertTrue(reader.hardware.isEmpty())
        assertNull(reader.read())
    }

    @Test
    fun otherZonesAndCoolingDevicesAreIgnored() {
        addDevice("thermal_zone0", "type" to "soc", "temp" to "88000")
        addDevice("thermal_zone1", "type" to "cpu-0-0", "temp" to "-274000")
        addDevice("thermal_zone2", "type" to "battery", "temp" to "30000")
        addDevice("cooling_device0", "type" to "cpufreq-cpu0", "cur_state" to "1")

        assertNull(ThermalReader(folder.root).read())
    }

    @Test
    fun aDeviceWithoutAFanOnlyReportsTheTemperature() {
        addDevice("thermal_zone0", "type" to "soc-thermal", "temp" to "41000")
        val reader = ThermalReader(folder.root)

        assertEquals(listOf(TelemetryHardware.CPU_TEMPERATURE), reader.hardware)
        assertEquals(ThermalTelemetry(cpuTemperatureC = 41f), reader.read())
    }
}
