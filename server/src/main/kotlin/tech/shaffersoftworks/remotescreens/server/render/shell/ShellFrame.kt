package tech.shaffersoftworks.remotescreens.server.render.shell

import tech.shaffersoftworks.remotescreens.shared.Screen

/** Where a shell's page content sits, in dp. The chrome occupies the rest. */
internal data class ShellFrame(
    val contentX: Float,
    val contentY: Float,
    val contentW: Float,
    val contentH: Float,
)

internal object ShellMetrics {
    const val HEADER_DP = 56f
    const val RAIL_DP = 72f
    const val PAD_DP = 12f
    const val GAP_DP = 10f
    const val CORNER_DP = 16f
    const val ICON_DP = 26f
    const val HEADER_ICON_DP = 40f
    const val TOP_SHARE = 0.42f
    const val ROOMS_SHARE = 0.28f
    const val HERO_SHARE = 0.58f
    const val MAX_ROOMS = 6
    const val MAX_DESTINATIONS = 8
    const val DESTINATION_COLUMNS = 4
    const val DESTINATION_ROWS = 2
    const val BOARD_SIDE_SLICES = 4
    const val DASHBOARD_CARDS = 3
    const val CAMERA_REFRESH_S = 30
    const val LABEL_GAP_DP = 5f
}

internal fun shellFrame(shell: String, widthDp: Float, heightDp: Float): ShellFrame = when (shell) {
    Screen.DASHBOARD -> ShellFrame(
        contentX = ShellMetrics.RAIL_DP,
        contentY = 0f,
        contentW = widthDp - ShellMetrics.RAIL_DP,
        contentH = heightDp,
    )
    else -> ShellFrame(
        contentX = 0f,
        contentY = ShellMetrics.HEADER_DP,
        contentW = widthDp,
        contentH = heightDp - ShellMetrics.HEADER_DP,
    )
}
