package tech.shaffersoftworks.remotescreens.server.render.shell

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.freeform.freeForm
import tech.shaffersoftworks.remotescreens.server.render.panels.lights.lightsDialogLayer
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.vacuumDialogLayer
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.tiles.edgeToEdge
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.at
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.tap
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.GridSpec
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TileKind

/**
 * Dashboard or Home board: chrome stays put, the home page is the designed body, and any other page
 * fills the area beside or under that chrome.
 */
internal fun DocContext.drawShell(
    screen: Screen,
    page: Page,
    index: Int,
    spec: GridSpec,
    pageIndex: (String) -> Int?,
    visible: List<Int>,
    home: Int,
) {
    val frame = shellFrame(shell = screen.shell, widthDp = spec.widthDp, heightDp = spec.heightDp)
    val links = shellLinks(screen = screen, visible = visible, current = index, home = home)
    bindShellFacts()

    if (index == home) {
        shellHome(screen = screen, frame = frame, links = links)
    } else {
        insetPage(
            screen = screen,
            page = page,
            spec = spec,
            frame = frame,
            pageIndex = pageIndex,
        )
    }

    shellChrome(screen = screen, spec = spec, links = links)
}

private fun DocContext.shellLinks(
    screen: Screen,
    visible: List<Int>,
    current: Int,
    home: Int,
): List<ShellLink> = visible.map { pageNumber ->
    val page = screen.pages[pageNumber]

    ShellLink(
        title = page.title,
        icon = page.icon ?: if (pageNumber == home) "home" else "view-dashboard",
        ref = ActionRef(tile = "_", verb = "page", arg = pageNumber.toString()),
        isCurrent = pageNumber == current,
    )
} + ShellLink(
    title = i18n.t("ui.settings"),
    icon = "cog",
    ref = ActionRef("_", "settings"),
    isCurrent = false,
)

private fun DocContext.shellChrome(screen: Screen, spec: GridSpec, links: List<ShellLink>) {
    if (screen.shell == Screen.DASHBOARD) {
        rail(heightDp = spec.heightDp, links = links)
    } else {
        header(screen = screen, widthDp = spec.widthDp, links = links)
    }
}

private fun DocContext.rail(heightDp: Float, links: List<ShellLink>) {
    val pages = links.dropLast(1)
    val settings = links.last()

    rcScope.Column(
        modifier = Modifier.size(units.px(ShellMetrics.RAIL_DP), units.px(heightDp))
            .background(role(Role.NAV)),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Top,
    ) {
        val doc = this@rail

        for (link in pages) doc.shellIcon(link = link)

        Spacer(Modifier.verticalWeight(1f))
        doc.shellIcon(link = settings)
    }
}

private fun DocContext.header(screen: Screen, widthDp: Float, links: List<ShellLink>) {
    rcScope.Row(
        modifier = Modifier.size(units.px(widthDp), units.px(ShellMetrics.HEADER_DP))
            .background(role(Role.HEADER)),
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@header

        Spacer(Modifier.width(doc.units.px(ShellMetrics.PAD_DP)))
        doc.label(text = screen.name, sp = Type.TITLE, color = doc.role(Role.INK), weight = Weight.MEDIUM)
        Spacer(Modifier.horizontalWeight(1f))
        doc.label(text = doc.text(Vars.SHELL_PEOPLE), sp = Type.BODY, color = doc.role(Role.INK_SOFT))
        Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

        for (link in links.take(ShellMetrics.MAX_DESTINATIONS)) doc.shellIcon(link = link)
    }
}

private fun DocContext.shellIcon(link: ShellLink) {
    var modifier = Modifier.size(units.px(ShellMetrics.HEADER_ICON_DP), units.px(ShellMetrics.HEADER_ICON_DP))

    if (link.isCurrent) modifier = modifier.background(role(Role.ACCENT))

    rcScope.Box(
        modifier = tap(modifier, link.ref),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcVerticalPositioning.Center,
    ) {
        this@shellIcon.icon(
            name = link.icon,
            sizeDp = ShellMetrics.ICON_DP,
            color = this@shellIcon.role(Role.INK),
        )
    }
}

private fun DocContext.insetPage(
    screen: Screen,
    page: Page,
    spec: GridSpec,
    frame: ShellFrame,
    pageIndex: (String) -> Int?,
) {
    val contentSpec = Grid.spec(
        size = screen.grid,
        widthDp = frame.contentW,
        heightDp = spec.heightDp,
        topBar = frame.contentY,
        navBar = 0f,
    )

    val contentH = spec.heightDp - frame.contentY

    with(ScreenRenderer) {
        this@insetPage.pageBackground(
            screen = screen,
            page = page,
            spec = contentSpec,
            contentH = contentH,
            originX = frame.contentX,
        )
    }

    val root = page.root

    if (root != null) {
        freeForm(
            root = root,
            xDp = frame.contentX,
            yDp = frame.contentY,
            wDp = frame.contentW,
            hDp = frame.contentH,
            pageIndex = pageIndex,
        ) { id -> screen.pages.firstOrNull { it.id == id }?.title }
    }

    val placed = if (root == null) {
        with(ScreenRenderer) {
            this@insetPage.gridTiles(
                screen = screen,
                page = page,
                spec = contentSpec,
                pageIndex = pageIndex,
                contentH = contentH,
                originX = frame.contentX,
            )
        }
    } else {
        emptyList()
    }

    for (placement in placed.filter { it.tile.tileKind() == TileKind.LIGHTS && it.tile.edgeToEdge() }) {
        val box = with(ScreenRenderer) {
            tileBox(spec = contentSpec, placement = placement, contentH = contentH, originX = frame.contentX)
        }

        at(0f, 0f) {
            lightsDialogLayer(tile = placement.tile, box = box, screenW = spec.widthDp, screenH = spec.heightDp)
        }
    }

    for ((tile) in placed.filter { it.tile.tileKind() == TileKind.VACUUM && it.tile.edgeToEdge() }) {
        at(0f, 0f) { vacuumDialogLayer(tile = tile, screenW = spec.widthDp) }
    }
}
