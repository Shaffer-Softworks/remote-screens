@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.media

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.size
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded

/** The most pixels across. The add-on keeps four bytes for each, and sends two of them to the panel's board. */
private const val MAX_PX = 240f

/** Less than this above the title is not worth its place, so the art goes beside it, in a small size. */
private const val LEAST_ABOVE_DP = 96f
private const val BESIDE_DP = 64f
private const val LINE_RATIO = 1.2f
private const val ICON_RATIO = 0.4f

/** Album art on an ESP32 panel: how large, and whether it is above the title or beside it. */
internal data class PanelMediaArt(val sizeDp: Float, val isAbove: Boolean)

/**
 * The album art that a panel's card has room for with the title and the keys still in sight, or null for none: on a
 * tablet, on a panel that draws no pictures, and while the player has no art.
 */
internal fun DocContext.panelMediaArt(entityId: String, entityState: EntityState?): PanelMediaArt? {
    val bodyHeight = cardSizes.panelHeight.takeIf { capabilities.panelPictures } ?: return null

    rebuildWhenChanged(entityId) { (it?.common?.entityPicture != null).toString() }

    return entityState?.common?.entityPicture?.let { artWithin(bodyHeight) }
}

private fun DocContext.artWithin(bodyHeight: Float): PanelMediaArt {
    val words = (Type.HEADLINE + Type.BODY) * LINE_RATIO
    val room = bodyHeight - words - 2 * CardChrome.HEADER_GAP_DP - cardSizes.playKey
    val isAbove = room >= LEAST_ABOVE_DP

    return PanelMediaArt(
        sizeDp = if (isAbove) minOf(room, MAX_PX / units.density) else BESIDE_DP,
        isAbove = isAbove,
    )
}

/** The art, over a note that shows until it is there, or when it can't be read. */
internal fun DocContext.panelArtwork(entityId: String, sizeDp: Float) {
    val sizePx = units.px(sizeDp)

    rcScope.Box(
        modifier = Modifier.size(sizePx, sizePx)
            .clip(rounded(CardChrome.PANEL_CORNER_DP))
            .background(role(Role.TRACK)),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@panelArtwork

        doc.icon(name = "music", sizeDp = sizeDp * ICON_RATIO, color = doc.role(Role.INK_DIM))

        Image(
            image = doc.image(name = artworkName(entityId), width = sizePx.toInt(), height = sizePx.toInt()),
            modifier = Modifier.size(sizePx, sizePx),
            contentScale = RcContentScale.Crop,
        )
    }
}
