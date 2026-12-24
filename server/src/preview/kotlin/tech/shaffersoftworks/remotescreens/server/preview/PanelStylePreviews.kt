package tech.shaffersoftworks.remotescreens.server.preview

import tech.shaffersoftworks.remotescreens.server.feature.music.MusicUiState
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Tile

/** One page of the demo screen with the bar at the left, which falls back to the bottom on a narrow [device]. */
private fun PreviewSession.besideTheBar(page: Page, label: String, device: Device, mode: String) {
    val renderInput = input(renderData = data.copy(musicUi = mapOf("ma1" to MusicUiState(listenMode = mode))))

    // The page is put first: Layoutlib paints a state layout's first state.
    val screen = demo.copy(
        pages = listOf(page) + demo.pages.filter { it.id != page.id },
        homePage = page.id,
        navBar = NavBar(position = NavBar.LEFT),
    )

    emit(group = "Panel style", label = label, renderInput = renderInput, device = device) {
        ScreenRenderer.render(screen = screen, device = device, input = renderInput)
    }
}

/** The themes with a panel style: tiles and the Music page beside the left bar, and over the bottom one. */
internal fun PreviewSession.panelStyles() {
    val wide = Device(widthDp = LARGE_WIDTH, heightDp = WALL_WIDTH, density = 1f)
    val narrow = Device(widthDp = WALL_HEIGHT, heightDp = WALL_WIDTH, density = 1f)
    val music = demo.pages.first { it.id == "music" }
    val tiles = demo.pages.first { page -> page.root == null && page.tiles.none(Tile::full) }
    val queue = MusicUiState.LISTEN_QUEUE

    besideTheBar(page = tiles, label = "Tiles", device = wide, mode = queue)
    besideTheBar(page = music, label = "Music · queue", device = wide, mode = queue)
    besideTheBar(page = music, label = "Music · search", device = wide, mode = MusicUiState.LISTEN_SEARCH)
    besideTheBar(page = tiles, label = "Tiles, narrow", device = narrow, mode = queue)
}
