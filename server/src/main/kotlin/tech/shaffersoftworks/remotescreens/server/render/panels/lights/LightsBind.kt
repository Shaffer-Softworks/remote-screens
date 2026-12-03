package tech.shaffersoftworks.remotescreens.server.render.panels.lights

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.LightColorMode
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightDetailMode
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.theme.Rpi
import tech.shaffersoftworks.remotescreens.server.render.widgets.Icons
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.CoverState

private const val EFFECT_FEATURE = 4
private const val ROW_ICON_FALLBACK = "toggle-switch"
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3600L
private const val SECONDS_PER_DAY = 86_400L

/** RPI's `LightAttributes.supportsBrightness`: a brightness mode, or a brightness reported now. */
internal fun EntityState.supportsBrightness(): Boolean =
    LightColorMode.BRIGHTNESS in light.supportedColorModes || light.brightness != null

internal fun EntityState.supportsColorTemp(): Boolean = LightColorMode.COLOR_TEMP in light.supportedColorModes

internal fun EntityState.supportsRgbColor(): Boolean =
    light.supportedColorModes.any { it in LightColorMode.RGB_CAPABLE }

internal fun EntityState.supportsEffects(): Boolean = light.effectList.isNotEmpty() || supports(EFFECT_FEATURE)

/** RPI's `hasSlider`: a brightness slider for any light with brightness or colour temperature. */
internal fun EntityState.hasLightSlider(): Boolean = supportsBrightness() || supportsColorTemp()

internal fun EntityState.supportsLightDetail(): Boolean =
    supportsBrightness() || supportsColorTemp() || supportsRgbColor() || supportsEffects()

/** Whether RPI's row switch is on: `open` for a cover, `on` for the rest. */
internal fun EntityState?.isRowOn(): Boolean = when (this?.domain) {
    null -> false
    Domain.COVER -> coverState == CoverState.OPEN
    else -> isOn
}

/** The light's `rgb_color` as opaque ARGB, or null when it reports none. */
internal fun EntityState.rgbColor(): Int? = readRgb()

/** RPI's `selectedColor`: the light's colour, else its teal. */
internal fun EntityState?.selectedColor(): Int = this?.rgbColor() ?: Rpi.LightsOn

/** RPI's `getIcon`: the entity's own mdi icon, or a toggle switch when it has none the set knows. */
internal fun EntityState.rowIcon(): String = common.icon?.takeIf(Icons::exists) ?: ROW_ICON_FALLBACK

/** Brightness 0–100 as the dialog shows it: from `brightness`, else full when on and nothing when off. */
internal fun EntityState?.brightnessPercent(): Int {
    val brightness = this?.light?.brightness

    return if (brightness != null) {
        (brightness / LightsMetrics.BRIGHTNESS_MAX * LightsMetrics.PERCENT).roundToInt()
            .coerceIn(0, LightsMetrics.PERCENT)
    } else if (this?.isOn == true) {
        LightsMetrics.PERCENT
    } else {
        0
    }
}

/** The light's colour temperature range, warmest first. */
internal fun EntityState?.kelvinRange(): IntRange {
    val low = this?.light?.minColorTempKelvin?.toInt() ?: LightsDialogMetrics.MIN_KELVIN
    val high = this?.light?.maxColorTempKelvin?.toInt() ?: LightsDialogMetrics.MAX_KELVIN

    return minOf(low, high)..maxOf(low, high)
}

internal fun EntityState?.kelvin(): Int {
    val range = kelvinRange()

    return this?.light?.colorTempKelvin?.toInt()?.coerceIn(range) ?: ((range.first + range.last) / 2)
}

/** The dialog's first mode, as RPI's `LightDeviceDetailDialog` picks it. */
internal fun EntityState?.startMode(): LightDetailMode = when {
    this == null -> LightDetailMode.POWER
    light.colorMode == LightColorMode.COLOR_TEMP && supportsColorTemp() -> LightDetailMode.COLOR_TEMPERATURE
    supportsBrightness() -> LightDetailMode.BRIGHTNESS
    supportsColorTemp() -> LightDetailMode.COLOR_TEMPERATURE
    else -> LightDetailMode.POWER
}

/** How long ago Home Assistant last changed the light, as Android's relative time span (`16 minutes ago`). */
internal fun EntityState?.updatedLabel(i18n: I18n, now: Instant = Instant.now()): String {
    val then = this?.lastChanged?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: return "\u2014"
    val seconds = Duration.between(then, now).seconds.coerceAtLeast(0)

    return when {
        seconds < SECONDS_PER_MINUTE -> plural(i18n = i18n, unit = "second", count = seconds)
        seconds < SECONDS_PER_HOUR -> plural(i18n = i18n, unit = "minute", count = seconds / SECONDS_PER_MINUTE)
        seconds < SECONDS_PER_DAY -> plural(i18n = i18n, unit = "hour", count = seconds / SECONDS_PER_HOUR)
        else -> plural(i18n = i18n, unit = "day", count = seconds / SECONDS_PER_DAY)
    }
}

private fun plural(i18n: I18n, unit: String, count: Long): String =
    if (count == 1L) i18n.t("ui.lights_${unit}_ago") else i18n.t("ui.lights_${unit}s_ago", "count" to count)
