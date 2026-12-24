package tech.shaffersoftworks.remotescreens.server.render.theme

import io.ktor.server.plugins.BadRequestException
import tech.shaffersoftworks.remotescreens.server.service.validation.ThemeValidator
import tech.shaffersoftworks.remotescreens.shared.Theme
import java.io.File
import kotlin.math.pow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** WCAG AA for body text, and for large text and icons. */
private const val BODY_CONTRAST = 4.5
private const val LARGE_CONTRAST = 3.0

private fun luminance(argb: Int): Double {
    fun linear(shift: Int): Double {
        val channel = ((argb shr shift) and 0xFF) / 255.0

        return if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
    }

    return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
}

private fun contrast(first: Int, second: Int): Double {
    val (dark, light) = listOf(luminance(first), luminance(second)).sorted()

    return (light + 0.05) / (dark + 0.05)
}

class ThemesTest {
    @Test
    fun theDefaultIsTheRpiPanel() {
        assertEquals(0xFF333333.toInt(), Themes.RPI[Role.CARD])
        assertEquals(0xFF14E1BA.toInt(), Themes.RPI[Pastel.TEAL])
        assertTrue(Themes.RPI.dark)
        assertFalse(Themes.LIGHT.dark)
    }

    @Test
    fun everyBuiltInThemeHasEveryColour() {
        for ((id, v) in Themes.BUILTIN) {
            val all = Themes.all(emptyList()).first { it.id == id }
            assertEquals(Role.entries.size, all.roles.size, id)
            assertEquals(Pastel.entries.size, all.pastels.size, id)
            assertEquals(Themes.hex(v.second[Role.INK]), all.roles["ink"])
        }
    }

    /** Every ink the renderer puts on a fill, by the theme's own rules, reads on it. */
    @Test
    fun panelThemesKeepTheirInksReadable() {
        val panelThemes = Themes.BUILTIN.filterValues { it.second.panels != null }
        assertTrue("slate" in panelThemes)

        val failures = panelThemes.flatMap { (id, named) ->
            val palette = named.second
            val style = checkNotNull(palette.panels)

            val pairs = listOf(
                Triple(Role.INK, Role.PAGE, BODY_CONTRAST),
                Triple(Role.INK, Role.CARD, BODY_CONTRAST),
                Triple(Role.INK, Role.CARD_HEADER, BODY_CONTRAST),
                Triple(Role.INK, Role.KEY, BODY_CONTRAST),
                Triple(Role.INK, Role.TRACK, BODY_CONTRAST),
                Triple(Role.INK, Role.STRIP, BODY_CONTRAST),
                Triple(Role.INK, Role.HEADER_DARK, BODY_CONTRAST),
                Triple(Role.INK, Role.NAV_ON, BODY_CONTRAST),
                Triple(Role.INK, Role.ACCENT_DARK, BODY_CONTRAST),
                Triple(Role.INK, Role.HOME, BODY_CONTRAST),
                Triple(Role.INK_SOFT, Role.CARD, BODY_CONTRAST),
                Triple(Role.INK_SOFT, Role.KEY, BODY_CONTRAST),
                Triple(Role.INK_DARK, Role.HOME_STRIP, BODY_CONTRAST),
                Triple(Role.KEY_ON_INK, Role.KEY_ON, BODY_CONTRAST),
                Triple(style.fillInk, style.fill, BODY_CONTRAST),
                Triple(Role.ACCENT, Role.CARD, BODY_CONTRAST),
                Triple(Role.ACCENT, Role.NAV, BODY_CONTRAST),
                Triple(Role.INK_DIM, Role.CARD, LARGE_CONTRAST),
                // The Home page's day and the thermostat's captions are written in it.
                Triple(Role.ACCENT_DARK, Role.HOME, LARGE_CONTRAST),
                Triple(Role.ACCENT_DARK, Role.PAGE, LARGE_CONTRAST),
                Triple(Role.KEY_ON_INK, Role.WARN, LARGE_CONTRAST),
                Triple(Role.KEY_ON_INK, Role.DANGER, LARGE_CONTRAST),
                Triple(Role.KEY_ON_INK, Role.BLUE, LARGE_CONTRAST),
            ).map { (ink, fill, least) ->
                Triple("$id: $ink on $fill", contrast(palette[ink], palette[fill]), least)
            }

            val pastels = Pastel.entries.flatMap { pastel ->
                listOf(
                    Triple(
                        "$id: KEY_ON_INK on $pastel",
                        contrast(palette[Role.KEY_ON_INK], palette[pastel]),
                        LARGE_CONTRAST,
                    ),
                    Triple("$id: $pastel on CARD", contrast(palette[pastel], palette[Role.CARD]), LARGE_CONTRAST),
                )
            }

            (pairs + pastels).filter { (_, ratio, least) -> ratio < least }
        }

        assertEquals(emptyList(), failures)
    }

    @Test
    fun onlyPanelThemesNameAPanelStyle() {
        for (id in listOf("rpi", "light", "oled", "contrast")) {
            assertNull(Themes.resolve(id, emptyList()).panels, id)
        }

        val mine = Theme("mine", "Mine", base = "slate", roles = mapOf("card" to "#123456"))
        assertEquals(Themes.SLATE.panels, Themes.resolve("mine", listOf(mine)).panels)

        val served = Themes.all(listOf(mine)).associateBy { it.id }
        assertNull(served.getValue("rpi").panels)
        assertEquals(16f, served.getValue("mine").panels?.corner)
        assertEquals("accent_dark", served.getValue("slate").panels?.fill)
    }

    @Test
    fun aCustomThemeLaysItsColoursOverItsBase() {
        val mine = Theme(
            "mine",
            "Mine",
            base = "light",
            roles = mapOf("card" to "#123456", "nope" to "#FFFFFF"),
            pastels = mapOf("teal" to "#80FF0000"),
        )

        val p = Themes.resolve("mine", listOf(mine))
        assertEquals(0xFF123456.toInt(), p[Role.CARD])
        assertEquals(0x80FF0000.toInt(), p[Pastel.TEAL])
        assertEquals(Themes.LIGHT[Role.INK], p[Role.INK])
        assertEquals("#80FF0000", Themes.all(listOf(mine)).last().pastels["teal"])
    }

    @Test
    fun anUnknownThemeIsTheDefault() {
        assertEquals(Themes.RPI[Role.PAGE], Themes.resolve("gone", emptyList())[Role.PAGE])
        assertEquals(Themes.RPI[Role.PAGE], Themes.resolve(null, emptyList())[Role.PAGE])
    }

    @Test
    fun hexRoundTrips() {
        assertEquals(0xFFABCDEF.toInt(), Themes.parse("#abcdef"))
        assertEquals("#ABCDEF", Themes.hex(0xFFABCDEF.toInt()))
        assertEquals("#CC000000", Themes.hex(Themes.RPI[Role.SCRIM]))
        assertEquals(null, Themes.parse("red"))
    }

    @Test
    fun aStoredThemeIsChecked() {
        assertFailsWith<BadRequestException> { ThemeValidator.validate(
            Theme("rpi", "Mine"),
            emptyList(),
        ) }

        assertFailsWith<BadRequestException> { ThemeValidator.validate(
            Theme("Bad Id", "Mine"),
            emptyList(),
        ) }

        assertFailsWith<BadRequestException> { ThemeValidator.validate(
            Theme("mine", "Mine", base = "mine"),
            emptyList(),
        ) }

        assertFailsWith<BadRequestException> { ThemeValidator.validate(
            Theme("mine", "Mine", roles = mapOf("card" to "blue")),
            emptyList(),
        ) }

        val full = (1..Theme.MAX_THEMES).map { Theme("t$it", "T$it") }

        assertFailsWith<BadRequestException> { ThemeValidator.validate(
            Theme("mine", "Mine"),
            full,
        ) }

        ThemeValidator.validate(Theme("t1", "Again"), full)

        val ok = ThemeValidator.validate(
            Theme("mine", "  ", roles = mapOf("CARD" to "#abcdef", "nope" to "#000000")),
            emptyList(),
        )

        assertEquals("mine", ok.name)
        assertEquals(mapOf("card" to "#ABCDEF"), ok.roles)
    }

    @Test
    fun onlyThemesHoldsHexColours() {
        val dir = File("src/main/kotlin/tech/shaffersoftworks/remotescreens/server/render")
        // An opaque mask such as `argb or 0xFF000000.toInt()` is arithmetic, not a colour.
        val hex = Regex("0x[0-9A-Fa-f]{8}(?!\\.toInt\\(\\))")
        // Theme ARGB values live in Color.kt as `0xAARRGGBB.toInt()` (exempt). Bare 8-digit
        // hex is only for parse masks in Themes.kt.
        val hexInventory = setOf("Themes.kt")

        val offenders = checkNotNull(dir.listFiles()).filter {
            it.name !in hexInventory && it.name.endsWith(
                ".kt",
            ) && hex.containsMatchIn(it.readText())
        }

        assertEquals(emptyList(), offenders.map { it.name })
    }
}
