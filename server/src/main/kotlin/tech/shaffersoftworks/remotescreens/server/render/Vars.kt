package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.softenAccent
import tech.shaffersoftworks.remotescreens.server.render.widgets.labelInk
import tech.shaffersoftworks.remotescreens.server.render.widgets.litInk
import tech.shaffersoftworks.remotescreens.shared.ColorRule
import tech.shaffersoftworks.remotescreens.shared.VarValue

/**
 * The names of the named variables. An entity's values are shared by every tile and card that shows it; a tile's
 * colours are its own, because two tiles of one lamp may wear different pastels.
 *
 * Kotlin helpers use full words; on-the-wire prefixes (`e.`, `t.`, `o.`) and key suffixes stay stable for players.
 */
object Vars {
    /** Values for `modifier.visibility`: the player's `Component.Visibility`. */
    const val VISIBLE = 1
    const val GONE = 0

    /** Wire key suffixes for tile colours (string values must not change). */
    const val KEY_BG = "bg"
    const val KEY_BG_INK = "bgink"
    const val KEY_LINE = "line"
    const val KEY_INK = "ink"
    const val KEY_INK2 = "ink2"
    const val KEY_ICON = "icon"
    const val KEY_FILL = "fill"
    const val KEY_NAME = "name"
    const val KEY_STATE = "state"
    const val KEY_VALUE = "value"
    const val KEY_ON = "on"
    const val KEY_OFF = "off"
    const val KEY_LEVEL = "level"
    const val KEY_LEVEL_REST = "level_rest"
    const val KEY_CONFIRM = "confirm"
    /** Camera card: spinner while HLS starts; still when the stream never comes. */
    const val KEY_CAM_WAITING = "cam_waiting"
    const val KEY_CAM_STILL = "cam_still"
    /** Named bitmap for a map-marker photo: `map.pic.<entityId>`. */
    const val MAP_PIC_PREFIX = "map.pic."

    /** The variable name for [key] of an entity, shared by every tile and card that shows it: `e.<entityId>.<key>`. */
    fun entity(entityId: String, key: String) = "e.$entityId.$key"
    /** The variable name for [key] of one tile, such as its own colours: `t.<tileId>.<key>`. */
    fun tile(tileId: String, key: String) = "t.$tileId.$key"
    /**
     * The variable name for [key] of option [index] in a [group] of choices (modes, presets):
     * `o.<scope>.<group>.<index>.<key>`.
     */
    fun option(scope: String, group: String, index: Int, key: String) = "o.$scope.$group.$index.$key"

    const val PAGE = "page"
    /** 1 while the modal navigation drawer is open. The player sets it, and clears it when the page changes. */
    const val DRAWER = "drawer"
    const val TIME = "sys.time"
    const val DATE = "sys.date"
    /** The date as the header shows it: "24 MAY 2024". */
    const val DAY = "sys.day"
    const val TEMP = "sys.temp"
    const val PEOPLE = "sys.people"
    const val CONNECTED = "sys.connected"
    /** Tablet battery as a percent string, e.g. "87%". */
    const val BATTERY = "sys.battery"
    const val BATTERY_CHARGING = "sys.battery_charging"
    const val BATTERY_IDLE = "sys.battery_idle"
    /** Tablet Wi‑Fi signal level 0–4 as text, or empty when unknown. */
    const val WIFI = "sys.wifi"
    const val NOTIFICATION_BELL = "sys.notification_bell"        // VISIBLE while this tablet has the shade
    const val NOTIFICATION_UNREAD = "sys.notification_unread"    // count as text, empty at 0
    const val NOTIFICATION_QUIET = "sys.notification_quiet"      // plain bell
    const val NOTIFICATION_NEEDS_YOU = "sys.notification_needs_you" // red bell
}

/** Binds the values every tile and card of an entity reads. Once per entity per document. */
fun DocContext.bindEntity(entityId: String, name: String? = null, icon: String? = null) {
    if (bindings.any { it.entityId == entityId && it.compute is EntityBinding }) return

    bindValues(entityId, EntityBinding(entityId = entityId, docContext = this, name = name, icon = icon))
}

private class EntityBinding(
    val entityId: String,
    val docContext: DocContext,
    val name: String?,
    val icon: String?,
) : (Map<String, EntityState>) -> List<VarValue> {
    override fun invoke(states: Map<String, EntityState>): List<VarValue> {
        val view = EntityPresenter.entityView(
            entityState = states[entityId],
            i18n = docContext.i18n,
            nameOverride = name,
            iconOverride = icon,
        )

        return listOf(
            VarValue.string(Vars.entity(entityId, Vars.KEY_NAME), view.name),
            VarValue.string(Vars.entity(entityId, Vars.KEY_STATE), view.stateText),
            VarValue.string(Vars.entity(entityId, Vars.KEY_VALUE), view.value),
            VarValue.int(
                Vars.entity(entityId, Vars.KEY_ON),
                if (view.on) Vars.VISIBLE else Vars.GONE,
            ),
            VarValue.int(
                Vars.entity(entityId, Vars.KEY_OFF),
                if (view.on) Vars.GONE else Vars.VISIBLE,
            ),
            VarValue.float(Vars.entity(entityId, Vars.KEY_LEVEL), view.level ?: 0f),
            VarValue.float(Vars.entity(entityId, Vars.KEY_LEVEL_REST), 1f - (view.level ?: 0f)),
        )
    }
}

/**
 * A tile's colours follow whether its entity is on. The card itself stays grey; being on lights its icon, the strip
 * under its header (`line`) and its round badge (`bg`, with `bgink` drawn on it) in the tile's accent.
 */
fun DocContext.bindTileColors(tileId: String, entityId: String?, pastel: Pastel, alwaysOn: Boolean = false) =
    bindTileColors(tileId = tileId, entityId = entityId, accent = pastel.argb, alwaysOn = alwaysOn)

/**
 * As above, lit in [accent] (ARGB). The first of [colorWhen] that holds lights the tile in its own colour instead,
 * whether or not the entity is on.
 */
fun DocContext.bindTileColors(
    tileId: String,
    entityId: String?,
    accent: Int,
    alwaysOn: Boolean = false,
    explicitColor: Boolean = false,
    colorWhen: List<ColorRule> = emptyList(),
) {
    bindValues(entityId) { states ->
        val entityState = entityId?.let { states[it] }
        val view = EntityPresenter.entityView(entityState, i18n)
        val ruled = ruleColor(rules = colorWhen, states = states, ownEntityId = entityId)
        val on = alwaysOn || view.on || ruled != null
        val isAvailable = entityId == null || view.isAvailable
        val lit = on && isAvailable
        val tint = ruled ?: accent
        val isTinted = explicitColor || ruled != null

        val iconColor = iconArgb(isAvailable = isAvailable, on = on, tint = tint)

        val line = lineArgb(lit = lit, explicitColor = isTinted, accent = tint)

        listOf(
            VarValue.color(Vars.tile(tileId, Vars.KEY_BG), if (lit) tint else Role.KEY.argb),
            VarValue.color(
                Vars.tile(tileId, Vars.KEY_BG_INK),
                if (lit) Role.KEY_ON_INK.argb else Role.INK.argb,
            ),
            // Off keeps the theme's soft accent. A colour chosen on the tile stays that hue, only lighter.
            VarValue.color(Vars.tile(tileId, Vars.KEY_LINE), line),
            VarValue.color(
                Vars.tile(tileId, Vars.KEY_INK),
                if (!isAvailable) labelInk(Role.INK_FAINT) else Role.INK.argb,
            ),
            VarValue.color(
                Vars.tile(tileId, Vars.KEY_INK2),
                if (!isAvailable) labelInk(Role.INK_FAINT) else Role.INK_SOFT.argb,
            ),
            VarValue.color(Vars.tile(tileId, Vars.KEY_ICON), iconColor),
            VarValue.color(Vars.tile(tileId, Vars.KEY_FILL), Role.KEY.argb),
        )
    }
}

/** A tile's icon: faint while unavailable, in [tint] while on, dim while off. */
private fun DocContext.iconArgb(isAvailable: Boolean, on: Boolean, tint: Int): Int = when {
    !isAvailable -> labelInk(Role.INK_FAINT)
    on -> tint
    else -> Role.INK_DIM.argb
}

/**
 * A row of choices (modes, options, speeds): the chosen one is teal; icon and label stay page ink. A theme with a
 * panel style names its own fill and ink for the chosen one. See [litInk] for ESP32 panels.
 */
fun DocContext.bindChoices(
    scopeId: String,
    group: String,
    entityId: String,
    choices: List<String>,
    chosen: (EntityState) -> String?,
) {
    bindValues(entityId) { states ->
        val current = states[entityId]?.let(chosen)
        val onFill = palette.panels?.fill ?: Role.KEY_ON
        val onInk = palette.panels?.fillInk ?: Role.INK

        choices.flatMapIndexed { index, choice ->
            val on = choice == current

            listOf(
                VarValue.color(
                    Vars.option(scope = scopeId, group = group, index = index, key = Vars.KEY_BG),
                    (if (on) onFill else Role.KEY).argb,
                ),
                VarValue.color(
                    Vars.option(scope = scopeId, group = group, index = index, key = Vars.KEY_INK),
                    if (on) litInk(fill = onFill.argb, preferred = onInk.argb) else Role.INK.argb,
                ),
            )
        }
    }
}

private fun DocContext.lineArgb(lit: Boolean, explicitColor: Boolean, accent: Int): Int = when {
    lit -> accent
    explicitColor -> softenAccent(accent)
    else -> Role.ACCENT_SOFT.argb
}
