@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantConfig
import tech.shaffersoftworks.remotescreens.server.data.pictures.BackgroundStore
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.chrome.bindSystem
import tech.shaffersoftworks.remotescreens.server.render.chrome.floatingMenuKey
import tech.shaffersoftworks.remotescreens.server.render.chrome.navBar
import tech.shaffersoftworks.remotescreens.server.render.chrome.navItems
import tech.shaffersoftworks.remotescreens.server.render.chrome.navRail
import tech.shaffersoftworks.remotescreens.server.render.chrome.navigationDrawer
import tech.shaffersoftworks.remotescreens.server.render.chrome.settingsCorner
import tech.shaffersoftworks.remotescreens.server.render.chrome.topBar
import tech.shaffersoftworks.remotescreens.server.render.freeform.freeForm
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.theme.Units
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.render.tiles.edgeToEdge
import tech.shaffersoftworks.remotescreens.server.render.tiles.tile
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.placeAt
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.NavigationDrawer
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Reflow
import tech.shaffersoftworks.remotescreens.shared.ScheduledHome
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.TileKind
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.scheduleFor

private const val TOP_BAR_MIN_SCALE = 0.7f
private const val MS_PER_SECOND = 1000L

/** The screen a document is built for, in density-independent pixels, and its pixel density. */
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
    /** The page the tablet opens when it wakes, or null to stay. */
    val wakePage: Int? = null,
    /** The home page by time of day; empty keeps [homePage]. */
    val homeSchedule: List<ScheduledHome> = emptyList(),
) {
    /** Every entity the document shows, as a live value or drawn into it. */
    val entities: Set<String> =
        (docContext.bindings.mapNotNull { it.entityId } + docContext.drawnDependencies.map { it.first }).toSet()

    /** The current value of every variable the document declares, computed from [states]. */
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
        bytes.contentEquals(other.bytes) && navigationDrawer == other.navigationDrawer &&
            wakePage == other.wakePage && homeSchedule == other.homeSchedule

    /**
     * Whether something drawn into the bytes (an icon, a list of modes) changed, so the document must be built again.
     */
    fun drawnContentChanged(states: Map<String, EntityState>): Boolean =
        docContext.drawnDependencies.any { (id, what, was) -> what(states[id]) != was }

    /** Whether the interval asked for with [DocContext.rebuildEvery] has passed since [builtAt]. */
    fun isTimedRefreshDue(now: Long = System.currentTimeMillis()): Boolean =
        docContext.refreshSeconds > 0 && now - builtAt > docContext.refreshSeconds * MS_PER_SECOND

    /**
     * Whether the document must be built again: drawn content changed ([drawnContentChanged]) or a timed rebuild
     * is due ([isTimedRefreshDue]). Otherwise the session only sends changed variables.
     */
    fun needsRebuild(states: Map<String, EntityState>, now: Long = System.currentTimeMillis()): Boolean =
        drawnContentChanged(states) || isTimedRefreshDue(now)
}

/** Everything a renderer reads besides the screen layout: states, language, theme and what the player supports. */
class RenderInput(
    val states: Map<String, EntityState>,
    val i18n: I18n,
    val homeAssistantConfig: HomeAssistantConfig,
    val data: RenderData,
    val palette: Palette = Themes.RPI,
    /** What the tablet's app can draw natively. A missing capability hides its feature or shows a fallback. */
    val capabilities: PlayerCapabilities = PlayerCapabilities.NONE,
    val intercom: IntercomView? = null,
) {
    /** A fresh [DocContext] for one build pass on [device]. */
    fun context(device: Device) = DocContext(
        units = Units(device.density),
        palette = palette,
        i18n = i18n,
        states = states,
        homeAssistantConfig = homeAssistantConfig,
        data = data,
        capabilities = capabilities,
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
            navRail = Grid.navRailWidth(screen.navBar, widthDp),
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
            navigationDrawer = docContext.navigationDrawer(screen = screen, pages = pages, home = home),
            wakePage = screen.pageRules.wakePage?.let(pageIndex),
            homeSchedule = screen.pageRules.scheduleFor(pageIndex),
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

        if (showBar) topBar(screen = screen, page = page, spec = spec, back = page.hidden, home = home)

        val contentH = spec.heightDp - spec.topBar - spec.navBar
        pageBackground(screen = screen, page = page, spec = spec, contentH = contentH)
        val root = page.root

        if (root != null) {
            freeForm(
                root = root,
                xDp = spec.navRail,
                yDp = spec.topBar,
                wDp = spec.contentW,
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

        if (spec.navRail > 0f) {
            navRail(bar = screen.navBar, spec = spec, items = items, pageNumber = index)
        } else if (screen.navBar.show) {
            navBar(bar = screen.navBar, spec = spec, items = items)
        }

        overBarsLayers(placed = placed, spec = spec, contentH = contentH)

        if (screen.drawer.modal) {
            if (!showBar) floatingMenuKey(drawer = screen.drawer, spec = spec)
        } else if (!screen.hasNavigation && !showBar) {
            settingsCorner(spec = spec)
        }
    }

    /** Each edge-to-edge panel's layer over the bars (see [OverBarsLayer]), kind by kind in [OVER_BARS_LAYERS]. */
    private fun DocContext.overBarsLayers(placed: List<Reflow.Placed>, spec: GridSpec, contentH: Float) {
        for ((kind, layer) in OVER_BARS_LAYERS) {
            for (placement in placed.filter { it.tile.tileKind() == kind && it.tile.edgeToEdge() }) {
                val box = tileBox(spec = spec, placement = placement, contentH = contentH)

                placeAt(0f, 0f) {
                    layer.draw(doc = this@overBarsLayers, tile = placement.tile, box = box, spec = spec)
                }
            }
        }
    }

    /** The grid's tiles, or the empty page's message; what was placed, for the layers drawn over the bars. */
    private fun DocContext.gridTiles(
        screen: Screen,
        page: Page,
        spec: GridSpec,
        pageIndex: (String) -> Int?,
        contentH: Float,
    ): List<Reflow.Placed> {
        val placed = Reflow.place(page.tiles.filter { tileUsable(it) }, screen.grid)

        if (placed.isEmpty()) emptyPage(spec, contentH)

        for (placement in placed) {
            val tile = placement.tile
            val box = tileBox(spec = spec, placement = placement, contentH = contentH)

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
    private fun DocContext.emptyPage(spec: GridSpec, contentH: Float) {
        placeAt(spec.navRail, spec.topBar) {
            rcScope.Box(
                modifier = Modifier.size(units.px(spec.contentW), units.px(contentH)),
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
                        this@emptyPage.units.px(spec.contentW * TOP_BAR_MIN_SCALE),
                    ),
                )
            }
        }
    }

    /** The page's photo, cropped to the area between the bars. Cards and full-page panels paint over it. */
    private fun DocContext.pageBackground(screen: Screen, page: Page, spec: GridSpec, contentH: Float) {
        val token = page.backgroundImage
        val source = token?.let { BackgroundStore.pictureSource(screenId = screen.id, pageId = page.id, token = it) }

        if (source != null) {
            val widthPx = units.px(spec.contentW).toInt().coerceAtLeast(1)
            val heightPx = units.px(contentH).toInt().coerceAtLeast(1)
            val slot = "bg.${page.id}"

            requestPicture(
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
                    start = units.px(spec.navRail),
                    top = units.px(spec.topBar),
                    end = 0f,
                    bottom = 0f,
                ),
            ) {
                Image(
                    image = this@pageBackground.image(name = slot, width = widthPx, height = heightPx),
                    modifier = Modifier.size(
                        this@pageBackground.units.px(spec.contentW),
                        this@pageBackground.units.px(contentH),
                    ),
                    contentScale = RcContentScale.Crop,
                )
            }
        }
    }

    private fun tileBox(spec: GridSpec, placement: Reflow.Placed, contentH: Float): TileBox {
        val tile = placement.tile
        val full = tile.full || (placement.w == spec.cols && placement.h == spec.rows)

        return if (tile.edgeToEdge()) {
            TileBox(
                x = spec.navRail,
                y = spec.topBar,
                w = spec.contentW,
                h = contentH,
                cols = placement.w,
                rows = placement.h,
                full = true,
                edge = true,
            )
        } else {
            TileBox(
                x = spec.x(placement.col),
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
}
