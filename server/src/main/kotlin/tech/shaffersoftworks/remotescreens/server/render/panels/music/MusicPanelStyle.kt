@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.panels.music

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicUiState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.theme.PanelStyle
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.panelCornerDp
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.withPanelBorder
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb

internal val LISTEN_MODES = listOf(
    MusicUiState.LISTEN_SEARCH to "Search",
    MusicUiState.LISTEN_QUEUE to "Queue",
)

/** The play key's box: bare at [hitDp], or a larger filled circle in a theme with a panel style. */
internal fun DocContext.playKey(hitDp: Float): Modifier {
    val style = palette.panels ?: return Modifier.size(units.px(hitDp), units.px(hitDp))
    val size = MusicMetrics.PANEL_PLAY_DP

    return Modifier.size(units.px(size), units.px(size)).clip(rounded(size / 2f)).background(role(style.fill))
}

/** [modifier] as one of the page's cards: a faint wash of [plainAlpha], or a solid, edged panel in a panel style. */
internal fun DocContext.musicCard(modifier: Modifier, plainAlpha: Float): Modifier {
    val clipped = modifier.clip(rounded(panelCornerDp(MusicMetrics.CARD_CORNER_DP)))

    return if (palette.panels == null) {
        clipped.background(constantColor(withAlpha(roleArgb(Role.CARD), plainAlpha)))
    } else {
        withPanelBorder(clipped.background(role(Role.CARD)))
    }
}

/** Search and Queue as one segmented control: a recessed track with the chosen half filled. */
internal fun DocContext.listenSegments(tileId: String, ui: MusicUiState, style: PanelStyle) {
    val inset = MusicMetrics.PANEL_SEGMENT_INSET_DP
    val segmentH = MusicMetrics.SEGMENT_H_DP - 2 * inset

    rcScope.Row(
        Modifier.fillMaxWidth().height(units.px(MusicMetrics.SEGMENT_H_DP))
            .clip(rounded(MusicMetrics.SEGMENT_H_DP / 2f))
            .background(role(Role.TRACK))
            .padding(units.px(inset)),
    ) {
        val doc = this@listenSegments

        for ((mode, label) in LISTEN_MODES) {
            val selected = ui.listenMode == mode

            doc.key(
                ref = ActionRef(tile = tileId, verb = Verb.LISTEN_MODE, arg = mode),
                text = label,
                bg = doc.role(if (selected) style.fill else Role.TRACK),
                ink = doc.role(if (selected) style.fillInk else Role.INK_SOFT),
                heightDp = segmentH,
                modifier = Modifier.horizontalWeight(1f),
                round = true,
            )
        }
    }
}

/** ARGB from a theme role, for alpha fills. */
internal fun DocContext.roleArgb(role: Role): Int = palette[role]

internal fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * MusicMetrics.ALPHA_BYTE_MAX).toInt()

    return (argb and MusicMetrics.RGB_MASK) or (a shl MusicMetrics.ALPHA_SHIFT)
}
