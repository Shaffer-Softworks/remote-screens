package tech.shaffersoftworks.remotescreens.server.render.theme

import kotlin.math.pow

/** The contrast that words need to be easy to read, by WCAG's level AA. */
internal const val WORDS_CONTRAST = 4.5

/** The least for icons, large words, and words that are meant to look switched off. */
internal const val FAINT_CONTRAST = 3.0

/** WCAG's formula: sRGB made linear, its weights per channel, and the light that every screen reflects. */
private const val LINEAR_BELOW = 0.04045
private const val LINEAR_DIVISOR = 12.92
private const val CURVE_OFFSET = 0.055
private const val CURVE_POWER = 2.4
private const val RED_WEIGHT = 0.2126
private const val GREEN_WEIGHT = 0.7152
private const val BLUE_WEIGHT = 0.0722
private const val REFLECTED_LIGHT = 0.05

private const val CHANNEL_MAX = 255.0
private const val CHANNEL_BITS = 0xFF
private const val SHIFT_ALPHA = 24
private const val SHIFT_RED = 16
private const val SHIFT_GREEN = 8

private const val LIFT_STEPS = 16

private fun linear(argb: Int, shift: Int): Double {
    val channel = ((argb shr shift) and CHANNEL_BITS) / CHANNEL_MAX

    return if (channel <= LINEAR_BELOW) {
        channel / LINEAR_DIVISOR
    } else {
        ((channel + CURVE_OFFSET) / (1 + CURVE_OFFSET)).pow(CURVE_POWER)
    }
}

private fun lightOf(argb: Int): Double = RED_WEIGHT * linear(argb = argb, shift = SHIFT_RED) +
    GREEN_WEIGHT * linear(argb = argb, shift = SHIFT_GREEN) +
    BLUE_WEIGHT * linear(argb = argb, shift = 0)

/** How far two opaque colours stand apart, from 1 (the same) to 21 (black on white). */
internal fun contrastOf(first: Int, second: Int): Double {
    val firstLight = lightOf(first) + REFLECTED_LIGHT
    val secondLight = lightOf(second) + REFLECTED_LIGHT

    return maxOf(firstLight, secondLight) / minOf(firstLight, secondLight)
}

/**
 * The ink for words on [fill]: [preferred] when it reads well there, else the clearest of the theme's inks. What is
 * behind a see-through fill is not known here, so that keeps [preferred].
 */
internal fun Palette.inkOn(fill: Int, preferred: Int): Int {
    if (fill ushr SHIFT_ALPHA != CHANNEL_BITS || contrastOf(preferred, fill) >= WORDS_CONTRAST) return preferred

    return listOf(preferred, get(Role.INK), get(Role.INK_DARK), get(Role.KEY_ON_INK))
        .maxBy { contrastOf(it, fill) }
}

/** [ink], moved towards [Role.INK] no further than it takes to stand out by [least] from all of [fills]. */
internal fun Palette.lifted(ink: Int, fills: List<Int>, least: Double): Int {
    val strongest = get(Role.INK)

    return (0..LIFT_STEPS)
        .map { step -> blend(from = ink, to = strongest, share = step.toFloat() / LIFT_STEPS) }
        .firstOrNull { argb -> fills.all { contrastOf(argb, it) >= least } }
        ?: strongest
}

private fun blend(from: Int, to: Int, share: Float): Int =
    listOf(SHIFT_ALPHA, SHIFT_RED, SHIFT_GREEN, 0).fold(0) { argb, shift ->
        val start = (from ushr shift) and CHANNEL_BITS
        val end = (to ushr shift) and CHANNEL_BITS

        argb or ((start + ((end - start) * share).toInt()) shl shift)
    }
