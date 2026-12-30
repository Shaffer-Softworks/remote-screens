package tech.shaffersoftworks.remotescreens.server.render.widgets

import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.theme.FAINT_CONTRAST
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.WORDS_CONTRAST
import tech.shaffersoftworks.remotescreens.server.render.theme.inkOn
import tech.shaffersoftworks.remotescreens.server.render.theme.lifted

/**
 * [role] as the ARGB of small words on the page and its cards. An ESP32 panel is small and has a plain screen, so
 * there the dim inks are lifted until they read well. A tablet keeps the theme's own colour.
 */
internal fun DocContext.labelInk(role: Role): Int {
    if (!capabilities.panel) return palette[role]

    return palette.lifted(
        ink = palette[role],
        fills = listOf(palette[Role.CARD], palette[Role.PAGE]),
        least = if (role == Role.INK_FAINT) FAINT_CONTRAST else WORDS_CONTRAST,
    )
}

/** The ink on a lit [fill]: [preferred], or on an ESP32 panel one that reads well there. Both are ARGB. */
internal fun DocContext.litInk(fill: Int, preferred: Int = palette[Role.INK]): Int =
    if (capabilities.panel) palette.inkOn(fill = fill, preferred = preferred) else preferred
