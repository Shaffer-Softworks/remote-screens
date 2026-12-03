package tech.shaffersoftworks.remotescreens.server.feature.lights

private const val CHANNEL_MAX = 255
private const val RED_SHIFT = 16
private const val GREEN_SHIFT = 8
private const val OPAQUE = 0xFF shl 24

/**
 * RPI's light detail swatches, as opaque ARGB. A swatch tap turns a colour light to one of these ([LightsActions]),
 * and the light detail dialog draws them.
 */
val LIGHT_SWATCHES: List<Int> = listOf(
    0xFFFF9800.toInt(),
    0xFFFFCCBC.toInt(),
    0xFFFFF8E1.toInt(),
    0xFFFFFFFF.toInt(),
    0xFF81D4FA.toInt(),
    0xFFE1BEE7.toInt(),
    0xFFF8BBD0.toInt(),
    0xFFFF8A80.toInt(),
)

internal fun rgb(red: Int, green: Int, blue: Int): Int =
    OPAQUE or (red.coerceIn(0, CHANNEL_MAX) shl RED_SHIFT) or
        (green.coerceIn(0, CHANNEL_MAX) shl GREEN_SHIFT) or blue.coerceIn(0, CHANNEL_MAX)

internal fun Int.red(): Int = (this shr RED_SHIFT) and CHANNEL_MAX

internal fun Int.green(): Int = (this shr GREEN_SHIFT) and CHANNEL_MAX

internal fun Int.blue(): Int = this and CHANNEL_MAX

/** `r,g,b`, the argument of the catalogue's `rgb` verb. */
internal fun Int.rgbArg(): String = "${red()},${green()},${blue()}"
