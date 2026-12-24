@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.widgets

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcBorderShape
import androidx.compose.remote.creation.dsl.border
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.theme.Role

/** The corner of a card or panel: the theme's panel style's, or [plainDp] for a theme without one. */
internal fun DocContext.panelCornerDp(plainDp: Float): Float = palette.panels?.cornerDp ?: plainDp

/** [modifier] with the panel style's thin line around it; unchanged for a theme without one. */
internal fun DocContext.withPanelBorder(modifier: Modifier): Modifier {
    val style = palette.panels ?: return modifier

    return modifier.border(
        width = units.px(style.borderDp),
        roundedCorner = units.px(style.cornerDp),
        color = role(Role.CARD_EDGE),
        shape = RcBorderShape.RoundedRectangle,
    )
}
