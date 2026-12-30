package tech.shaffersoftworks.remotescreens.server.render.cards

import tech.shaffersoftworks.remotescreens.server.render.widgets.Type

private const val SMALL_GLASS_PX = 300
private const val MEDIUM_GLASS_PX = 600
private const val MEDIUM_GLASS_DENSITY = 1.2f
private const val LARGE_GLASS_DENSITY = 1.5f
private const val COMPACT_BELOW_DP = 440f

/** The sizes, in dp, that the parts of a card take from the glass they are on. */
internal data class CardSizes(
    /** The large round on/off key, and the icon in it. */
    val toggle: Float,
    val toggleIcon: Float,
    val levelBar: Float,
    /** A key with a word that shares its row with others, such as Open, Stop and Close. */
    val actionKey: Float,
    /** The − and + keys, also of a number, whose keys are a little smaller on a tablet. */
    val stepperKey: Float,
    val numberKey: Float,
    val keypadKey: Float,
    val mediaKey: Float,
    val playKey: Float,
    /** The text of a value that the card is about, such as a temperature. */
    val display: Float,
    /** The space above the heading of a section. */
    val sectionGap: Float,
    /**
     * How wide the body is on an ESP32 panel, or null on a tablet. A panel has no flow, so with a width the keys are
     * laid out in rows here, as many beside each other as fit.
     */
    val panelWidth: Float? = null,
    /** How much of the body's height a panel shows at once, or null on a tablet. */
    val panelHeight: Float? = null,
    /** Whether the card leaves out what a small panel has no room for. */
    val isCompact: Boolean = false,
) {
    companion object {
        /** Every tablet's, whatever its size. */
        val TABLET = CardSizes(
            toggle = 132f,
            toggleIcon = 64f,
            levelBar = 52f,
            actionKey = 56f,
            stepperKey = 72f,
            numberKey = 64f,
            keypadKey = 60f,
            mediaKey = 60f,
            playKey = 80f,
            display = Type.DISPLAY,
            sectionGap = 18f,
        )

        private val COMPACT = CardSizes(
            toggle = 92f,
            toggleIcon = 46f,
            levelBar = 44f,
            actionKey = 56f,
            stepperKey = 56f,
            numberKey = 56f,
            keypadKey = 42f,
            mediaKey = 52f,
            playKey = 64f,
            display = 34f,
            sectionGap = 12f,
            isCompact = true,
        )

        /** For a panel's glass of [widthDp] by [heightDp], with [bodyWidthDp] by [bodyHeightDp] for the card's body. */
        fun panel(widthDp: Float, heightDp: Float, bodyWidthDp: Float, bodyHeightDp: Float): CardSizes {
            val sizes = if (minOf(widthDp, heightDp) < COMPACT_BELOW_DP && widthDp < COMPACT_BELOW_DP) {
                COMPACT
            } else {
                TABLET
            }

            return sizes.copy(panelWidth = bodyWidthDp, panelHeight = bodyHeightDp)
        }

        /**
         * How many pixels of a panel's glass a card takes for one dp. A panel reports no density of its own. The larger
         * ones have finer pixels, so a key of the same number of pixels would be too small for a finger.
         */
        fun panelDensity(widthPx: Int, heightPx: Int): Float = when {
            minOf(widthPx, heightPx) < SMALL_GLASS_PX -> 1f
            minOf(widthPx, heightPx) < MEDIUM_GLASS_PX -> MEDIUM_GLASS_DENSITY
            else -> LARGE_GLASS_DENSITY
        }
    }
}
