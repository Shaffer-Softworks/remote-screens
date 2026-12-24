package tech.shaffersoftworks.remotescreens.server.preview

import kotlinx.serialization.Serializable
import tech.shaffersoftworks.remotescreens.server.plugins.ApiJson
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.shared.NavBar
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.Page
import java.io.File

private const val STARTER_PAGES_FILE = "../tests/fixtures/starter_pages.json"
private const val KEYPAD_WIDTH = 500
private const val KEYPAD_HEIGHT = 775

/** A page the editor's `starterPages.ts` made for a screen of this size. */
@Serializable
private data class StarterSample(val widthDp: Int, val heightDp: Int, val page: Page)

/** The demo home's entity each component would be linked to, by what the component does. */
private val DEMO_LINKS = mapOf(
    "slider" to "light.living_room",
    "switch" to "light.living_room",
    "dial" to "climate.living_room",
    "choices" to "climate.living_room",
    "stepper" to "climate.living_room",
    "weather" to "weather.home",
    "forecast" to "weather.home",
    "mediabar" to "media_player.living_room",
    "graph" to "sensor.outdoor_temperature",
    "keys" to "cover.living_room_curtains",
    "image" to "camera.front_door",
)

private fun Node.linked(): Node = copy(
    bind = DEMO_LINKS[type]?.let { NodeBinding(entityId = it) },
    children = children.map { it.linked() },
)

/** [this] with the tab at [index] put first: Layoutlib paints a state layout's first state. */
private fun Node.withTabFirst(index: Int): Node = when {
    type != "tabs" -> copy(children = children.map { it.withTabFirst(index) })
    else -> {
        val order = listOf(children[index]) + children.filterIndexed { i, _ -> i != index }

        copy(children = order, props = props + ("labels" to order.joinToString(",") { it.props["label"].orEmpty() }))
    }
}

private fun PreviewSession.starterPage(page: Page, device: Device, label: String) {
    val renderInput = input()

    val screen = demo.copy(
        pages = listOf(page) + demo.pages.filter { it.id != page.id },
        homePage = page.id,
        navBar = NavBar(position = NavBar.LEFT),
    )

    emit(
        group = "Starter page",
        label = "${page.title}, $label ${device.widthDp}x${device.heightDp}",
        renderInput = renderInput,
        device = device,
    ) { ScreenRenderer.render(screen = screen, device = device, input = renderInput) }
}

/** The editor's starter pages as they are added, on a wide and two narrow screens, then linked to the demo home. */
internal fun PreviewSession.starterPages() {
    val samples = ApiJson.decodeFromString<List<StarterSample>>(File(STARTER_PAGES_FILE).readText())

    for (sample in samples) {
        val device = Device(widthDp = sample.widthDp, heightDp = sample.heightDp, density = 1f)
        starterPage(page = sample.page, device = device, label = "new")

        if (sample.widthDp < LARGE_WIDTH) {
            val keypad = Device(widthDp = KEYPAD_WIDTH, heightDp = KEYPAD_HEIGHT, density = 1f)
            starterPage(page = sample.page, device = keypad, label = "new")
        }

        val linked = sample.page.copy(root = sample.page.root?.linked())
        starterPage(page = linked, device = device, label = "linked")

        val tabs = sample.page.root?.walk()?.firstOrNull { it.type == "tabs" }?.children.orEmpty()

        for (index in 1..tabs.lastIndex) {
            val turned = linked.copy(root = linked.root?.withTabFirst(index))
            starterPage(page = turned, device = device, label = "${tabs[index].props["label"]} tab, linked")
        }
    }
}
