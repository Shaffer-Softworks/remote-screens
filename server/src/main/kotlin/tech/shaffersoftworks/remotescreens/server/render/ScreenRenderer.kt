@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.render.freeform.freeForm
import tech.shaffersoftworks.remotescreens.server.render.shell.drawShell
import tech.shaffersoftworks.remotescreens.server.render.freeform.paint
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.server.render.tiles.edgeToEdge

import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.render.tiles.tile

import tech.shaffersoftworks.remotescreens.server.data.pictures.BackgroundStore
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.fillMaxHeight
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantConfig
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.at
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.lightsDialogLayer
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.vacuumDialogLayer
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.tap
import tech.shaffersoftworks.remotescreens.server.render.widgets.weatherStateIcon
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.AssistLayout
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Reflow
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.PresenceState
import tech.shaffersoftworks.remotescreens.shared.NavigationDrawer
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind

private const val CLOCK_WIDTH_SHARE = 0.42f
private const val NAV_BOTH_ICON_SHARE = 0.4f
private const val TOP_BAR_MIN_SCALE = 0.7f
private const val CLOCK_MAX_WIDTH_DP = 350f
private const val NAV_LABEL_BASE_SP = 10f
private const val STAT_GAP_DP = 15f
private const val STAT_ICON_DP = 26f
private const val NAV_BOTH_ICON_MAX_DP = 40f
private const val STAT_ICON_GAP_DP = 4f
private const val NAV_ICON_LABEL_GAP_DP = 5f
private const val CLOCK_PAD_EXTRA_DP = 8f
private const val MS_PER_SECOND = 1000L
private const val PERCENT = 100f
private const val LAYOUT_SCALE_MAX = 2f
private const val BACK_KEY_BASE_DP = 34f
private const val BACK_KEY_INSET_DP = 6f
private const val MENU_KEY_GAP_DP = 8f

/** The device a document is built for. */
data class Device(val widthDp: Int, val heightDp: Int, val density: Float) {
    val widthPx: Int get() = (widthDp * density).toInt()
    val heightPx: Int get() = (heightDp * density).toInt()
}

/** A built document, and what it needs to stay alive: the values of its variables and the pictures it shows. */
class RenderedDoc(
    val bytes: ByteArray,
    val docContext: DocContext,
    val pageIds: List<String> = emptyList(),
    val homePage: Int = 0,
    val swipePages: List<Int> = emptyList(),
    val builtAt: Long = System.currentTimeMillis(),
    val navigationDrawer: NavigationDrawer? = null,
) {
    val entities: Set<String> =
        (docContext.bindings.mapNotNull { it.entityId } + docContext.structure.map { it.first }).toSet()

    fun vars(states: Map<String, EntityState>): Map<String, VarValue> {
        val out = LinkedHashMap<String, VarValue>()

        for (binding in docContext.bindings) {
            for (value in runCatching { binding.compute(states) }.getOrDefault(emptyList())) {
                if (docContext.declares(value.name)) out[value.name] = value
            }
        }

        return out
    }

    /**
     * For each predicted action: the values that will change once Home Assistant has done it.
     * [predictState] returns null when the next state cannot be told.
     */
    fun predictions(
        states: Map<String, EntityState>,
        predictState: (ActionRef, EntityState) -> EntityState?,
    ): Map<String, List<VarValue>> {
        val now = vars(states)
        val out = LinkedHashMap<String, List<VarValue>>()

        for ((meta, pair) in docContext.predicted) {
            val (ref, entityId) = pair
            val next = states[entityId]?.let { predictState(ref, it) } ?: continue
            val after = HashMap(states).also { it[entityId] = next }

            val changed = docContext.bindings.filter { it.entityId == entityId }
                .flatMap { runCatching { it.compute(after) }.getOrDefault(emptyList()) }
                .filter { docContext.declares(it.name) && now[it.name] != it }

            if (changed.isNotEmpty()) out[meta] = changed
        }

        return out
    }

    /** Native metadata participates in document identity even when remote drawing bytes are unchanged. */
    fun hasSameContent(other: RenderedDoc): Boolean =
        bytes.contentEquals(other.bytes) && navigationDrawer == other.navigationDrawer

    /** Whether a structural entity changed, so the document must be built again. */
    fun structureChanged(states: Map<String, EntityState>): Boolean =
        docContext.structure.any { (id, what, was) -> what(states[id]) != was }

    /** Whether a timed refresh (forecast, to-do list, …) is due. */
    fun isTimedRefreshDue(now: Long = System.currentTimeMillis()): Boolean =
        docContext.refreshSeconds > 0 && now - builtAt > docContext.refreshSeconds * MS_PER_SECOND

    /** Whether something drawn into the document (not a variable) has changed, so it must be built again. */
    fun stale(states: Map<String, EntityState>, now: Long = System.currentTimeMillis()): Boolean =
        structureChanged(states) || isTimedRefreshDue(now)
}

class RenderInput(
    val states: Map<String, EntityState>,
    val i18n: I18n,
    val homeAssistantConfig: HomeAssistantConfig,
    val data: RenderData,
    val palette: Palette = Themes.RPI,
    val supportsCalendarDialogs: Boolean = false,
    val supportsEnergyDashboard: Boolean = false,
    val supportsAssist: Boolean = false,
    val intercom: IntercomView? = null,
) {
    fun context(device: Device) = DocContext(
        units = Units(device.density),
        palette = palette,
        i18n = i18n,
        states = states,
        homeAssistantConfig = homeAssistantConfig,
        data = data,
        supportsCalendarDialogs = supportsCalendarDialogs,
        supportsEnergyDashboard = supportsEnergyDashboard,
        supportsAssist = supportsAssist,
        intercom = intercom,
    )
}

object ScreenRenderer {
    /**
     * Every page of [screen] in one document, the page shown chosen by the named integer `page`.
     * [initialPage] is the page the tablet is on, so a rebuild does not flash the home page before the player
     * restores it.
     */
    fun render(screen: Screen, device: Device, input: RenderInput, initialPage: Int = 0): RenderedDoc {
        val pages = screen.pages.ifEmpty { listOf(Page("home", input.i18n.t("state.home"))) }
        val pageIndex: (String) -> Int? = { id -> pages.indexOfFirst { it.id == id }.takeIf { it >= 0 } }
        val home = pageIndex(screen.homePage) ?: 0
        val pageCount = pages.size.coerceAtLeast(1)
        val startPage = initialPage.coerceIn(0, pageCount - 1)
        val visible = pages.withIndex().filter { !it.value.hidden }.map { it.index }
        val showBar = screen.topBar.show
        val widthDp = device.widthDp.toFloat()
        val topBar = Grid.topBarHeight(screen.topBar)
        val navBar = Grid.navBarHeight(screen.navBar, widthDp)

        val spec = Grid.spec(
            size = screen.grid,
            widthDp = widthDp,
            heightDp = device.heightDp.toFloat(),
            topBar = topBar,
            navBar = navBar,
        )

        val (bytes, docContext) = DocContext.build(
            widthPx = device.widthPx,
            heightPx = device.heightPx,
            description = screen.name,
            newContext = { input.context(device) },
        ) { docContext ->
            docContext.bindSystem(screen)
            val page = docContext.int(Vars.PAGE, startPage)

            Box(Modifier.fillMaxSize().background(docContext.role(Role.PAGE))) {
                StateLayout(page, Modifier.fillMaxSize()) {
                    pages.forEachIndexed { pageNumber, screenPage ->
                        Box(Modifier.fillMaxSize()) {
                            docContext.page(
                                screen = screen,
                                page = screenPage,
                                index = pageNumber,
                                spec = spec,
                                pageIndex = pageIndex,
                                visible = visible,
                                home = home,
                                showBar = showBar,
                            )
                        }
                    }
                }
            }
        }

        return RenderedDoc(
            bytes = bytes,
            docContext = docContext,
            pageIds = pages.map { it.id },
            homePage = home,
            swipePages = visible,
            navigationDrawer = if (screen.shell == Screen.PAGES) {
                docContext.navigationDrawer(screen = screen, pages = pages, home = home)
            } else {
                null
            },
        )
    }

    private fun DocContext.page(
        screen: Screen,
        page: Page,
        index: Int,
        spec: GridSpec,
        pageIndex: (String) -> Int?,
        visible: List<Int>,
        home: Int,
        showBar: Boolean,
    ) {
        renderingPage = index

        if (screen.shell != Screen.PAGES) {
            drawShell(
                screen = screen,
                page = page,
                index = index,
                spec = spec,
                pageIndex = pageIndex,
                visible = visible,
                home = home,
            )

            return
        }

        if (showBar) topBar(screen = screen, page = page, spec = spec, back = page.hidden, home = home)

        val contentH = spec.heightDp - spec.topBar - spec.navBar
        pageBackground(screen = screen, page = page, spec = spec, contentH = contentH)
        val root = page.root

        if (root != null) {
            freeForm(
                root = root,
                xDp = 0f,
                yDp = spec.topBar,
                wDp = spec.widthDp,
                hDp = contentH,
                pageIndex = pageIndex,
            ) { id -> screen.pages.firstOrNull { it.id == id }?.title }
        }

        val placed = if (root == null) {
            gridTiles(screen = screen, page = page, spec = spec, pageIndex = pageIndex, contentH = contentH)
        } else {
            emptyList()
        }

        val items = navItems(screen = screen, visible = visible, current = index, home = home)

        if (screen.navBar.show) navBar(bar = screen.navBar, spec = spec, items = items)

        for (placement in placed.filter { it.tile.tileKind() == TileKind.LIGHTS && it.tile.edgeToEdge() }) {
            val box = tileBox(spec = spec, placement = placement, contentH = contentH)

            at(0f, 0f) {
                lightsDialogLayer(
                    tile = placement.tile,
                    box = box,
                    screenW = spec.widthDp,
                    screenH = spec.heightDp,
                )
            }
        }

        for ((tile) in placed.filter { it.tile.tileKind() == TileKind.VACUUM && it.tile.edgeToEdge() }) {
            at(0f, 0f) {
                vacuumDialogLayer(tile = tile, screenW = spec.widthDp)
            }
        }

        if (screen.drawer.modal) {
            if (!showBar) floatingMenuKey(drawer = screen.drawer, spec = spec)
        }
    }

    /** The grid's tiles, or the empty page's message; what was placed, for the layers drawn over the bars. */
    internal fun DocContext.gridTiles(
        screen: Screen,
        page: Page,
        spec: GridSpec,
        pageIndex: (String) -> Int?,
        contentH: Float,
        originX: Float = 0f,
    ): List<Reflow.Placed> {
        val placed = Reflow.place(page.tiles.filter { tileUsable(it) }, screen.grid)

        if (placed.isEmpty()) emptyPage(spec = spec, contentH = contentH, originX = originX)

        for (placement in placed) {
            val tile = placement.tile
            val box = tileBox(spec = spec, placement = placement, contentH = contentH, originX = originX)

            val named = if (tile.tileKind() == TileKind.NAV && tile.name == null) {
                tile.copy(
                    name = screen.pages.firstOrNull { it.id == tile.options["page"] }?.title,
                )
            } else {
                tile
            }

            tile(tile = named, box = box, pageIndex = pageIndex)
        }

        return placed
    }

    /** The message shown on a page with no tiles. */
    internal fun DocContext.emptyPage(spec: GridSpec, contentH: Float, originX: Float = 0f) {
        at(originX, spec.topBar) {
            rcScope.Box(
                modifier = Modifier.size(units.px(spec.widthDp), units.px(contentH)),
                horizontal = RcHorizontalPositioning.Center,
                vertical = RcVerticalPositioning.Center,
            ) {
                this@emptyPage.label(
                    text = this@emptyPage.i18n.t("ui.empty_page"),
                    sp = Type.TITLE,
                    color = this@emptyPage.role(Role.INK_SOFT),
                    align = RcTextAlign.Center,
                    lines = 3,
                    modifier = Modifier.width(
                        this@emptyPage.units.px(spec.widthDp * TOP_BAR_MIN_SCALE),
                    ),
                )
            }
        }
    }

    /** The page's photo, cropped to the area between the bars. Cards and full-page panels paint over it. */
    internal fun DocContext.pageBackground(
        screen: Screen,
        page: Page,
        spec: GridSpec,
        contentH: Float,
        originX: Float = 0f,
    ) {
        val token = page.backgroundImage
        val source = token?.let { BackgroundStore.pictureSource(screenId = screen.id, pageId = page.id, token = it) }

        if (source != null) {
            val widthPx = units.px(spec.widthDp).toInt().coerceAtLeast(1)
            val heightPx = units.px(contentH).toInt().coerceAtLeast(1)
            val slot = "bg.${page.id}"

            picture(
                PictureSlot(
                    name = slot,
                    source = source,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    refreshSeconds = 0,
                    crop = true,
                ),
            )

            rcScope.Box(
                Modifier.fillMaxSize().padding(
                    start = units.px(originX),
                    top = units.px(spec.topBar),
                    end = 0f,
                    bottom = 0f,
                ),
            ) {
                Image(
                    image = this@pageBackground.image(name = slot, width = widthPx, height = heightPx),
                    modifier = Modifier.size(
                        this@pageBackground.units.px(spec.widthDp),
                        this@pageBackground.units.px(contentH),
                    ),
                    contentScale = RcContentScale.Crop,
                )
            }
        }
    }

    internal fun tileBox(
        spec: GridSpec,
        placement: Reflow.Placed,
        contentH: Float,
        originX: Float = 0f,
    ): TileBox {
        val tile = placement.tile
        val full = tile.full || (placement.w == spec.cols && placement.h == spec.rows)

        return if (tile.edgeToEdge()) {
            TileBox(
                x = originX,
                y = spec.topBar,
                w = spec.widthDp,
                h = contentH,
                cols = placement.w,
                rows = placement.h,
                full = true,
                edge = true,
            )
        } else {
            TileBox(
                x = originX + spec.x(placement.col),
                y = spec.y(placement.row),
                w = spec.w(placement.w),
                h = spec.h(placement.h),
                cols = placement.w,
                rows = placement.h,
                full = full,
            )
        }
    }

    private fun DocContext.tileUsable(tile: Tile): Boolean {
        val spec = Catalogue.of(tile.effectiveKind())

        return spec != null && (tile.entityId != null || !spec.needsEntity)
    }

    /**
     * The RPI header: the time and date on a dark block at the left, the outdoor temperature and who is home at the
     * right. A hidden page puts a Back key and its title in between. Text and icons grow and shrink with the bar.
     */
    private fun DocContext.topBar(
        screen: Screen,
        page: Page,
        spec: GridSpec,
        back: Boolean,
        home: Int,
    ) {
        val bar = screen.topBar
        val ink = role(Role.INK)
        val layoutScale = (spec.topBar / Grid.TOP_BAR).coerceIn(TOP_BAR_MIN_SCALE, LAYOUT_SCALE_MAX)
        val headerSp = HEADER_SP * layoutScale

        val clockW = bar.clockWidth?.let { spec.widthDp * it / PERCENT } ?: minOf(
            CLOCK_MAX_WIDTH_DP,
            spec.widthDp * CLOCK_WIDTH_SHARE,
        )

        val background = bar.background?.let { paint(it) } ?: role(Role.HEADER)
        val clockBackground = bar.clockBackground?.let { paint(it) } ?: role(Role.HEADER_DARK)
        val keyDp = minOf(BACK_KEY_BASE_DP * layoutScale, spec.topBar - BACK_KEY_INSET_DP)
        val drawer = screen.drawer

        rcScope.Row(
            Modifier.size(units.px(spec.widthDp), units.px(spec.topBar)).background(background),
            vertical = RcVerticalPositioning.Center,
        ) {
            val doc = this@topBar
            doc.menuKey(drawer = drawer, end = false, sizeDp = keyDp, gapDp = MENU_KEY_GAP_DP)

            if (bar.clock) {
                Row(
                    modifier = Modifier.width(
                        doc.units.px(clockW),
                    ).fillMaxHeight().background(clockBackground),
                    horizontal = RcRowHorizontalPositioning.SpaceEvenly,
                    vertical = RcVerticalPositioning.Center,
                ) {
                    doc.label(text = doc.text(Vars.TIME), sp = headerSp, color = ink, weight = Weight.BOLD)

                    if (bar.date && spec.widthDp >= Grid.NARROW) {
                        doc.label(
                            text = doc.text(Vars.DAY),
                            sp = headerSp,
                            color = ink,
                        )
                    }
                }
            }

            Spacer(Modifier.width(doc.units.px(spec.padding + CLOCK_PAD_EXTRA_DP)))

            Row(Modifier.horizontalWeight(1f), vertical = RcVerticalPositioning.Center) {
                if (back) {
                    val backRef = ActionRef(tile = "_", verb = "back", arg = home.toString())

                    doc.key(
                        ref = backRef,
                        icon = "arrow-left",
                        heightDp = keyDp,
                        widthDp = keyDp,
                        round = true,
                    )

                    Spacer(Modifier.width(doc.units.px(NAV_LABEL_BASE_SP * layoutScale)))
                    doc.label(text = page.title, sp = Type.TITLE * layoutScale, color = ink, weight = Weight.MEDIUM)
                }
            }

            doc.topBarTrailing(screen = screen, headerSp = headerSp, layoutScale = layoutScale, ink = ink)

            if (!doc.menuKey(drawer = drawer, end = true, sizeDp = keyDp, gapDp = MENU_KEY_GAP_DP)) {
                Spacer(Modifier.width(doc.units.px(NAV_ICON_LABEL_GAP_DP)))
            }
        }
    }

    /** Outdoor temperature, people at home, Wi‑Fi and battery on the right of the header. */
    private fun DocContext.topBarTrailing(screen: Screen, headerSp: Float, layoutScale: Float, ink: RcColor) {
        val bar = screen.topBar

        if (screen.settings.assist) topBarAssistMic(layoutScale)

        val temperatureEntity = bar.temperatureEntity

        if (temperatureEntity != null) {
            val entityState = states[temperatureEntity]

            if (entityState?.domain == Domain.WEATHER) {
                weatherStateIcon(
                    condition = entityState.state,
                    sizeDp = STAT_ICON_DP * layoutScale,
                    fallbackColor = ink,
                )

                rcScope.Spacer(Modifier.width(units.px(STAT_ICON_GAP_DP * layoutScale)))
                label(text = text(Vars.TEMP), sp = headerSp, color = ink)
                rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
            } else {
                topBarStat(
                    icon = "thermometer",
                    value = Vars.TEMP,
                    headerSp = headerSp,
                    layoutScale = layoutScale,
                    ink = ink,
                    iconColor = role(Role.BLUE),
                )
            }
        }

        if (bar.people) {
            topBarStat(
                icon = "home-account",
                value = Vars.PEOPLE,
                headerSp = headerSp,
                layoutScale = layoutScale,
                ink = ink,
            )
        }

        if (bar.wifi) {
            topBarStat(
                icon = "wifi",
                value = Vars.WIFI,
                headerSp = headerSp,
                layoutScale = layoutScale,
                ink = ink,
            )
        }

        if (bar.battery) topBarBattery(headerSp = headerSp, layoutScale = layoutScale, ink = ink)
    }

    /** Assist microphone, same size as the other header icons. A tap mutes. */
    private fun DocContext.topBarAssistMic(layoutScale: Float) {
        val sizeDp = STAT_ICON_DP * layoutScale
        val tint = role(Role.ACCENT_SOFT)

        rcScope.Box(
            tap(
                modifier = Modifier.size(units.px(sizeDp), units.px(sizeDp)),
                ref = ActionRef(tile = "_", verb = "assist"),
            ),
        ) {
            icon(
                name = "microphone",
                sizeDp = sizeDp,
                color = tint,
                visible = int(name = AssistLayout.MIC_VARIABLE, initial = AssistLayout.VISIBLE),
            )

            icon(
                name = "microphone-off",
                sizeDp = sizeDp,
                color = tint,
                visible = int(name = AssistLayout.MUTED_VARIABLE, initial = AssistLayout.GONE),
            )
        }

        rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
    }

    /** An icon and a value on the right of the header, with the usual gap after it. */
    private fun DocContext.topBarStat(
        icon: String,
        value: String,
        headerSp: Float,
        layoutScale: Float,
        ink: RcColor,
        iconColor: RcColor = role(Role.ACCENT_SOFT),
    ) {
        this.icon(name = icon, sizeDp = STAT_ICON_DP * layoutScale, color = iconColor)
        rcScope.Spacer(Modifier.width(units.px(STAT_ICON_GAP_DP * layoutScale)))
        label(text = text(value), sp = headerSp, color = ink)
        rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
    }

    /** Battery level with the idle / charging icons swapped by visibility. */
    private fun DocContext.topBarBattery(headerSp: Float, layoutScale: Float, ink: RcColor) {
        val tint = role(Role.ACCENT_SOFT)

        rcScope.Box(
            Modifier.size(
                units.px(STAT_ICON_DP * layoutScale),
                units.px(STAT_ICON_DP * layoutScale),
            ),
        ) {
            icon(
                name = "battery",
                sizeDp = STAT_ICON_DP * layoutScale,
                color = tint,
                visible = int(Vars.BATTERY_IDLE),
            )

            icon(
                name = "battery-charging",
                sizeDp = STAT_ICON_DP * layoutScale,
                color = tint,
                visible = int(Vars.BATTERY_CHARGING),
            )
        }

        rcScope.Spacer(Modifier.width(units.px(STAT_ICON_GAP_DP * layoutScale)))
        label(text = text(Vars.BATTERY), sp = headerSp, color = ink)
        rcScope.Spacer(Modifier.width(units.px(STAT_GAP_DP * layoutScale)))
    }

    /**
     * The RPI navigation bar: a teal line over a dark row of buttons, one per visible page and Settings last, the
     * current page's button filled teal. Square buttons narrow when there are more than the width holds.
     */
    private fun DocContext.navBar(bar: NavBar, spec: GridSpec, items: List<NavItem>) {
        val barH = spec.navBar - NAV_LINE
        val count = items.size

        val buttonW = if (bar.layout == "fill") {
            spec.widthDp / count
        } else {
            minOf(
                barH,
                spec.widthDp / count,
            )
        }

        val layoutScale = barH / (Grid.navBar(spec.widthDp) - NAV_LINE)

        val style = NavStyle(
            labels = bar.labels,
            layoutScale = layoutScale,
            on = bar.active?.let { paint(it) } ?: role(Role.NAV_ON),
        )

        val lineColor = bar.line?.let { paint(it) } ?: role(Role.NAV_LINE)
        val background = bar.background?.let { paint(it) } ?: role(Role.NAV)

        at(
            0f,
            spec.heightDp - spec.navBar,
        ) { rcScope.Column(Modifier.size(units.px(spec.widthDp), units.px(spec.navBar))) {
            val doc = this@navBar

            Box(
                Modifier.size(
                    doc.units.px(spec.widthDp),
                    doc.units.px(NAV_LINE),
                ).background(lineColor),
            )

            Row(
                modifier = Modifier.size(
                    doc.units.px(spec.widthDp),
                    doc.units.px(barH),
                ).background(background),
                horizontal = navArrangement(bar.layout, count),
                vertical = RcVerticalPositioning.Center,
            ) {
                for (item in items) doc.navButton(item = item, wDp = buttonW, hDp = barH, style = style)
            }
        } }
    }

    /** A button per visible page, the current one lit, then Settings for the bottom navigation bar. */
    private fun DocContext.navItems(screen: Screen, visible: List<Int>, current: Int, home: Int): List<NavItem> =
        visible.map { pageNumber ->
            val page = screen.pages[pageNumber]

            NavItem(
                title = page.title,
                icon = page.icon ?: if (pageNumber == home) "home" else "view-dashboard",
                ref = ActionRef(tile = "_", verb = "page", arg = pageNumber.toString()),
                isCurrent = pageNumber == current,
            )
        } + NavItem(
            title = i18n.t("ui.settings"),
            icon = "cog",
            ref = ActionRef("_", "settings"),
            isCurrent = false,
        )

    /** Spread out spaces the buttons apart, centred packs them in the middle, fill stretches them to the width. */
    private fun navArrangement(layout: String, count: Int) = when {
        layout == "center" -> RcRowHorizontalPositioning.Center
        layout == "fill" -> RcRowHorizontalPositioning.Start
        count > 2 -> RcRowHorizontalPositioning.SpaceBetween
        else -> RcRowHorizontalPositioning.SpaceEvenly
    }

    /** How navigation buttons look: icon, word or both, scaled against the default bar. */
    private class NavStyle(val labels: String, val layoutScale: Float, val on: RcColor)

    private fun DocContext.navButton(item: NavItem, wDp: Float, hDp: Float, style: NavStyle) {
        val icon = item.icon
        var modifier = Modifier.size(units.px(wDp), units.px(hDp))

        if (item.isCurrent) modifier = modifier.background(style.on)

        rcScope.Column(
            modifier = tap(modifier, item.ref),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcColumnVerticalPositioning.Center,
        ) {
            val doc = this@navButton
            val word = item.title.uppercase(doc.i18n.locale)
            val wordW = Modifier.width(doc.units.px(wDp - STAT_ICON_GAP_DP))
            // Icon and label stay page ink on the teal pill (selected does not flip to KEY_ON_INK).
            val ink = doc.role(Role.INK)

            when (style.labels) {
                "icons" -> doc.icon(
                    name = icon,
                    sizeDp = minOf(NAV_ICON_ONLY_MAX, hDp * NAV_ICON_ONLY_SHARE),
                    color = ink
                )
                "text" -> {
                    val sp = (NAV_WORD_ONLY_SP * style.layoutScale).coerceIn(
                        NAV_WORD_ONLY_MIN_SP,
                        NAV_WORD_ONLY_MAX_SP,
                    )

                    doc.label(
                        text = word,
                        sp = sp,
                        color = ink,
                        weight = Weight.MEDIUM,
                        lines = 2,
                        align = RcTextAlign.Center,
                        modifier = wordW,
                    )
                }
                else -> {
                    doc.icon(name = icon, sizeDp = minOf(NAV_BOTH_ICON_MAX_DP, hDp * NAV_BOTH_ICON_SHARE), color = ink)

                    Spacer(
                        Modifier.height(
                            doc.units.px(
                                NAV_ICON_LABEL_GAP_DP * style.layoutScale.coerceAtMost(
                                    NAV_GAP_MAX_SCALE,
                                ),
                            ),
                        ),
                    )

                    val sp = (NAV_LABEL_BASE_SP * style.layoutScale).coerceIn(
                        NAV_LABEL_MIN_SP,
                        NAV_LABEL_MAX_SP,
                    )

                    doc.label(text = word, sp = sp, color = ink, align = RcTextAlign.Center, modifier = wordW)
                }
            }
        }
    }

    private const val HEADER_SP = 20f
    private const val NAV_LINE = 2f
    private const val NAV_ICON_ONLY_MAX = 48f
    private const val NAV_ICON_ONLY_SHARE = 0.55f
    private const val NAV_WORD_ONLY_SP = 14f
    private const val NAV_WORD_ONLY_MIN_SP = NAV_LABEL_BASE_SP
    private const val NAV_WORD_ONLY_MAX_SP = 24f
    private const val NAV_LABEL_MIN_SP = 9f
    private const val NAV_LABEL_MAX_SP = 16f
    private const val NAV_GAP_MAX_SCALE = 1.5f

    /** The clock, the outdoor temperature and who is home: values every page shows. */
    private fun DocContext.bindSystem(screen: Screen) {
        val tempEntity = screen.topBar.temperatureEntity

        if (tempEntity != null && states[tempEntity]?.domain == Domain.WEATHER) {
            structural(tempEntity) { it?.state.orEmpty() }
        }

        bind(tempEntity) { states ->
            val entityState = tempEntity?.let { states[it] }

            val text = when {
                entityState == null -> ""
                entityState.domain == Domain.WEATHER ->
                    entityState.weather.temperature?.let { i18n.number(it, 0) + "°" }.orEmpty()
                else -> entityState.numericState()?.let { i18n.number(
                    it,
                    0,
                ) + "°" } ?: entityState.state
            }

            listOf(VarValue.string(Vars.TEMP, text))
        }

        for (personId in states.keys.filter(Domain.PERSON::owns)) {
            bind(personId) { emptyList() }
        }

        bind(null) { states ->
            val home = states.values.count { it.domain == Domain.PERSON && it.presenceState == PresenceState.HOME }
            listOf(VarValue.string(Vars.PEOPLE, home.toString()))
        }
    }
}
