package tech.shaffersoftworks.remotescreens.server.feature.lights

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.LightColorMode

private const val EFFECT_FEATURE = 4

/** RPI's `LightAttributes.supportsBrightness`: a brightness mode, or a brightness reported now. */
internal fun EntityState.supportsBrightness(): Boolean =
    LightColorMode.BRIGHTNESS in light.supportedColorModes || light.brightness != null

internal fun EntityState.supportsColorTemp(): Boolean = LightColorMode.COLOR_TEMP in light.supportedColorModes

internal fun EntityState.supportsRgbColor(): Boolean =
    light.supportedColorModes.any { it in LightColorMode.RGB_CAPABLE }

internal fun EntityState.supportsEffects(): Boolean = light.effectList.isNotEmpty() || supports(EFFECT_FEATURE)
