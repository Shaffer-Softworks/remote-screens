package tech.shaffersoftworks.remotescreens.server.render.theme

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain

/**
 * The colours of the screens, by what they are for. Code asks for a role, never for a hex value; the values come from
 * the screen's theme (see [Themes]); hex colours live in Color.kt ([ThemesTest]).
 *
 * How the colours combine on a tile:
 * - Roles paint the theme: page, cards, ink, keys, status colours. Lettering always uses the role.
 * - A tile's accent is a [Pastel] (its own, or [Pastel.forDomain]), or a `#hex` the tile names. It lights the icon,
 *   the header line and the badge while the entity is on; off, the icon is [INK_DIM] and the line [ACCENT_SOFT].
 * - When the tile names a colour, its surfaces follow it too (`DocContext.withTileAccent`): [PAGE], [HOME] and
 *   [ACCENT] become that colour, [STRIP] and [ACCENT_DARK] a darker shade ([darkenAccent]), and [ACCENT_SOFT] and
 *   the off header line a lighter one ([softenAccent]).
 */
enum class Role {
    PAGE,
    CARD,
    CARD_HEADER,
    CARD_EDGE,
    HEADER,
    HEADER_DARK,
    NAV,
    NAV_ON,
    NAV_LINE,
    INK,
    INK_SOFT,
    INK_DIM,
    INK_FAINT,
    /** Ink drawn on [INK], such as the words of a lit white key. */
    INK_DARK,
    DIVIDER,
    TRACK,
    ACCENT,
    ACCENT_DARK,
    ACCENT_SOFT,
    BLUE,
    HOME,
    HOME_STRIP,
    WEATHER_TITLE,
    STRIP,
    OK,
    WARN,
    DANGER,
    SCRIM,
    KEY,
    KEY_ON,
    KEY_ON_INK,
    ;

    /** The name layouts and custom themes use: `card_header`. */
    val key: String get() = name.lowercase()

    companion object {
        /** The role named [key], in any case; null for an unknown name. */
        fun of(key: String?): Role? = entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
    }
}

/** The accent a tile lights up in when it is on. Keys are stored in layouts: never rename one. */
enum class Pastel(val key: String) {
    YELLOW("yellow"),
    ORANGE("orange"),
    RED("red"),
    PINK("pink"),
    PURPLE("purple"),
    BLUE("blue"),
    TEAL("teal"),
    GREEN("green"),
    GREY("grey"),
    ;

    companion object {
        /** The pastel stored as [key]; null for an unknown key, which callers treat as a `#hex` or a fallback. */
        fun of(key: String?): Pastel? = entries.firstOrNull { it.key == key }

        /** The colour a domain wears when the tile names none, as Home Assistant's own state colours lean. */
        fun forDomain(domain: String?): Pastel = when (domain) {
            Domain.LIGHT.value -> YELLOW
            Domain.SWITCH.value, Domain.INPUT_BOOLEAN.value -> ORANGE
            Domain.FAN.value, Domain.CLIMATE.value -> TEAL
            Domain.COVER.value -> PURPLE
            Domain.MEDIA_PLAYER.value -> PINK
            Domain.LOCK.value, Domain.ALARM_PANEL.value -> GREEN
            Domain.SCENE.value, Domain.SCRIPT.value, Domain.BUTTON.value -> PURPLE
            Domain.VACUUM.value -> TEAL
            else -> TEAL
        }
    }
}

/**
 * How a theme draws its cards and panels beyond their colours. A theme without one keeps the square-ish RPI cards, so
 * their documents stay as they are.
 */
data class PanelStyle(
    /** The corner of a card or panel, in dp. */
    val cornerDp: Float = 16f,
    /** The line around a card or panel in [Role.CARD_EDGE], in dp. */
    val borderDp: Float = 1f,
    /** What fills a chosen tab or option and the play key, and the ink on it. */
    val fill: Role = Role.ACCENT_DARK,
    val fillInk: Role = Role.INK,
)

/** Every role and pastel of one theme, as ARGB, and its [PanelStyle] if it has one. */
class Palette(private val roles: IntArray, private val pastels: IntArray, val panels: PanelStyle? = null) {
    init {
        require(roles.size == Role.entries.size && pastels.size == Pastel.entries.size)
    }

    /** The role's ARGB. */
    operator fun get(r: Role): Int = roles[r.ordinal]
    /** The pastel's ARGB. */
    operator fun get(p: Pastel): Int = pastels[p.ordinal]

    /** Whether the page is dark, so pictures such as the map pick a matching style. */
    val dark: Boolean get() = luminance(get(Role.PAGE)) < 0.5f

    /** This palette with the given roles and pastels replaced; the rest, and the panel style, stay. */
    fun with(roles: Map<Role, Int>, pastels: Map<Pastel, Int>): Palette = Palette(
        IntArray(this.roles.size) { i -> roles[Role.entries[i]] ?: this.roles[i] },
        IntArray(this.pastels.size) { i -> pastels[Pastel.entries[i]] ?: this.pastels[i] },
        panels,
    )

    /** This palette drawing its cards and panels as [style] says. */
    fun styled(style: PanelStyle): Palette = Palette(roles, pastels, style)

    private fun luminance(argb: Int): Float {
        val r = (argb shr RED_SHIFT) and CHANNEL_MASK
        val g = (argb shr GREEN_SHIFT) and CHANNEL_MASK
        val b = argb and CHANNEL_MASK

        return (RED_LUMA * r + GREEN_LUMA * g + BLUE_LUMA * b) / CHANNEL_MASK
    }

    private companion object {
        const val RED_SHIFT = 16
        const val GREEN_SHIFT = 8
        const val CHANNEL_MASK = 0xFF

        /** ITU-R BT.601 luma weights. */
        const val RED_LUMA = 0.299f
        const val GREEN_LUMA = 0.587f
        const val BLUE_LUMA = 0.114f
    }
}

/** dp to the pixels of one device. Documents are built for the device that shows them. */
class Units(val density: Float) {
    /** [dp] in this device's pixels. */
    fun px(dp: Float): Float = dp * density

    /** [dp] in this device's pixels. */
    fun px(dp: Int): Float = dp * density

    /** Text size [sp] in pixels; scaled by density alone, so the tablet's font scale does not apply. */
    fun sp(sp: Float): Float = sp * density
}
