package tech.shaffersoftworks.remotescreens.server.render.panels.music

import tech.shaffersoftworks.remotescreens.server.render.theme.PanelStyle
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import kotlin.math.max

/**
 * Same rectangles as the wide Music Assistant page: now playing over Browse on the left,
 * Search / Queue filling the right. Sizes are explicit so the search field lands in that column.
 */
internal data class MusicFrame(
    val pad: Float,
    val colW: Float,
    val innerH: Float,
    val sectionGap: Float,
    val columnGap: Float,
    val art: Float,
    val progressW: Float,
    val search: SearchSlot,
    val browseList: Float,
    val queueList: Float,
)

internal fun musicFrame(box: TileBox, panels: PanelStyle?): MusicFrame {
    val pad = MusicMetrics.PAD_DP
    val bottom = MusicMetrics.BOTTOM_PAD_DP
    val columnGap = MusicMetrics.COLUMN_GAP_DP
    val sectionGap = MusicMetrics.SECTION_GAP_DP
    val cardPad = MusicMetrics.CARD_PAD_DP
    val innerW = (box.w - pad * 2f).coerceAtLeast(1f)
    val innerH = (box.h - pad - bottom).coerceAtLeast(1f)
    val colW = ((innerW - columnGap) / 2f).coerceAtLeast(1f)

    val art = if (panels == null) {
        MusicMetrics.ART_DP
    } else {
        (colW * MusicMetrics.PANEL_ART_SHARE).coerceIn(MusicMetrics.ART_DP, MusicMetrics.PANEL_ART_DP)
    }

    val playDp = if (panels == null) MusicMetrics.TRANSPORT_DP else MusicMetrics.PANEL_PLAY_DP

    val progressW = (
        colW - cardPad * 2f - art - columnGap
        ).coerceAtLeast(MusicMetrics.PROGRESS_BAR_MIN_W_DP)

    val searchChrome = cardPad * 2f + MusicMetrics.SEGMENT_H_DP + MusicMetrics.LISTEN_SEGMENT_GAP_DP
    val line = MusicMetrics.TEXT_LINE_FACTOR

    val nowCard = nowPlayingHeight(art = art, playDp = playDp)

    val browseHeader = Type.TITLE * line +
        MusicMetrics.BROWSE_TITLE_GAP_DP +
        MusicMetrics.CHIP_H_DP +
        MusicMetrics.CHIP_GAP_DP

    val browseList = (
        innerH - nowCard - sectionGap - cardPad * 2f - browseHeader - MusicMetrics.LIST_SHORTFALL_DP
        ).coerceAtLeast(MusicMetrics.ROW_H_DP)

    val queueList = (
        innerH - cardPad * 2f -
            MusicMetrics.SEGMENT_H_DP - MusicMetrics.LISTEN_SEGMENT_GAP_DP -
            MusicMetrics.CHIP_H_DP - MusicMetrics.CHIP_GAP_DP -
            MusicMetrics.LIST_SHORTFALL_DP
        ).coerceAtLeast(MusicMetrics.ROW_H_DP)

    val search = SearchSlot(
        xDp = box.x + pad + colW + columnGap + cardPad,
        yDp = box.y + pad + cardPad + MusicMetrics.SEGMENT_H_DP + MusicMetrics.LISTEN_SEGMENT_GAP_DP,
        widthDp = (colW - cardPad * 2f).coerceAtLeast(1f),
        heightDp = (innerH - searchChrome).coerceAtLeast(1f),
    )

    return MusicFrame(
        pad = pad,
        colW = colW,
        innerH = innerH,
        sectionGap = sectionGap,
        columnGap = columnGap,
        art = art,
        progressW = progressW,
        search = search,
        browseList = browseList,
        queueList = queueList,
    )
}

internal data class SearchSlot(
    val xDp: Float,
    val yDp: Float,
    val widthDp: Float,
    val heightDp: Float,
)

/** The now-playing card hugs its content: the art, or the words, progress and keys beside it if they are taller. */
private fun nowPlayingHeight(art: Float, playDp: Float): Float {
    val line = MusicMetrics.TEXT_LINE_FACTOR

    val nowMeta = Type.TITLE * line +
        Type.BODY * line +
        Type.CAPTION * line +
        MusicMetrics.CHIP_GAP_DP +
        Type.CAPTION * line +
        MusicMetrics.PROGRESS_TIME_GAP_DP +
        MusicMetrics.PROGRESS_H_DP +
        MusicMetrics.CHIP_GAP_DP +
        playDp

    return max(art, nowMeta) + MusicMetrics.CARD_PAD_DP * 2f
}
