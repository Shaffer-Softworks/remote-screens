package tech.shaffersoftworks.remotescreens.server.render.theme

import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.shared.Theme
import java.util.Locale

private const val OPAQUE_ALPHA = 0xFF
private const val OPAQUE_ARGB_PREFIX = 0xFF000000L
private const val RGB_MASK = 0xFFFFFF
private const val ARGB_MASK = 0xFFFFFFFFL
private const val HEX_RGB_LENGTH = 7
private const val ALPHA_SHIFT = 24
private const val HEX_RADIX = 16

/**
 * The built-in themes and the custom ones laid over them.
 * Hex colour values live in Color.kt (see [ThemesTest]).
 *
 * A custom theme starts from a built-in base and replaces only the roles and pastels it sets. Each screen names a day
 * theme and a dark one: it wears the dark one in dark mode, or at night when its night window is set to go dark
 * (`ScreenSettings.isDarkAt`). The session checks every minute and rebuilds every document when that changes.
 */
object Themes {
    const val DEFAULT = "rpi"

    /** The RPI wall panel's dark greys, teal and blue. */
    val RPI: Palette = palette(
        roles = mapOf(
            Role.PAGE to Rpi.Page,
            Role.CARD to Rpi.Card,
            Role.CARD_HEADER to Rpi.CardHeader,
            Role.CARD_EDGE to Rpi.CardEdge,
            Role.HEADER to Rpi.Header,
            Role.HEADER_DARK to Rpi.HeaderDark,
            Role.NAV to Rpi.Nav,
            Role.NAV_ON to Rpi.NavOn,
            Role.NAV_LINE to Rpi.NavLine,
            Role.INK to Rpi.Ink,
            Role.INK_SOFT to Rpi.InkSoft,
            Role.INK_DIM to Rpi.InkDim,
            Role.INK_FAINT to Rpi.InkFaint,
            Role.INK_DARK to Rpi.InkDark,
            Role.DIVIDER to Rpi.Divider,
            Role.TRACK to Rpi.Track,
            Role.ACCENT to Rpi.Accent,
            Role.ACCENT_DARK to Rpi.AccentDark,
            Role.ACCENT_SOFT to Rpi.AccentSoft,
            Role.BLUE to Rpi.Blue,
            Role.HOME to Rpi.Home,
            Role.HOME_STRIP to Rpi.HomeStrip,
            Role.WEATHER_TITLE to Rpi.WeatherTitle,
            Role.STRIP to Rpi.Strip,
            Role.OK to Rpi.Ok,
            Role.WARN to Rpi.Warn,
            Role.DANGER to Rpi.Danger,
            Role.SCRIM to Rpi.Scrim,
            Role.KEY to Rpi.Key,
            Role.KEY_ON to Rpi.KeyOn,
            Role.KEY_ON_INK to Rpi.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to Rpi.PastelYellow,
            Pastel.ORANGE to Rpi.PastelOrange,
            Pastel.RED to Rpi.PastelRed,
            Pastel.PINK to Rpi.PastelPink,
            Pastel.PURPLE to Rpi.PastelPurple,
            Pastel.BLUE to Rpi.PastelBlue,
            Pastel.TEAL to Rpi.PastelTeal,
            Pastel.GREEN to Rpi.PastelGreen,
            Pastel.GREY to Rpi.PastelGrey,
        ),
    )

    /** Warm light greys and white cards with dark ink; deeper accents so they read on white. */
    val LIGHT: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to Light.Page,
            Role.CARD to Light.Card,
            Role.CARD_HEADER to Light.CardHeader,
            Role.CARD_EDGE to Light.CardEdge,
            Role.HEADER to Light.Header,
            Role.HEADER_DARK to Light.HeaderDark,
            Role.NAV to Light.Nav,
            Role.NAV_ON to Light.NavOn,
            Role.NAV_LINE to Light.NavLine,
            Role.INK to Light.Ink,
            Role.INK_SOFT to Light.InkSoft,
            Role.INK_DIM to Light.InkDim,
            Role.INK_FAINT to Light.InkFaint,
            Role.INK_DARK to Light.InkDark,
            Role.DIVIDER to Light.Divider,
            Role.TRACK to Light.Track,
            Role.ACCENT to Light.Accent,
            Role.ACCENT_DARK to Light.AccentDark,
            Role.ACCENT_SOFT to Light.AccentSoft,
            Role.BLUE to Light.Blue,
            Role.HOME to Light.Home,
            Role.HOME_STRIP to Light.HomeStrip,
            Role.WEATHER_TITLE to Light.WeatherTitle,
            Role.STRIP to Light.Strip,
            Role.OK to Light.Ok,
            Role.WARN to Light.Warn,
            Role.DANGER to Light.Danger,
            Role.SCRIM to Light.Scrim,
            Role.KEY to Light.Key,
            Role.KEY_ON to Light.KeyOn,
            Role.KEY_ON_INK to Light.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to Light.PastelYellow,
            Pastel.ORANGE to Light.PastelOrange,
            Pastel.RED to Light.PastelRed,
            Pastel.PINK to Light.PastelPink,
            Pastel.PURPLE to Light.PastelPurple,
            Pastel.BLUE to Light.PastelBlue,
            Pastel.TEAL to Light.PastelTeal,
            Pastel.GREEN to Light.PastelGreen,
            Pastel.GREY to Light.PastelGrey,
        ),
    )

    /** RPI on true black, so an OLED panel lights only what is drawn. */
    val OLED: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to Oled.Page,
            Role.CARD to Oled.Card,
            Role.CARD_HEADER to Oled.CardHeader,
            Role.CARD_EDGE to Oled.CardEdge,
            Role.HEADER to Oled.Header,
            Role.HEADER_DARK to Oled.HeaderDark,
            Role.NAV to Oled.Nav,
            Role.DIVIDER to Oled.Divider,
            Role.TRACK to Oled.Track,
            Role.STRIP to Oled.Strip,
            Role.KEY to Oled.Key,
            Role.INK_FAINT to Oled.InkFaint,
        ),
        pastels = emptyMap(),
    )

    /** Black and white with saturated accents, for reading across a room. */
    val CONTRAST: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to Contrast.Page,
            Role.CARD to Contrast.Card,
            Role.CARD_HEADER to Contrast.CardHeader,
            Role.CARD_EDGE to Contrast.CardEdge,
            Role.HEADER to Contrast.Header,
            Role.HEADER_DARK to Contrast.HeaderDark,
            Role.NAV to Contrast.Nav,
            Role.NAV_ON to Contrast.NavOn,
            Role.NAV_LINE to Contrast.NavLine,
            Role.INK to Contrast.Ink,
            Role.INK_SOFT to Contrast.InkSoft,
            Role.INK_DIM to Contrast.InkDim,
            Role.INK_FAINT to Contrast.InkFaint,
            Role.DIVIDER to Contrast.Divider,
            Role.TRACK to Contrast.Track,
            Role.ACCENT to Contrast.Accent,
            Role.ACCENT_DARK to Contrast.AccentDark,
            Role.ACCENT_SOFT to Contrast.AccentSoft,
            Role.BLUE to Contrast.Blue,
            Role.HOME to Contrast.Home,
            Role.OK to Contrast.Ok,
            Role.WARN to Contrast.Warn,
            Role.DANGER to Contrast.Danger,
            Role.KEY to Contrast.Key,
            Role.KEY_ON to Contrast.KeyOn,
            Role.KEY_ON_INK to Contrast.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to Contrast.PastelYellow,
            Pastel.ORANGE to Contrast.PastelOrange,
            Pastel.RED to Contrast.PastelRed,
            Pastel.PINK to Contrast.PastelPink,
            Pastel.PURPLE to Contrast.PastelPurple,
            Pastel.BLUE to Contrast.PastelBlue,
            Pastel.TEAL to Contrast.PastelTeal,
            Pastel.GREEN to Contrast.PastelGreen,
            Pastel.GREY to Contrast.PastelGrey,
        ),
    )

    /** Near-black with dark rounded panels, thin edges and teal. */
    val SLATE: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to Slate.Page,
            Role.CARD to Slate.Card,
            Role.CARD_HEADER to Slate.CardHeader,
            Role.CARD_EDGE to Slate.CardEdge,
            Role.HEADER to Slate.Header,
            Role.HEADER_DARK to Slate.HeaderDark,
            Role.NAV to Slate.Nav,
            Role.NAV_ON to Slate.NavOn,
            Role.NAV_LINE to Slate.NavLine,
            Role.INK to Slate.Ink,
            Role.INK_SOFT to Slate.InkSoft,
            Role.INK_DIM to Slate.InkDim,
            Role.INK_FAINT to Slate.InkFaint,
            Role.INK_DARK to Slate.InkDark,
            Role.DIVIDER to Slate.Divider,
            Role.TRACK to Slate.Track,
            Role.ACCENT to Slate.Accent,
            Role.ACCENT_DARK to Slate.AccentDark,
            Role.ACCENT_SOFT to Slate.AccentSoft,
            Role.BLUE to Slate.Blue,
            Role.HOME to Slate.Home,
            Role.HOME_STRIP to Slate.HomeStrip,
            Role.WEATHER_TITLE to Slate.WeatherTitle,
            Role.STRIP to Slate.Strip,
            Role.OK to Slate.Ok,
            Role.WARN to Slate.Warn,
            Role.DANGER to Slate.Danger,
            Role.SCRIM to Slate.Scrim,
            Role.KEY to Slate.Key,
            Role.KEY_ON to Slate.KeyOn,
            Role.KEY_ON_INK to Slate.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to Slate.PastelYellow,
            Pastel.ORANGE to Slate.PastelOrange,
            Pastel.RED to Slate.PastelRed,
            Pastel.PINK to Slate.PastelPink,
            Pastel.PURPLE to Slate.PastelPurple,
            Pastel.BLUE to Slate.PastelBlue,
            Pastel.TEAL to Slate.PastelTeal,
            Pastel.GREEN to Slate.PastelGreen,
            Pastel.GREY to Slate.PastelGrey,
        ),
    ).styled(PanelStyle())

    /** Slate in warm browns with amber; its bright fills take dark ink. */
    val SLATE_AMBER: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to SlateAmber.Page,
            Role.CARD to SlateAmber.Card,
            Role.CARD_HEADER to SlateAmber.CardHeader,
            Role.CARD_EDGE to SlateAmber.CardEdge,
            Role.HEADER to SlateAmber.Header,
            Role.HEADER_DARK to SlateAmber.HeaderDark,
            Role.NAV to SlateAmber.Nav,
            Role.NAV_ON to SlateAmber.NavOn,
            Role.NAV_LINE to SlateAmber.NavLine,
            Role.INK to SlateAmber.Ink,
            Role.INK_SOFT to SlateAmber.InkSoft,
            Role.INK_DIM to SlateAmber.InkDim,
            Role.INK_FAINT to SlateAmber.InkFaint,
            Role.INK_DARK to SlateAmber.InkDark,
            Role.DIVIDER to SlateAmber.Divider,
            Role.TRACK to SlateAmber.Track,
            Role.ACCENT to SlateAmber.Accent,
            Role.ACCENT_DARK to SlateAmber.AccentDark,
            Role.ACCENT_SOFT to SlateAmber.AccentSoft,
            Role.BLUE to SlateAmber.Blue,
            Role.HOME to SlateAmber.Home,
            Role.HOME_STRIP to SlateAmber.HomeStrip,
            Role.WEATHER_TITLE to SlateAmber.WeatherTitle,
            Role.STRIP to SlateAmber.Strip,
            Role.OK to SlateAmber.Ok,
            Role.WARN to SlateAmber.Warn,
            Role.DANGER to SlateAmber.Danger,
            Role.SCRIM to SlateAmber.Scrim,
            Role.KEY to SlateAmber.Key,
            Role.KEY_ON to SlateAmber.KeyOn,
            Role.KEY_ON_INK to SlateAmber.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to SlateAmber.PastelYellow,
            Pastel.ORANGE to SlateAmber.PastelOrange,
            Pastel.RED to SlateAmber.PastelRed,
            Pastel.PINK to SlateAmber.PastelPink,
            Pastel.PURPLE to SlateAmber.PastelPurple,
            Pastel.BLUE to SlateAmber.PastelBlue,
            Pastel.TEAL to SlateAmber.PastelTeal,
            Pastel.GREEN to SlateAmber.PastelGreen,
            Pastel.GREY to SlateAmber.PastelGrey,
        ),
    ).styled(PanelStyle(fill = Role.KEY_ON, fillInk = Role.KEY_ON_INK))

    /** Slate in deep blues with indigo. */
    val SLATE_INDIGO: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to SlateIndigo.Page,
            Role.CARD to SlateIndigo.Card,
            Role.CARD_HEADER to SlateIndigo.CardHeader,
            Role.CARD_EDGE to SlateIndigo.CardEdge,
            Role.HEADER to SlateIndigo.Header,
            Role.HEADER_DARK to SlateIndigo.HeaderDark,
            Role.NAV to SlateIndigo.Nav,
            Role.NAV_ON to SlateIndigo.NavOn,
            Role.NAV_LINE to SlateIndigo.NavLine,
            Role.INK to SlateIndigo.Ink,
            Role.INK_SOFT to SlateIndigo.InkSoft,
            Role.INK_DIM to SlateIndigo.InkDim,
            Role.INK_FAINT to SlateIndigo.InkFaint,
            Role.INK_DARK to SlateIndigo.InkDark,
            Role.DIVIDER to SlateIndigo.Divider,
            Role.TRACK to SlateIndigo.Track,
            Role.ACCENT to SlateIndigo.Accent,
            Role.ACCENT_DARK to SlateIndigo.AccentDark,
            Role.ACCENT_SOFT to SlateIndigo.AccentSoft,
            Role.BLUE to SlateIndigo.Blue,
            Role.HOME to SlateIndigo.Home,
            Role.HOME_STRIP to SlateIndigo.HomeStrip,
            Role.WEATHER_TITLE to SlateIndigo.WeatherTitle,
            Role.STRIP to SlateIndigo.Strip,
            Role.OK to SlateIndigo.Ok,
            Role.WARN to SlateIndigo.Warn,
            Role.DANGER to SlateIndigo.Danger,
            Role.SCRIM to SlateIndigo.Scrim,
            Role.KEY to SlateIndigo.Key,
            Role.KEY_ON to SlateIndigo.KeyOn,
            Role.KEY_ON_INK to SlateIndigo.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to SlateIndigo.PastelYellow,
            Pastel.ORANGE to SlateIndigo.PastelOrange,
            Pastel.RED to SlateIndigo.PastelRed,
            Pastel.PINK to SlateIndigo.PastelPink,
            Pastel.PURPLE to SlateIndigo.PastelPurple,
            Pastel.BLUE to SlateIndigo.PastelBlue,
            Pastel.TEAL to SlateIndigo.PastelTeal,
            Pastel.GREEN to SlateIndigo.PastelGreen,
            Pastel.GREY to SlateIndigo.PastelGrey,
        ),
    ).styled(PanelStyle())

    /** Slate by day: white panels on a cool grey. */
    val SLATE_LIGHT: Palette = RPI.over(
        roles = mapOf(
            Role.PAGE to SlateLight.Page,
            Role.CARD to SlateLight.Card,
            Role.CARD_HEADER to SlateLight.CardHeader,
            Role.CARD_EDGE to SlateLight.CardEdge,
            Role.HEADER to SlateLight.Header,
            Role.HEADER_DARK to SlateLight.HeaderDark,
            Role.NAV to SlateLight.Nav,
            Role.NAV_ON to SlateLight.NavOn,
            Role.NAV_LINE to SlateLight.NavLine,
            Role.INK to SlateLight.Ink,
            Role.INK_SOFT to SlateLight.InkSoft,
            Role.INK_DIM to SlateLight.InkDim,
            Role.INK_FAINT to SlateLight.InkFaint,
            Role.INK_DARK to SlateLight.InkDark,
            Role.DIVIDER to SlateLight.Divider,
            Role.TRACK to SlateLight.Track,
            Role.ACCENT to SlateLight.Accent,
            Role.ACCENT_DARK to SlateLight.AccentDark,
            Role.ACCENT_SOFT to SlateLight.AccentSoft,
            Role.BLUE to SlateLight.Blue,
            Role.HOME to SlateLight.Home,
            Role.HOME_STRIP to SlateLight.HomeStrip,
            Role.WEATHER_TITLE to SlateLight.WeatherTitle,
            Role.STRIP to SlateLight.Strip,
            Role.OK to SlateLight.Ok,
            Role.WARN to SlateLight.Warn,
            Role.DANGER to SlateLight.Danger,
            Role.SCRIM to SlateLight.Scrim,
            Role.KEY to SlateLight.Key,
            Role.KEY_ON to SlateLight.KeyOn,
            Role.KEY_ON_INK to SlateLight.KeyOnInk,
        ),
        pastels = mapOf(
            Pastel.YELLOW to SlateLight.PastelYellow,
            Pastel.ORANGE to SlateLight.PastelOrange,
            Pastel.RED to SlateLight.PastelRed,
            Pastel.PINK to SlateLight.PastelPink,
            Pastel.PURPLE to SlateLight.PastelPurple,
            Pastel.BLUE to SlateLight.PastelBlue,
            Pastel.TEAL to SlateLight.PastelTeal,
            Pastel.GREEN to SlateLight.PastelGreen,
            Pastel.GREY to SlateLight.PastelGrey,
        ),
    ).styled(PanelStyle(fill = Role.KEY_ON, fillInk = Role.KEY_ON_INK))

    /** Built-in id to its name and palette, in the order the editor lists them. */
    val BUILTIN: Map<String, Pair<String, Palette>> = linkedMapOf(
        DEFAULT to ("RPI dark" to RPI),
        "light" to ("Light" to LIGHT),
        "oled" to ("OLED black" to OLED),
        "contrast" to ("High contrast" to CONTRAST),
        "slate" to ("Slate" to SLATE),
        "slate-amber" to ("Slate amber" to SLATE_AMBER),
        "slate-indigo" to ("Slate indigo" to SLATE_INDIGO),
        "slate-light" to ("Slate light" to SLATE_LIGHT),
    )

    /** Whether [id] is one of the built-in themes, which cannot be edited or deleted. */
    fun isBuiltin(id: String): Boolean = id in BUILTIN

    /** The palette of theme [id], a custom one laid over its base; the default for an id nobody knows. */
    fun resolve(id: String?, custom: List<Theme>): Palette =
        BUILTIN[id]?.second ?: custom.firstOrNull { it.id == id }?.let(::over) ?: RPI

    private fun over(theme: Theme): Palette {
        val base = BUILTIN[theme.base]?.second ?: RPI

        val roles = theme.roles.mapNotNull { (k, v) -> Role.of(
            k,
        )?.let { r -> parse(v)?.let { r to it } } }.toMap()

        val pastels = theme.pastels.mapNotNull { (k, v) -> Pastel.of(
            k,
        )?.let { p -> parse(v)?.let { p to it } } }.toMap()

        return base.with(roles, pastels)
    }

    /** Every theme, built-in first, as the editor draws them. */
    fun all(custom: List<Theme>): List<ResolvedTheme> =
        BUILTIN.map { (id, v) ->
            resolved(
                ThemeParts(
                    id = id,
                    name = v.first,
                    base = id,
                    builtin = true,
                    palette = v.second,
                    own = Theme(id, v.first),
                ),
            )
        } +
            custom.map {
                resolved(
                    ThemeParts(
                        id = it.id,
                        name = it.name,
                        base = it.base,
                        builtin = false,
                        palette = over(it),
                        own = it,
                    ),
                )
            }

    private data class ThemeParts(
        val id: String,
        val name: String,
        val base: String,
        val builtin: Boolean,
        val palette: Palette,
        val own: Theme,
    )

    private fun resolved(parts: ThemeParts): ResolvedTheme = ResolvedTheme(
        id = parts.id,
        name = parts.name,
        base = parts.base,
        builtin = parts.builtin,
        dark = parts.palette.dark,
        panels = parts.palette.panels?.let { style ->
            ResolvedPanelStyle(
                corner = style.cornerDp,
                border = style.borderDp,
                fill = style.fill.key,
                fillInk = style.fillInk.key,
            )
        },
        roles = Role.entries.associate { role -> role.key to hex(parts.palette[role]) },
        pastels = Pastel.entries.associate { pastel -> pastel.key to hex(parts.palette[pastel]) },
        overrides = Overrides(parts.own.roles, parts.own.pastels),
    )

    /** `#RRGGBB` or `#AARRGGBB` to ARGB, or null for anything else. */
    fun parse(hex: String): Int? {
        if (!Theme.HEX.matches(hex)) return null

        val value = hex.substring(1).toLong(HEX_RADIX)

        return (if (hex.length == HEX_RGB_LENGTH) value or OPAQUE_ARGB_PREFIX else value).toInt()
    }

    /** [argb] as `#RRGGBB` when opaque, else `#AARRGGBB`. */
    fun hex(argb: Int): String {
        val alpha = (argb ushr ALPHA_SHIFT) and OPAQUE_ALPHA

        return if (alpha == OPAQUE_ALPHA) {
            "#%06X".format(Locale.ROOT, argb and RGB_MASK)
        } else {
            "#%08X".format(Locale.ROOT, argb.toLong() and ARGB_MASK)
        }
    }

    private fun palette(roles: Map<Role, Int>, pastels: Map<Pastel, Int>): Palette {
        require(
            roles.size == Role.entries.size && pastels.size == Pastel.entries.size,
        ) { "a built-in theme names every colour" }

        return Palette(
            IntArray(Role.entries.size) { roles.getValue(Role.entries[it]) },
            IntArray(Pastel.entries.size) { pastels.getValue(Pastel.entries[it]) },
        )
    }

    private fun Palette.over(roles: Map<Role, Int>, pastels: Map<Pastel, Int>): Palette =
        with(roles, pastels)
}

/** A theme as the editor shows it: every role and pastel as hex, whether it is dark, and what it overrides. */
@Serializable
data class ResolvedTheme(
    val id: String,
    val name: String,
    val base: String,
    val builtin: Boolean,
    val dark: Boolean,
    val roles: Map<String, String>,
    val pastels: Map<String, String>,
    val overrides: Overrides,
    /** Null for a theme that draws the plain RPI cards. */
    val panels: ResolvedPanelStyle? = null,
)

/** A [PanelStyle] for the editor: sizes in dp and the keys of the roles that fill a chosen key. */
@Serializable
data class ResolvedPanelStyle(val corner: Float, val border: Float, val fill: String, val fillInk: String)

/** The roles and pastels a custom theme sets itself, by key; empty for a built-in. */
@Serializable
data class Overrides(val roles: Map<String, String>, val pastels: Map<String, String>)
