package tech.shaffersoftworks.remotescreens.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

const val SCHEMA_VERSION = 2
const val MAX_TILES_PER_SCREEN = 96
const val MAX_NODES_PER_PAGE = 400
const val MAX_NODE_DEPTH = 16

/** Everything the add-on stores. Written to `/data/layouts.json`. */
@Serializable
data class LayoutData(
    val schemaVersion: Int = SCHEMA_VERSION,
    val screens: List<Screen> = emptyList(),
    val players: List<PlayerRecord> = emptyList(),
    val preferences: Preferences = Preferences(),
    /** Themes made in the editor; the built-in ones are not stored. */
    val themes: List<Theme> = emptyList(),
)

/**
 * A custom theme: colours laid over a built-in theme. Keys are the lowercase names of the server's roles (`card`,
 * `ink_soft`) and pastels (`teal`); values are `#RRGGBB` or `#AARRGGBB`. A key left out takes the [base]'s colour.
 */
@Serializable
data class Theme(
    val id: String,
    val name: String,
    val base: String = "rpi",
    val roles: Map<String, String> = emptyMap(),
    val pastels: Map<String, String> = emptyMap(),
) {
    fun validated(): Theme = copy(
        name = name.trim().take(MAX_NAME).ifEmpty { id },
        base = base.take(MAX_ID),
        roles = roles.filter { (key, value) -> key.length <= MAX_ID && HEX.matches(value) }
            .mapValues { it.value.uppercase() },
        pastels = pastels.filter { (key, value) -> key.length <= MAX_ID && HEX.matches(value) }
            .mapValues { it.value.uppercase() },
    )

    companion object {
        const val MAX_THEMES = 32
        const val MAX_ID = 40
        const val MAX_NAME = 60
        val HEX = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
        val ID = Regex("^[a-z0-9][a-z0-9_-]{0,39}$")
    }
}

@Serializable
data class Preferences(
    /** BCP 47 tag, or null to follow Home Assistant. */
    val language: String? = null,
    val clock24h: Boolean? = null,
    val sentry: SentrySettings = SentrySettings(),
    /** Editor will not show the install-integration reminder when true. */
    val integrationReminderDismissed: Boolean = false,
)

/** A screen is a layout. One or more players (tablets) show it. */
@Serializable
data class Screen(
    val id: String,
    val name: String,
    val grid: GridSize = GridSize.DEFAULT,
    val pages: List<Page> = listOf(Page(id = "home", title = "Home")),
    val homePage: String = pages.firstOrNull()?.id ?: "home",
    val settings: ScreenSettings = ScreenSettings(),
    val topBar: TopBar = TopBar(),
    val navBar: NavBar = NavBar(),
    val drawer: Drawer = Drawer(),
    /** The size the editor draws the screen at until a tablet shows it; a tablet renders at its own size. */
    val designSize: DeviceSize? = null,
    /** Where the tablet goes by itself: a page on wake, and the home page by time of day. */
    val pageRules: PageRules = PageRules(),
) {
    /**
     * Whether the screen has a bottom bar or a drawer. Without either, pages change by swipe or by page buttons on
     * the page, and a long press on the top bar (or the page's top corner when it is hidden) opens Settings.
     */
    val hasNavigation: Boolean get() = navBar.show || drawer.modal
}

/** Pages the tablet opens by itself. Page ids that are no longer on the screen are ignored. */
@Serializable
data class PageRules(
    /** The page shown when the tablet wakes from standby or the screensaver; null stays on the page it was on. */
    val wakePage: String? = null,
    /** The home page by time of day: each one is home from its time until the next. Empty keeps the home page. */
    val homeSchedule: List<HomeAt> = emptyList(),
)

/** [page] is the home page from [at], `HH:MM`, until the next entry of the schedule. */
@Serializable
data class HomeAt(val at: String, val page: String)

@Serializable
data class GridSize(val cols: Int, val rows: Int) {
    companion object {
        val DEFAULT = GridSize(3, 3)
    }
}

@Serializable
data class DeviceSize(val widthDp: Int, val heightDp: Int) {
    companion object {
        const val MIN = 200
        const val MAX = 4000
    }
}

@Serializable
data class Page(
    val id: String,
    val title: String,
    val tiles: List<Tile> = emptyList(),
    /** A hidden page has no button in the navigation bar and is opened from a navigation tile, with a Back key. */
    val hidden: Boolean = false,
    /** The icon of the page's button in the navigation bar, or null for the default. */
    val icon: String? = null,
    /** A free-form page: a tree of components laid out like Compose. When set, [tiles] are not drawn. */
    val root: Node? = null,
    /**
     * Timestamp token of a JPEG or PNG stored beside the layout, drawn behind this page.
     * Null keeps the theme's page colour. A screen export embeds the file in `ScreenFile.backgrounds`.
     */
    val backgroundImage: String? = null,
) {
    /** The grid's tiles, or the tiles a free-form page holds and the components it can be tapped through. */
    fun allTiles(): List<Tile> = root?.walk()?.mapNotNull { it.asTile() }?.toList() ?: tiles
}

/** The component types of a free-form page. Containers hold [Node.children]; the rest are leaves. */
object NodeTypes {
    val CONTAINERS = setOf("column", "row", "box", "flow", "tabs")
    val LEAVES = setOf(
        "text", "icon", "button", "spacer", "divider", "slider", "image", "tile",
        "clock", "badge", "avatar", "progress", "graph", "switch", "stepper", "choices",
        "gauge", "analog", "iconbutton", "keys", "swatches", "keypad",
        "dial", "countdown", "qr", "markdown",
        "timerkeys", "todolist", "events", "mediabar", "forecast", "presence", "led",
        "thermostat", "weather", "nextevent",
    )
    val ALL = CONTAINERS + LEAVES
}

/**
 * One component of a free-form page. Sizes are `wrap`, `fill`, `dp:N` or `weight:N`, as in Compose.
 * Props by type: `text` (text, fontSize, weight, align, color, lines),
 * `icon` (icon, iconOn, size, color; bound also colorOff and colorOn; while on, `rgb_color` unless colorOn is set),
 * `button` (text, icon, color, ink, fontSize, weight), containers (arrangement, alignment, gap),
 * `slider` (steps, color: active fill, track: inactive well; Style border strokes the pill),
 * `image` (fit; stream: live HLS for camera.* when true, one per page),
 * `clock` (show: time, date or both; fontSize, weight, color, align),
 * `badge` (text, icon, color, fontSize, weight), `avatar` (text, size),
 * `progress` (min, max, color), `graph` (hours, color), `switch` (color, size: the pill's height),
 * `stepper` (step), `choices` (max),
 * `gauge` (min, max, color, size, caption: words or `@name`), `analog` (size, seconds, numbers: all or quarters),
 * `iconbutton` (icon, iconOn, size, color), `keys` (size), `swatches` (show: colour or white), `keypad` (size),
 * `dial` (size, step), `countdown` (text, fontSize, weight, align), `qr` (text, size),
 * `markdown` (text, fontSize, align), `tabs` (labels: comma-separated),
 * `timerkeys` (timer Start/Pause/Cancel), `todolist` (max), `events` (calendars, max), `mediabar` (media strip),
 * `forecast` (days, ink: weekday colour, color: temp colour), `presence` (people, ink, color: status),
 * `led` (size, colour while on), `weather` (text caption, ink; current conditions + temp),
 * `nextevent` (calendars, ink, color: day line; next calendar event card),
 * `thermostat` (the RPI climate page: dial, readings, Heat/Cool modes and Fan mode),
 * `mediabar` (openCard: open player card from art/title).
 * Columns and rows take `scroll`; a `flow` wraps its children onto new lines. Text takes `marquee`. A bound
 * component takes `showWhen` (on or off) and `animate` (fade, left, right, up, down or none) for how it comes and goes.
 * Any component takes `place`, its own alignment in its parent: start, center or end across a column, top, center or
 * bottom across a row, or a box position such as `top-end`.
 */
@Serializable
data class Node(
    val id: String,
    val type: String,
    val children: List<Node> = emptyList(),
    val props: Map<String, String> = emptyMap(),
    val size: NodeSize = NodeSize(),
    val style: NodeStyle = NodeStyle(),
    val bind: NodeBinding? = null,
    val tap: TapAction? = null,
    val hold: TapAction? = null,
    /** The card a `tile` component shows. */
    val tile: Tile? = null,
    /** Kept in the layout but not drawn. */
    val hidden: Boolean = false,
    /** Drawn only while every condition holds; empty is always. The `showWhen` prop (on or off) still works. */
    val showWhen: List<Condition> = emptyList(),
    /**
     * Colours that follow Home Assistant. For each [ColorRule.target], the first rule that holds paints that part in
     * its colour; while none holds, the part keeps its own colour.
     */
    val colorWhen: List<ColorRule> = emptyList(),
    /** A `text` component's words: the first rule that holds says its text; while none holds, the usual text. */
    val textWhen: List<TextRule> = emptyList(),
) {
    fun walk(): Sequence<Node> = sequence {
        yield(this@Node)

        for (child in children) yieldAll(child.walk())
    }

    fun depth(): Int = 1 + (children.maxOfOrNull { it.depth() } ?: 0)

    /**
     * What a tap on this component is about, as a tile, so taps go through the same router as the grid's:
     * the card of a `tile` component, or a stand-in for a component bound to an entity or given an action.
     * A graph stands in as a history tile, so its history is fetched; a switch toggles unless told otherwise.
     */
    fun asTile(): Tile? = when {
        type == "tile" -> tile
        bind?.entityId != null || tap != null || hold != null -> Tile(
            id = id,
            entityId = bind?.entityId,
            kind = if (type == "graph") "history" else null,
            tap = tap ?: if (type == "switch") TapAction(TapType.TOGGLE) else TapAction(),
            hold = hold ?: TapAction(TapType.NONE),
            options = if (type == "graph") {
                mapOf(
                    "hours" to (props["hours"] ?: "24"),
                )
            } else {
                emptyMap()
            },
        )
        else -> null
    }
}

@Serializable
data class NodeSize(val width: String = "wrap", val height: String = "wrap")

@Serializable
data class NodeStyle(
    val padding: Float = 0f,
    /** A theme role (`card`, `key`, `accent`) or a pastel key, or null for none. */
    val background: String? = null,
    val corner: Float = 0f,
    /** An outline this many dp wide, 0 for none. */
    val border: Float = 0f,
    /** The outline's colour, as [background]; the divider grey when null. */
    val borderColor: String? = null,
    /** One side's padding in dp, or null for [padding]. */
    val paddingStart: Float? = null,
    val paddingTop: Float? = null,
    val paddingEnd: Float? = null,
    val paddingBottom: Float? = null,
) {
    val start: Float get() = paddingStart ?: padding
    val top: Float get() = paddingTop ?: padding
    val end: Float get() = paddingEnd ?: padding
    val bottom: Float get() = paddingBottom ?: padding

    /** The padding across, start plus end, and down, top plus bottom. */
    val padX: Float get() = start + end
    val padY: Float get() = top + bottom
    val padded: Boolean get() = start > 0f || top > 0f || end > 0f || bottom > 0f
}

/** What a component shows of an entity: its `state`, `value`, `name`, or the attribute [attribute]. */
@Serializable
data class NodeBinding(
    val entityId: String,
    val format: String = "state",
    val attribute: String? = null,
    val prefix: String = "",
    val suffix: String = "",
)

@Serializable
data class Tile(
    val id: String,
    /** The Home Assistant entity, or null for tiles that need none (clock, navigation). */
    val entityId: String? = null,
    /** Overrides the kind that follows from the entity's domain: `clock`, `nav`, `bedside`, `map`, `energy`. */
    val kind: String? = null,
    val col: Int = 0,
    val row: Int = 0,
    val w: Int = 1,
    val h: Int = 1,
    /** Takes the whole page, whatever the grid. */
    val full: Boolean = false,
    val name: String? = null,
    val icon: String? = null,
    /** A key of the pastel palette (see the theme), or null for the default of the domain. */
    val color: String? = null,
    /** A pastel or role key for the card's edge, or null for the theme's `card_edge`. */
    val borderColor: String? = null,
    val tap: TapAction = TapAction(),
    val hold: TapAction = TapAction(type = TapType.CARD),
    val options: Map<String, String> = emptyMap(),
    /** Drawn only while every condition holds; empty is always. A hidden tile leaves its cells empty. */
    val showWhen: List<Condition> = emptyList(),
    /** The first rule that holds lights the tile in its colour, in place of [color]. */
    val colorWhen: List<ColorRule> = emptyList(),
) {
    val domain: String? get() = entityId?.substringBefore('.', "")?.ifEmpty { null }
    fun effectiveKind(): String = kind ?: domain ?: "empty"

    /** The kind when it is one the renderer names, or null for an ordinary entity domain. */
    fun tileKind(): TileKind? = TileKind.fromWire(effectiveKind())

    companion object {
        const val OPTION_STREAM = "stream"
        const val OPTION_FIT = "fit"
        const val OPTION_WHOLE = "whole"
        const val OPTION_NAME = "name"
        const val OPTION_GRAPH = "graph"
        const val OPTION_MAP = "map"
        const val OPTION_PAGE = "page"
        const val OPTION_TRUE = "true"
        const val OPTION_FALSE = "false"
    }
}

@Serializable
enum class TapType {
    @SerialName("default") DEFAULT,
    @SerialName("toggle") TOGGLE,
    @SerialName("card") CARD,
    @SerialName("action") ACTION,
    @SerialName("page") PAGE,
    @SerialName("url") URL,
    @SerialName("event") EVENT,
    @SerialName("none") NONE,
}

@Serializable
data class TapAction(
    val type: TapType = TapType.DEFAULT,
    /** `domain.service` for [TapType.ACTION]. */
    val service: String? = null,
    val data: JsonObject? = null,
    /** Page id for [TapType.PAGE]. */
    val page: String? = null,
    /** Absolute URL for [TapType.URL]. */
    val url: String? = null,
    /** Home Assistant event type for [TapType.EVENT]. */
    val event: String? = null,
    /**
     * Asks for a second tap within a few seconds before it runs. The add-on applies it to what reaches Home
     * Assistant: a toggle, an action, an event, or a default that runs a service. A page, a URL or a card opens
     * at once.
     */
    val confirm: Boolean = false,
)

/** How a [Condition] compares an entity with its value. */
@Serializable
enum class ConditionOp {
    /** The state (or attribute) equals the value, ignoring case. */
    @SerialName("is") IS,
    @SerialName("is_not") IS_NOT,
    /** Both are numbers and the state is greater than the value. */
    @SerialName("above") ABOVE,
    /** Both are numbers and the state is less than the value. */
    @SerialName("below") BELOW,
    /** The entity reads as on, as its tile would light up (open, playing, home, unlocked). */
    @SerialName("on") ON,
    /** The entity is available and reads as off. */
    @SerialName("off") OFF,
    /** Home Assistant has no state for it, or reports it unavailable or unknown. */
    @SerialName("unavailable") UNAVAILABLE,
}

/**
 * A test on a Home Assistant entity, for showing or colouring a tile or component. [entityId] null tests the
 * tile's own entity (a component's bound one). [attribute] tests that attribute instead of the state.
 */
@Serializable
data class Condition(
    val entityId: String? = null,
    val attribute: String? = null,
    val op: ConditionOp = ConditionOp.ON,
    /** What [ConditionOp.IS], [ConditionOp.IS_NOT], [ConditionOp.ABOVE] and [ConditionOp.BELOW] compare with. */
    val value: String = "",
)

/**
 * Lights the tile in [color] (a pastel key, a theme role or `#RRGGBB`) while [condition] holds. On a free-form
 * component, [target] says which colour the rule paints; a tile ignores it.
 */
@Serializable
data class ColorRule(
    val condition: Condition,
    val color: String,
    val target: ColorTarget = ColorTarget.BACKGROUND,
)

/** Shows [text] in place of a text component's own words while [condition] holds. */
@Serializable
data class TextRule(
    val condition: Condition,
    val text: String,
)

/** The part of a free-form component a [ColorRule] paints. */
@Serializable
enum class ColorTarget {
    /** The component's fill, its `background` style. */
    @SerialName("background") BACKGROUND,

    /** Its outline, the `borderColor` style. A component with no border width gets a 2 dp one. */
    @SerialName("border") BORDER,

    /** Its `color` prop: the words of a text or clock, an icon, a button's face, a bar's fill. */
    @SerialName("color") COLOR,
}

/**
 * Photos after the standby wait, then the screen turns off. The clock is always drawn. A blank [weatherEntity]
 * leaves the weather chip off. [immichApiKey] stays on the add-on; the copy sent to a tablet has it cleared.
 */
@Serializable
data class ScreensaverSettings(
    val enabled: Boolean = false,
    /** Minutes of screensaver before the screen turns off. 0 keeps the photos up until something wakes the tablet. */
    val minutes: Int = DEFAULT_MINUTES,
    /** [SOURCE_HA] or [SOURCE_IMMICH]. */
    val source: String = SOURCE_HA,
    /** Home Assistant media folder, such as `media-source://media_source/local/Photos`. */
    val mediaId: String? = null,
    val immichUrl: String? = null,
    val immichApiKey: String? = null,
    /** Album name. Blank uses the whole Immich library. */
    val immichAlbum: String? = null,
    /** How long each photo stays. */
    val seconds: Int = DEFAULT_SECONDS,
    /** A `weather.*` entity. Blank hides the weather chip. */
    val weatherEntity: String? = null,
) {
    fun validated(): ScreensaverSettings = copy(
        minutes = minutes.coerceIn(0, MAX_MINUTES),
        source = source.takeIf { it == SOURCE_HA || it == SOURCE_IMMICH } ?: SOURCE_HA,
        mediaId = mediaId.kept(MAX_MEDIA_ID),
        immichUrl = immichUrl.kept(MAX_URL),
        immichApiKey = immichApiKey.kept(MAX_API_KEY),
        immichAlbum = immichAlbum.kept(MAX_ALBUM),
        seconds = seconds.coerceIn(MIN_SECONDS, MAX_SECONDS),
        weatherEntity = weatherEntity.kept(MAX_ENTITY),
    )

    /** The tablet round-trips settings. A missing key must not wipe the one stored with the screen. */
    fun keepingKey(stored: ScreensaverSettings): ScreensaverSettings =
        if (immichApiKey.isNullOrBlank()) copy(immichApiKey = stored.immichApiKey) else this

    private fun String?.kept(maxLength: Int): String? =
        this?.trim()?.takeIf { it.isNotEmpty() && it.length <= maxLength }

    companion object {
        const val SOURCE_HA = "ha"
        const val SOURCE_IMMICH = "immich"
        const val DEFAULT_MINUTES = 30
        const val MAX_MINUTES = 240
        const val DEFAULT_SECONDS = 20
        const val MIN_SECONDS = 5
        const val MAX_SECONDS = 120
        const val MAX_MEDIA_ID = 400
        const val MAX_URL = 300
        const val MAX_API_KEY = 200
        const val MAX_ALBUM = 120
        const val MAX_ENTITY = 255
    }
}

@Serializable
data class ScreenSettings(
    val brightness: Int = 80,
    val darkMode: Boolean = false,
    val standbyMinutes: Int = 10,
    val standbyBrightness: Int = 0,
    /** Standby turns the screen off instead of dimming it, once the tablet allows the app to lock it. */
    val standbyScreenOff: Boolean = false,
    /** Wake from standby when the tablet's proximity sensor reports something near (a few cm on many devices). */
    val wakeOnProximity: Boolean = false,
    /** Wake from standby when the front camera sees a face (ignored without a usable front camera). */
    val wakeOnFace: Boolean = false,
    /** "HH:MM", both or neither. */
    val nightStart: String? = null,
    val nightEnd: String? = null,
    val nightBrightness: Int = 5,
    val nightDark: Boolean = true,
    /** Seconds before the screen returns to the home page; 0 is never. */
    val backToHomeSeconds: Int = 0,
    val swipe: Boolean = false,
    /** 0 follows the device, 1 locks portrait, 2 locks landscape. */
    val orientation: Int = 0,
    /** The theme the screen wears, built-in or custom. */
    val theme: String = "rpi",
    /** The theme it wears while dark (see [darkMode] and [nightDark]). */
    val darkTheme: String = "rpi",
    /** Keeps the player in front: lock task when it is the device owner, screen pinning otherwise. */
    val kiosk: Boolean = false,
    /** The digits that unlock the kiosk on the tablet; null leaves unlocking to Home Assistant. */
    val kioskPin: String? = null,
    /** Tablets showing the screen report their sensors and diagnostics to Home Assistant. */
    val reportTelemetry: Boolean = true,
    /** Tablets showing the screen also report their location; needs [reportTelemetry] and location permission. */
    val shareLocation: Boolean = false,
    /** The tablet listens for a wake word and runs Home Assistant Assist. Off until a screen turns it on. */
    val assist: Boolean = false,
    /** One of [AssistWakeWords.IDS]. Anything else becomes [AssistWakeWords.OKAY_NABU]. */
    val assistWakeWord: String = AssistWakeWords.OKAY_NABU,
    /** Assist pipeline id, or null for Home Assistant's preferred pipeline. */
    val assistPipeline: String? = null,
    val screensaver: ScreensaverSettings = ScreensaverSettings(),
) {
    /** Standby, or a screensaver that has its own timeout, turns the panel off. */
    fun wantsScreenOff(): Boolean = standbyScreenOff || (screensaver.enabled && screensaver.minutes > 0)

    /** Settings for the tablet. The Immich key stays on the add-on. */
    fun forPlayer(): ScreenSettings = copy(screensaver = screensaver.copy(immichApiKey = null))

    /** [incoming] from the tablet, keeping the stored Immich key when the tablet does not have one. */
    fun keepingSecrets(incoming: ScreenSettings): ScreenSettings =
        incoming.copy(screensaver = incoming.screensaver.keepingKey(screensaver))

    fun validated(): ScreenSettings = copy(
        kioskPin = kioskPin?.takeIf { KIOSK_PIN.matches(it) },
        theme = theme.takeIf { Theme.ID.matches(it) } ?: "rpi",
        darkTheme = darkTheme.takeIf { Theme.ID.matches(it) } ?: "rpi",
        brightness = brightness.coerceIn(1, MAX_PERCENT),
        standbyMinutes = standbyMinutes.coerceIn(0, MAX_STANDBY_MINUTES),
        standbyBrightness = standbyBrightness.coerceIn(0, MAX_PERCENT),
        nightBrightness = nightBrightness.coerceIn(0, MAX_PERCENT),
        backToHomeSeconds = backToHomeSeconds.coerceIn(0, MAX_BACK_TO_HOME_SECONDS),
        nightStart = nightStart?.takeIf { HHMM.matches(it) },
        nightEnd = nightEnd?.takeIf { HHMM.matches(it) },
        orientation = orientation.takeIf { it in setOf(0, 1, 2) } ?: 0,
        assistWakeWord = AssistWakeWords.validated(assistWakeWord),
        assistPipeline = assistPipeline?.takeIf { it.isNotBlank() && it.length <= MAX_PIPELINE_ID },
        screensaver = screensaver.validated(),
    )

    companion object {
        const val MAX_PERCENT = 100
        const val MAX_STANDBY_MINUTES = 240
        const val MAX_BACK_TO_HOME_SECONDS = 3600
        private val HHMM = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")
        val KIOSK_PIN = Regex("^\\d{4,8}$")
        const val MAX_PIPELINE_ID = 80
    }
}

@Serializable
data class TopBar(
    val show: Boolean = true,
    val clock: Boolean = true,
    /** The date beside the time; never on a narrow device. */
    val date: Boolean = true,
    val temperatureEntity: String? = null,
    val people: Boolean = true,
    /** The tablet's Wi‑Fi signal level in the header. */
    val wifi: Boolean = false,
    /** The tablet's battery level in the header. */
    val battery: Boolean = false,
    /** dp, or null for the default. Text and icons scale with it. */
    val height: Int? = null,
    /** The dark clock block's share of the screen width in percent, or null for the default. */
    val clockWidth: Int? = null,
    /** A theme role or pastel key, as [NodeStyle.background]; null is the theme's header colour. */
    val background: String? = null,
    val clockBackground: String? = null,
    /**
     * The notification bell with its unread count, or the pull tab in its place when the bell is not drawn; only on
     * tablets with the shade. Off shows neither, with or without the bar; the swipe down from the top edge stays.
     */
    val notifications: Boolean = true,
    /** Retired: the hidden bar's own tab switch, now folded into [notifications] by [validated]. */
    val tabWhenHidden: Boolean = true,
) {
    fun validated(): TopBar = copy(
        notifications = notifications && tabWhenHidden,
        tabWhenHidden = true,
        height = height?.coerceIn(MIN_HEIGHT, MAX_HEIGHT),
        clockWidth = clockWidth?.coerceIn(MIN_CLOCK_WIDTH, MAX_CLOCK_WIDTH),
        background = background?.takeIf { it.length <= Theme.MAX_ID },
        clockBackground = clockBackground?.takeIf { it.length <= Theme.MAX_ID },
    )

    companion object {
        const val MIN_HEIGHT = 24
        const val MAX_HEIGHT = 120
        const val MIN_CLOCK_WIDTH = 15
        const val MAX_CLOCK_WIDTH = 60
    }
}

/** The navigation bar, along the bottom or down the left side: one button per visible page, then Settings. */
@Serializable
data class NavBar(
    /** Off for a drawer only, or with the drawer off for no navigation at all (see [Screen.hasNavigation]). */
    val show: Boolean = true,
    /** dp, or null for the default, which is smaller on a narrow device. Text and icons scale with it. */
    val height: Int? = null,
    /** `both`, `icons` or `text`. */
    val labels: String = "both",
    /** `spread` (square buttons spaced out), `center` (packed in the middle) or `fill` (stretched to the width). */
    val layout: String = "spread",
    /** Theme roles or pastel keys, as [NodeStyle.background]; null is the theme's own. */
    val background: String? = null,
    val line: String? = null,
    val active: String? = null,
    /** The icon and name on [active], for the bottom bar only; the left bar has no fill and draws them in [active]. */
    val activeInk: String? = null,
    /**
     * `bottom`, or `left` for a column of icons over names. On a device narrower than [Grid.NARROW] the left bar is
     * drawn at the bottom. [height] and [layout] are for the bottom only.
     */
    val position: String = BOTTOM,
) {
    fun validated(): NavBar = copy(
        height = height?.coerceIn(MIN_HEIGHT, MAX_HEIGHT),
        labels = labels.takeIf { it in LABELS } ?: "both",
        layout = layout.takeIf { it in LAYOUTS } ?: "spread",
        background = background?.takeIf { it.length <= Theme.MAX_ID },
        line = line?.takeIf { it.length <= Theme.MAX_ID },
        active = active?.takeIf { it.length <= Theme.MAX_ID },
        activeInk = activeInk?.takeIf { it.length <= Theme.MAX_ID },
        position = position.takeIf { it in POSITIONS } ?: BOTTOM,
    )

    companion object {
        const val BOTTOM = "bottom"
        const val LEFT = "left"
        val POSITIONS = setOf(BOTTOM, LEFT)
        const val MIN_HEIGHT = 24
        const val MAX_HEIGHT = 160
        val LABELS = setOf("both", "icons", "text")
        val LAYOUTS = setOf("spread", "center", "fill")
    }
}

/**
 * Navigation at the side, with or without the [NavBar]: the same buttons, one per visible page, then Settings.
 * A native Material 3 modal drawer slides over the page from the menu key.
 */
@Serializable
data class Drawer(
    /** `off` or `modal`. */
    val style: String = "off",
    /** `start` (left) or `end` (right). */
    val side: String = "start",
    /** dp, or null for the default modal drawer width. */
    val width: Int? = null,
    /** Theme roles or pastel keys, as [NodeStyle.background]; null is the theme's own. */
    val background: String? = null,
    val active: String? = null,
) {
    val modal: Boolean get() = style == "modal"
    val end: Boolean get() = side == "end"

    fun validated(): Drawer {
        val style = style.takeIf { it in STYLES } ?: "off"

        return copy(
            style = style,
            side = side.takeIf { it in SIDES } ?: "start",
            width = width?.coerceIn(MIN_MODAL_WIDTH, MAX_MODAL_WIDTH),
            background = background?.takeIf { it.length <= Theme.MAX_ID },
            active = active?.takeIf { it.length <= Theme.MAX_ID },
        )
    }

    companion object {
        const val MIN_MODAL_WIDTH = 200
        const val MAX_MODAL_WIDTH = 480
        val STYLES = setOf("off", "modal")
        val SIDES = setOf("start", "end")
    }
}

/** A tablet that has said hello. Adopted players have a screen and a token. */
@Serializable
data class PlayerRecord(
    val deviceId: String,
    val name: String,
    val screenId: String? = null,
    /** SHA-256 of the token the player holds; the token itself is never stored. */
    val tokenHash: String? = null,
    val widthDp: Int = 0,
    val heightDp: Int = 0,
    val appVersion: Int = 0,
    val lastSeen: Long = 0,
    /** Whether its last hello was a small panel's ([Protocol.CAPABILITY_PANEL]). Kept for while it is offline. */
    @SerialName("panel") val isPanel: Boolean = false,
    /** The same for [Protocol.CAPABILITY_PANEL_SCROLL]. */
    @SerialName("panelScroll") val canPanelScroll: Boolean = false,
    /** The same for [Protocol.CAPABILITY_PANEL_SIGNAL]. */
    @SerialName("panelSignal") val hasPanelSignal: Boolean = false,
)
