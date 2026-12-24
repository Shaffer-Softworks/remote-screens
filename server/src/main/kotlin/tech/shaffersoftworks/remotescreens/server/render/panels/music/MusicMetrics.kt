package tech.shaffersoftworks.remotescreens.server.render.panels.music

/** Layout metrics for the Music Assistant full page (RPI MusicAssistantScreen proportions). */
internal object MusicMetrics {
    const val BASE_W = 900f
    const val BASE_H = 600f
    const val PAD_DP = 16f
    /** Gap between the music cards and the navigation bar. Side inset stays [PAD_DP]. */
    const val BOTTOM_PAD_DP = 16f
    const val CARD_PAD_DP = 14f
    const val CARD_CORNER_DP = 12f
    const val COLUMN_GAP_DP = 16f
    const val SECTION_GAP_DP = 14f
    const val ROW_GAP_DP = 6f
    const val CHIP_GAP_DP = 6f
    /** Album art on the now-playing card (RPI `NowPlayingSection`). */
    const val ART_DP = 120f
    /** With a panel style: larger art, up to a share of the column so the words beside it keep their room. */
    const val PANEL_ART_DP = 160f
    const val PANEL_ART_SHARE = 0.4f
    /** With a panel style: the filled play key, and the inset of the chosen tab in its track. */
    const val PANEL_PLAY_DP = 52f
    const val PANEL_SEGMENT_INSET_DP = 3f
    const val TRANSPORT_DP = 40f
    const val TRANSPORT_ICON_DP = 24f
    const val ART_CORNER_DP = 8f
    const val THUMB_DP = 40f
    const val THUMB_CORNER_DP = 8f
    const val CHIP_H_DP = 36f
    const val ROW_H_DP = 52f
    const val SEGMENT_H_DP = 40f
    const val PROGRESS_H_DP = 4f
    const val PROGRESS_STEPS = 40
    const val TIME_GAP_DP = 8f
    const val MAX_BROWSE_ROWS = 40
    const val MAX_QUEUE_ROWS = 30
    const val CARD_FILL_ALPHA = 0.18f
    const val NOW_PLAYING_FILL_ALPHA = 0.22f
    const val ROW_CURRENT_ALPHA = 0.24f
    const val ROW_OTHER_ALPHA = 0.14f
    const val SECONDS_PER_MINUTE = 60
    /** Minimum now-playing progress track when the meta column is tight. */
    const val PROGRESS_BAR_MIN_W_DP = 120f
    const val PROGRESS_TIME_GAP_DP = 4f
    const val BROWSE_TITLE_GAP_DP = 10f
    const val LISTEN_SEGMENT_GAP_DP = 10f
    /**
     * Font box over the sp size. The now-playing card hugs its text, so the browse list height
     * is the column minus this estimate. High keeps the last row inside the card.
     */
    const val TEXT_LINE_FACTOR = 1.25f
    /** Taken off a scrolling list so its last row stops inside the card padding. */
    const val LIST_SHORTFALL_DP = 0f
    const val ROW_CORNER_DP = 10f
    const val ROW_PAD_H_DP = 8f
    const val ROW_PAD_V_DP = 6f
    const val ROW_THUMB_GAP_DP = 10f
    const val ALPHA_BYTE_MAX = 255f
    const val RGB_MASK = 0x00FFFFFF.toInt()
    const val ALPHA_SHIFT = 24
}
