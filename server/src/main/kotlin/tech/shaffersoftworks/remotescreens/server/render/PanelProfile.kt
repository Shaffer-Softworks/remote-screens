package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.render.freeform.Spec
import tech.shaffersoftworks.remotescreens.server.render.freeform.natural
import tech.shaffersoftworks.remotescreens.shared.Drawer
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.NodeStyle
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TapAction
import tech.shaffersoftworks.remotescreens.shared.TapType
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind

/**
 * The pages a panel hello is allowed to draw: every page, in order, with the screen's own top and
 * bottom bars, and long-press and page photos removed. A free-form page keeps its layout, with the components a
 * panel can't read simplified or left as empty space ([forPanel]). A grid keeps the tiles whose drawing stays
 * inside the opcode budget (no full-page panels, pictures, or maps).
 * What only a tablet has goes from the top bar too: its battery and the Assist key.
 * Page order is the navigation index, so the second button still opens the second page.
 * Without [canScroll] a row or column shows only what fits, and without [hasSignal] the top bar has no Wi-Fi signal, as
 * on a panel with older firmware.
 */
internal fun Screen.panelProfile(canScroll: Boolean, hasSignal: Boolean): Screen {
    val kept = pages.map { page -> page.forPanel(canScroll) }.ifEmpty {
        listOf(Page(id = HOME_PAGE_ID, title = name))
    }

    val home = kept.firstOrNull { page -> page.id == homePage }?.id ?: kept.first().id

    return copy(
        pages = kept,
        homePage = home,
        drawer = Drawer(style = DRAWER_OFF),
        topBar = topBar.copy(wifi = topBar.wifi && hasSignal, battery = false),
        settings = settings.copy(assist = false),
    )
}

private fun Page.forPanel(canScroll: Boolean): Page {
    val keptRoot = root?.forPanel(canScroll)

    val keptTiles = if (keptRoot != null) {
        tiles.map { tile -> tile.copy(hold = TapAction(type = TapType.NONE)) }
    } else {
        panelTiles(this).take(PANEL_TILE_CAP)
    }

    return copy(tiles = keptTiles, root = keptRoot, backgroundImage = null)
}

/**
 * This component as a panel can read it, children included. One operation the panel does not know makes it refuse the
 * whole document, so only the types listed here are drawn: any other, a later one too, is an empty [space].
 */
private fun Node.forPanel(canScroll: Boolean): Node = when {
    type == FLOW -> plain(canScroll).asRow()
    type in PANEL_CONTAINERS || type in PANEL_LEAVES -> plain(canScroll)
    type == TILE && tile?.drawsOnPanel() != false -> plain(canScroll)
    else -> space()
}

/** Without what a panel can't read: a long press, gliding words, fading in and out, and scrolling on some. */
private fun Node.plain(canScroll: Boolean): Node = copy(
    hold = if (hold == null) null else NO_ACTION,
    children = children.map { child -> child.forPanel(canScroll) },
    tile = tile?.copy(hold = NO_ACTION),
    props = props - (if (canScroll && type in SCROLLERS) setOf(MARQUEE) else EFFECT_PROPS) + (ANIMATE to ANIMATE_NONE),
)

/** A flow as one row. Its `alignment` goes across, as a row's `arrangement` does. */
private fun Node.asRow(): Node = copy(
    type = ROW,
    props = props - ALIGNMENT + listOfNotNull(props[ALIGNMENT]?.let { across -> ARRANGEMENT to across }),
)

/** Empty space of the same size that takes no taps. It still comes and goes with the component's own conditions. */
private fun Node.space(): Node {
    val natural = natural()
    val card = tile

    return copy(
        type = SPACER,
        children = emptyList(),
        size = NodeSize(
            width = exactSize(spec = size.width, naturalDp = natural.w),
            height = exactSize(spec = size.height, naturalDp = natural.h),
        ),
        style = NodeStyle(),
        props = props - EFFECT_PROPS + (ANIMATE to ANIMATE_NONE),
        bind = bind ?: card?.entityId?.let { entityId -> NodeBinding(entityId) },
        tap = NO_ACTION,
        hold = NO_ACTION,
        tile = null,
        showWhen = showWhen + card?.showWhen.orEmpty(),
        colorWhen = emptyList(),
    )
}

/** A wrapped side as the size its content would take; any other [spec] as it is. */
private fun exactSize(spec: String, naturalDp: Float): String =
    if (Spec.of(spec) == Spec.Wrap) "dp:$naturalDp" else spec

private fun panelTiles(source: Page): List<Tile> {
    val placed = source.tiles.filter { tile -> tile.drawsOnPanel() }
    val tiles = if (placed.isNotEmpty()) placed else source.allTiles().filter { tile -> tile.drawsOnPanel() }

    return tiles.map { tile -> tile.copy(hold = TapAction(type = TapType.NONE)) }
}

private fun Tile.drawsOnPanel(): Boolean {
    val named = tileKind()
    val kindFits = if (named != null) named in PANEL_KINDS else domain != null && domain in PANEL_DOMAINS
    val streamsVideo = options[Tile.OPTION_STREAM] == Tile.OPTION_TRUE
    val showsMap = options[Tile.OPTION_MAP] == Tile.OPTION_TRUE
    val showsGraph = options[Tile.OPTION_GRAPH] == Tile.OPTION_TRUE

    return !full && !streamsVideo && !showsMap && !showsGraph && kindFits
}

private const val HOME_PAGE_ID = "home"
private const val DRAWER_OFF = "off"
internal const val PANEL_TILE_CAP = 6

private const val TILE = "tile"
private const val FLOW = "flow"
private const val ROW = "row"
private const val SPACER = "spacer"
private const val SLIDER = "slider"
private const val ALIGNMENT = "alignment"
private const val ARRANGEMENT = "arrangement"
private const val ANIMATE = "animate"
private const val ANIMATE_NONE = "none"

private val NO_ACTION = TapAction(type = TapType.NONE)

internal const val MARQUEE = "marquee"
private val EFFECT_PROPS = setOf("scroll", MARQUEE)
private val SCROLLERS = setOf("column", ROW)

private val PANEL_CONTAINERS = setOf("column", ROW, "box", "tabs")

/**
 * The free-form components a panel can read. Add one here once `PanelOpcodeBudgetTest` draws it. Not `analog`: a
 * panel can't turn the hands, so they would stay at 12.
 */
private val PANEL_LEAVES = setOf(
    "avatar", "badge", "button", "choices", "clock", "countdown", "divider", "events", "forecast", "graph",
    "icon", "iconbutton", "keypad", "keys", "led", "markdown", "nextevent", "presence", "progress", SLIDER, SPACER,
    "stepper", "swatches", "switch", "text", "timerkeys", "todolist", "weather",
)

/** Every type that is not left as empty space. A flow becomes a row, and a tile depends on what is in it. */
internal val PANEL_COMPONENTS = PANEL_CONTAINERS + PANEL_LEAVES + FLOW + TILE

internal val PANEL_KINDS = setOf(
    TileKind.BUTTON,
    TileKind.CLOCK,
    TileKind.INPUT_BUTTON,
    TileKind.NAV,
    TileKind.SCENE,
    TileKind.SCRIPT,
    TileKind.SENSOR,
)

internal val PANEL_DOMAINS = setOf(
    "binary_sensor",
    "button",
    "cover",
    "fan",
    "input_boolean",
    "input_button",
    "input_number",
    "light",
    "lock",
    "number",
    "scene",
    "script",
    "sensor",
    "switch",
)
