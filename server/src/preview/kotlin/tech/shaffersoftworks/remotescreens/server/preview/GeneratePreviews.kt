package tech.shaffersoftworks.remotescreens.server.preview

import kotlinx.coroutines.runBlocking
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.render.cards.CardType
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.NodeTypes
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Tile
import java.io.File

/** Runs only in the JVM preview source set, never inside the add-on or Android player. */
fun main(args: Array<String>) = runBlocking {
    require(nodeEntities.keys == NodeTypes.ALL) {
        "Update PreviewFixtures.nodeEntities for new or removed free-form components: " +
            (NodeTypes.ALL - nodeEntities.keys) + (nodeEntities.keys - NodeTypes.ALL)
    }

    val output = PreviewOutput(File(args.first()), args.getOrElse(1) { "" })
    val home = DemoHome()
    val demo = DemoLayout.screen()

    val extraPages = listOf(
        DemoLayout.alarmPage(),
        DemoLayout.lightsPage(),
        DemoLayout.camerasPage(),
        DemoLayout.intercomPage(),
        DemoLayout.vacuumPage(),
        Page(
            id = "calendar",
            title = "Calendar",
            tiles = listOf(
                Tile(
                    id = "calendar",
                    entityId = "calendar.family",
                    full = true,
                ),
            ),
        ),
    )

    val repository = RenderDataRepository(home)
    val extras = extraPages.map { repository.loadForScreen(previewScreen(it)) }

    val data = repository.loadForScreen(demo).copy(
        lightsRooms = extras.flatMap { it.lightsRooms },
        agenda = extras.mapNotNull { it.agenda }.firstOrNull(),
    )

    val environment = PreviewEnvironment(
        originalStates = home.states.value,
        config = home.config.value,
        data = data,
        demo = demo,
        extraPages = extraPages,
    )

    for ((themeName, palette) in listOf("Dark" to Themes.RPI, "Light" to Themes.LIGHT)) {
        val session = PreviewSession(
            output = output,
            themeName = themeName,
            palette = palette,
            environment = environment,
        )

        session.screens()
        session.navigation()
        session.catalogue()
        session.components()
        session.alerts()
        session.panels()
        session.people()
    }

    panelThemes(output, environment)
    output.finish()
}

/** The themes with a panel style have a few scenarios of their own instead of the whole catalogue again. */
private fun panelThemes(output: PreviewOutput, environment: PreviewEnvironment) {
    for ((themeName, palette) in Themes.BUILTIN.values.filter { it.second.panels != null }) {
        val session = PreviewSession(
            output = output,
            themeName = themeName,
            palette = palette,
            environment = environment,
        )

        session.panelStyles()
        session.starterPages()
    }
}

internal fun validateCoverage(covered: Set<String>) {
    val expected = Catalogue.types.flatMap { (kind, spec) -> spec.sizes.map { "tile:$kind:$it" } }.toSet() +
        NodeTypes.ALL.map { "node:$it" } +
        Catalogue.types.filterValues { CardType.fromWire(it.card) != CardType.NONE && it.needsEntity }
            .keys.map { "card:$it" }

    check(covered.containsAll(expected)) { "Missing previews: ${expected - covered}" }
}
