package tech.shaffersoftworks.remotescreens.player.data.device.telemetry

import tech.shaffersoftworks.remotescreens.shared.TelemetryHardware
import tech.shaffersoftworks.remotescreens.shared.ThermalTelemetry
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val THERMAL_DIR = "/sys/class/thermal"
private const val MILLIDEGREES_PER_DEGREE = 1_000f

/** Outside this a zone is switched off (Qualcomm reports -274 °C) or does not count in millidegrees. */
private val PLAUSIBLE_CELSIUS = 1f..150f

/**
 * CPU temperature and fan state from the kernel's thermal files. Android offers apps no API for either, and
 * most tablets' SELinux policy hides the files, so usually there is nothing to report. The Raspberry Pi 4
 * player's build lets apps read them.
 */
@Singleton
class ThermalReader internal constructor(private val thermalDir: File) {
    @Inject
    constructor() : this(File(THERMAL_DIR))

    /** Looked up once: the kernel sets these up at boot, and a denied read would be logged on every report. */
    private val cpuZone: File? by lazy {
        findDevice(prefix = "thermal_zone") { zone -> isCpuType(readType(zone)) && readCelsius(zone) != null }
    }

    private val fan: File? by lazy {
        findDevice(prefix = "cooling_device") { device ->
            readType(device)?.contains("fan") == true && readIsFanOn(device) != null
        }
    }

    /** What this device has, from [TelemetryHardware]. Reads files, so call it off the main thread. */
    val hardware: List<String>
        get() = listOfNotNull(
            TelemetryHardware.CPU_TEMPERATURE.takeIf { cpuZone != null },
            TelemetryHardware.FAN.takeIf { fan != null },
        )

    fun read(): ThermalTelemetry? {
        if (cpuZone == null && fan == null) return null

        return ThermalTelemetry(
            cpuTemperatureC = cpuZone?.let { readCelsius(it) },
            isFanOn = fan?.let { readIsFanOn(it) },
        )
    }

    private fun findDevice(prefix: String, isMatch: (File) -> Boolean): File? =
        thermalDir.listFiles { file -> file.name.startsWith(prefix) }
            ?.sortedBy { it.name }
            ?.firstOrNull(isMatch)

    /** `cpu-thermal` on a Raspberry Pi, `soc-thermal` on Rockchip. A plain `soc` is Qualcomm's battery charge. */
    private fun isCpuType(type: String?): Boolean = type != null && (type.startsWith("cpu") || type == "soc-thermal")

    private fun readType(device: File): String? = readText(File(device, "type"))?.lowercase()

    private fun readCelsius(zone: File): Float? = readText(File(zone, "temp"))?.toIntOrNull()
        ?.let { it / MILLIDEGREES_PER_DEGREE }
        ?.takeIf { it in PLAUSIBLE_CELSIUS }

    /** The state is a speed step; an on/off fan only has 0 and 1. */
    private fun readIsFanOn(device: File): Boolean? =
        readText(File(device, "cur_state"))?.toIntOrNull()?.let { it > 0 }

    private fun readText(file: File): String? = runCatching { file.readText().trim() }.getOrNull()
}
