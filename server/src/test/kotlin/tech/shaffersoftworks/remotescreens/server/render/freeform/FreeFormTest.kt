package tech.shaffersoftworks.remotescreens.server.render.freeform


import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.DrawTextAnchored
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import io.ktor.server.plugins.BadRequestException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureSource
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.player.action.TapMemory
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveVideo
import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.service.validation.ScreenValidator
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.MAX_NODE_DEPTH
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.NodeStyle
import tech.shaffersoftworks.remotescreens.shared.NodeTypes
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TapAction
import tech.shaffersoftworks.remotescreens.shared.TapType
import tech.shaffersoftworks.remotescreens.shared.Tile
import java.io.ByteArrayInputStream
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val ORANGE_RED = 255
private const val ORANGE_GREEN = 128
private const val ORANGE_BLUE = 0

open class FreeFormFixture {
    protected val ha = DemoHome()
    protected val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    protected val tablet = Device(1280, 800, 1.5f)

    protected fun input() = RenderInput(ha.states.value, i18n, ha.config.value, RenderData())
    protected val Role.argb: Int get() = Themes.RPI[this]
    protected val Pastel.argb: Int get() = Themes.RPI[this]

    protected fun parse(bytes: ByteArray) = CoreDocument().also { it.initFromBuffer(
        RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes)),
    ) }

    protected fun screen(root: Node) = Screen(
        "s",
        "Free",
        pages = listOf(Page("home", "Home", root = root), Page("two", "Two")),
    )

    protected val everyType = Node(
        "root",
        "column",
        size = NodeSize("fill", "fill"),
        style = NodeStyle(padding = 16f),
        props = mapOf("gap" to "8"),
        children = listOf(
            Node(
                "title",
                "text",
                props = mapOf(
                    "text" to "Hello",
                    "fontSize" to "28",
                    "weight" to "700",
                    "color" to "accent",
                ),
            ),
            Node(
                "temp",
                "text",
                bind = NodeBinding("sensor.kitchen_temperature", "value", prefix = "Kitchen "),
            ),
            Node("row", "row", size = NodeSize(
                "fill",
                "weight:1",
            ), props = mapOf(
                "arrangement" to "spaceBetween",
                "alignment" to "center",
            ), children = listOf(
                Node(
                    "bulb",
                    "icon",
                    bind = NodeBinding("light.table_lamp"),
                    props = mapOf("iconOn" to "lightbulb-on"),
                ),
                Node(
                    "go",
                    "button",
                    props = mapOf("text" to "Page two", "icon" to "arrow-right"),
                    tap = TapAction(TapType.PAGE, page = "two"),
                ),
                Node("sp", "spacer", size = NodeSize("weight:1", "wrap")),
                Node(
                    "card",
                    "tile",
                    size = NodeSize("dp:240", "fill"),
                    tile = Tile("t1", entityId = "light.kitchen"),
                ),
            )),
            Node("div", "divider"),
            Node("box", "box", size = NodeSize(
                "fill",
                "dp:80",
            ), style = NodeStyle(
                background = "card",
                corner = 12f,
            ), props = mapOf("alignment" to "center"), children = listOf(
                Node(
                    "level",
                    "slider",
                    size = NodeSize("dp:300", "wrap"),
                    bind = NodeBinding("light.living_room"),
                ),
            )),
            Node(
                "cam",
                "image",
                size = NodeSize("dp:160", "dp:90"),
                bind = NodeBinding("camera.front_door"),
            ),
            Node("more", "row", size = NodeSize(
                "fill",
                "wrap",
            ), props = mapOf("gap" to "8"), children = listOf(
                Node("clk", "clock", props = mapOf("show" to "both", "fontSize" to "32")),
                Node("pill", "badge", bind = NodeBinding("light.kitchen")),
                Node("who", "avatar", bind = NodeBinding("person.alex")),
                Node("sw", "switch", bind = NodeBinding("switch.coffee_machine")),
            )),
            Node(
                "bar",
                "progress",
                size = NodeSize("fill", "wrap"),
                bind = NodeBinding("sensor.kitchen_temperature"),
                props = mapOf("min" to "0", "max" to "40"),
            ),
            Node(
                "chart",
                "graph",
                size = NodeSize("fill", "dp:100"),
                bind = NodeBinding("sensor.kitchen_temperature"),
                props = mapOf("hours" to "12"),
            ),
            Node("heat", "stepper", bind = NodeBinding("climate.living_room")),
            Node(
                "modes",
                "choices",
                size = NodeSize("fill", "wrap"),
                bind = NodeBinding("climate.living_room"),
            ),
            Node(
                "wash",
                "choices",
                size = NodeSize("fill", "wrap"),
                bind = NodeBinding("input_select.washing_program"),
            ),
            Node("chips", "flow", size = NodeSize(
                "fill",
                "wrap",
            ), props = mapOf(
                "gap" to "8",
            ), style = NodeStyle(
                border = 2f,
                borderColor = "accent",
                corner = 12f,
            ), children = listOf(
                Node(
                    "ring",
                    "gauge",
                    bind = NodeBinding("light.living_room"),
                    props = mapOf("size" to "120", "caption" to "@name"),
                ),
                Node("face", "analog", props = mapOf("seconds" to "true", "numbers" to "all")),
                Node("dialGauge", "gauge", props = mapOf("caption" to "Humidity")),
                Node(
                    "lamp",
                    "iconbutton",
                    bind = NodeBinding("light.table_lamp"),
                    props = mapOf("iconOn" to "lightbulb-on"),
                ),
                Node(
                    "onlyOn",
                    "text",
                    bind = NodeBinding("light.table_lamp"),
                    props = mapOf("showWhen" to "on", "animate" to "up"),
                ),
            )),
            Node("list", "column", size = NodeSize(
                "fill",
                "dp:120",
            ), props = mapOf("scroll" to "true"), children = listOf(
                Node(
                    "ticker",
                    "text",
                    size = NodeSize("dp:120", "wrap"),
                    props = mapOf("text" to "A long line that glides along", "marquee" to "true"),
                ),
                Node(
                    "remote",
                    "keys",
                    size = NodeSize("fill", "wrap"),
                    bind = NodeBinding("media_player.living_room"),
                ),
                Node("door", "keys", bind = NodeBinding("lock.front_door")),
                Node(
                    "hues",
                    "swatches",
                    size = NodeSize("fill", "wrap"),
                    bind = NodeBinding("light.living_room"),
                ),
                Node(
                    "whites",
                    "swatches",
                    bind = NodeBinding("light.living_room"),
                    props = mapOf("show" to "white"),
                ),
                Node("pad", "keypad", bind = NodeBinding("alarm_control_panel.house")),
                Node("arm", "keys", bind = NodeBinding("alarm_control_panel.house")),
                Node(
                    "heatDial",
                    "dial",
                    bind = NodeBinding("climate.living_room"),
                    props = mapOf("size" to "120"),
                ),
                Node("left", "countdown", bind = NodeBinding("timer.kitchen")),
                Node("code", "qr", props = mapOf("text" to "https://example.com", "size" to "96")),
                Node("note", "markdown", props = mapOf("text" to "**Bold**\nPlain")),
                Node("timerKeys", "timerkeys", bind = NodeBinding("timer.kitchen")),
                Node(
                    "todos",
                    "todolist",
                    bind = NodeBinding("todo.shopping"),
                    props = mapOf("max" to "4"),
                ),
                Node(
                    "ev",
                    "events",
                    bind = NodeBinding("calendar.family"),
                    props = mapOf("max" to "2"),
                ),
                Node("now", "mediabar", bind = NodeBinding("media_player.living_room")),
                Node(
                    "days",
                    "forecast",
                    bind = NodeBinding("weather.home"),
                    props = mapOf("days" to "3", "ink" to "ink_soft", "color" to "ink"),
                ),
                Node(
                    "people",
                    "presence",
                    props = mapOf(
                        "people" to "person.sam,person.alex",
                        "ink" to "ink",
                        "color" to "accent_soft",
                    ),
                ),
                Node(
                    "outside",
                    "weather",
                    bind = NodeBinding("weather.home"),
                    props = mapOf("ink" to "ink"),
                ),
                Node(
                    "next",
                    "nextevent",
                    bind = NodeBinding("calendar.family"),
                    props = mapOf("ink" to "ink", "color" to "accent_dark"),
                ),
                Node(
                    "dot",
                    "led",
                    bind = NodeBinding("light.living_room"),
                    props = mapOf("size" to "20"),
                ),
                Node(
                    "climatePanel",
                    "thermostat",
                    size = NodeSize("fill", "dp:320"),
                    bind = NodeBinding("climate.living_room"),
                ),
            )),
            Node(
                "tabs",
                "tabs",
                size = NodeSize("fill", "dp:160"),
                props = mapOf("labels" to "A,B", "gap" to "8"),
                children = listOf(
                    Node("tabA", "text", props = mapOf("text" to "First")),
                    Node("tabB", "text", props = mapOf("text" to "Second")),
                ),
            ),
        ),
    )
}

class FreeFormTest : FreeFormFixture() {
    @Test
    fun everyComponentTypeRenders() {
        val used = everyType.walk().map { it.type }.toSet()
        assertEquals(NodeTypes.ALL, used, "the test covers every component type")
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        val core = parse(doc.bytes)
        assertContains(core.getNamedVariables(NamedVariable.INT_TYPE).toList(), "USER:page")

        assertTrue(
            doc.docContext.pictures.any {
                it.name == "img.cam" && it.source == PictureSource.Camera("camera.front_door")
            },
        )
    }

    @Test
    fun aStreamedCameraImagePlaysLiveVideoAndASecondStreamStaysAStill() {
        val root = Node(
            "root",
            "column",
            size = NodeSize("fill", "fill"),
            children = listOf(
                Node(
                    "live",
                    "image",
                    size = NodeSize("dp:160", "dp:90"),
                    bind = NodeBinding("camera.front_door"),
                    props = mapOf(Tile.OPTION_STREAM to Tile.OPTION_TRUE),
                ),
                Node(
                    "also",
                    "image",
                    size = NodeSize("dp:160", "dp:90"),
                    bind = NodeBinding("camera.driveway"),
                    props = mapOf(Tile.OPTION_STREAM to Tile.OPTION_TRUE),
                ),
            ),
        )

        val doc = ScreenRenderer.render(screen(root), tablet, input())
        val video = doc.docContext.overlaysOf<LiveVideo>().single()
        assertEquals("camera.front_door", video.entityId)
        assertTrue(doc.docContext.declares(Vars.entity("camera.front_door", Vars.KEY_CAM_WAITING)))
        assertTrue(doc.docContext.declares(Vars.entity("camera.front_door", Vars.KEY_CAM_STILL)))
        assertFalse(doc.docContext.declares(Vars.entity("camera.driveway", Vars.KEY_CAM_WAITING)))
        assertTrue(doc.docContext.pictures.any { it.name == "img.live" })
        assertTrue(doc.docContext.pictures.any { it.name == "img.also" })
    }

    private fun ops(list: List<Operation>): List<Operation> = list.flatMap { op -> listOf(
        op,
    ) + if (op is Container) ops(op.list) else emptyList() }

    @Test
    fun cardsSideBySideThatFillTheirRowsHeightAreAsTallAsTheTallest() {
        fun card(id: String, withIcon: Boolean) = Node(id, "column", size = NodeSize(
            "fill",
            "fill",
        ), style = NodeStyle(padding = 20f), props = mapOf("gap" to "12"), children = listOfNotNull(
            if (withIcon) {
                Node(
                    "$id.head",
                    "row",
                    children = listOf(
                        Node("$id.i", "icon"),
                        Node("$id.t", "text", props = mapOf("fontSize" to "16")),
                    ),
                )
            } else {
                Node("$id.t", "text", props = mapOf("fontSize" to "16"))
            },
            Node("$id.sw", "switch"),
        ))

        val row = Node(
            "row",
            "row",
            size = NodeSize("fill", "wrap"),
            props = mapOf("gap" to "12"),
            children = listOf(card("a", true), card("b", false)),
        )

        // The icon's 32 dp, the gap, the switch's 30 dp and 20 dp of padding top and bottom.
        assertEquals(32f + 12f + 30f + 40f, content(row).h)

        val doc = ScreenRenderer.render(
            screen(Node("root", "column", children = listOf(row))),
            tablet,
            input(),
        )

        assertTrue(doc.bytes.isNotEmpty())
    }

    @Test
    fun aComponentThatFillsAWrappedRowTakesItsContentsWidth() {
        fun people(fill: String) = Node("root", "row", size = NodeSize(
            "fill",
            "wrap",
        ), props = mapOf(
            "arrangement" to "spaceEvenly",
        ), children = listOf("mike", "charles", "karen").map { who ->
            Node(who, "row", props = mapOf(
                "gap" to "8",
                "alignment" to "center",
            ), children = listOf(
                Node("$who.pic", "avatar", props = mapOf("text" to who)),
                Node("$who.words", "column", size = NodeSize(fill, "wrap"), children = listOf(
                    Node(
                        "$who.name",
                        "text",
                        size = NodeSize("fill", "wrap"),
                        props = mapOf("text" to who),
                    ),
                    Node(
                        "$who.where",
                        "text",
                        size = NodeSize("fill", "wrap"),
                        props = mapOf("text" to "home"),
                    ),
                )),
            ))
        })

        val wrapped = ScreenRenderer.render(screen(people("wrap")), tablet, input()).bytes

        assertTrue(
            wrapped.contentEquals(
                ScreenRenderer.render(screen(people("fill")), tablet, input()).bytes,
            ),
        )

        assertTrue(
            wrapped.contentEquals(
                ScreenRenderer.render(screen(people("weight:2")), tablet, input()).bytes,
            ),
        )
    }

    @Test
    fun cardsThatFillAScrollingColumnShareItsHeight() {
        // Remote Compose ignores a weight inside a scroller, so the first filling card took the whole viewport.
        fun page(card: String) = Node("root", "column", size = NodeSize("fill", "fill"), children = listOf(
            Node(
                "list",
                "column",
                size = NodeSize("fill", "dp:400"),
                props = mapOf("scroll" to "true"),
                children = listOf(
                    Node("fan", "column", size = NodeSize("fill", card), children = listOf(
                        Node("fan.name", "text", props = mapOf("text" to "Ceiling Fan")),
                    )),
                    Node("light", "column", size = NodeSize("fill", card), children = listOf(
                        Node("light.name", "text", props = mapOf("text" to "Ceiling Fan Light")),
                    )),
                ),
            ),
        ))

        val shared = ScreenRenderer.render(screen(page("fill")), tablet, input()).bytes

        assertTrue(shared.contentEquals(ScreenRenderer.render(screen(page("dp:200.0")), tablet, input()).bytes))
        assertFalse(shared.contentEquals(ScreenRenderer.render(screen(page("dp:400.0")), tablet, input()).bytes))
    }

    @Test
    fun aRowWithADpWidthKeepsItAroundAFillingChild() {
        // Without a maximum, a 72 dp rail with a filling column in it took the whole page (Dec 2026).
        fun page(rail: Node) = Node("root", "row", size = NodeSize("fill", "fill"), children = listOf(
            rail,
            Node("content", "column", size = NodeSize("weight:1", "fill")),
        ))

        fun rail(keys: String) = Node("rail", "row", size = NodeSize("dp:72", "fill"), children = listOf(
            Node("keys", "column", size = NodeSize(keys, "fill")),
        ))

        fun maximums(root: Node, capabilities: PlayerCapabilities = PlayerCapabilities.NONE): List<Float> {
            val input = RenderInput(
                states = ha.states.value,
                i18n = i18n,
                homeAssistantConfig = ha.config.value,
                data = RenderData(),
                capabilities = capabilities,
            )

            return ops(parse(ScreenRenderer.render(screen(root), tablet, input).bytes).operations)
                .filterIsInstance<LayoutComponent>()
                .mapNotNull { component -> component.widthModifier?.widthIn?.rawMax }
        }

        val railWidth = listOf(72f * tablet.density)

        assertEquals(railWidth, maximums(page(rail(keys = "weight:1"))))
        assertEquals(railWidth, maximums(page(rail(keys = "fill"))))
        assertEquals(emptyList(), maximums(page(rail(keys = "dp:71"))))
        assertEquals(emptyList(), maximums(page(rail(keys = "fill")), PlayerCapabilities(panel = true)))
    }

    @Test
    fun aPaddedSpacerIsAsWideAsItsPadding() {
        fun page(spacer: Node) = Node("root", "row", size = NodeSize("fill", "wrap"), children = listOf(
            Node("icon", "icon", props = mapOf("icon" to "ceiling-fan")),
            spacer,
            Node("toggle", "switch", bind = NodeBinding("light.table_lamp")),
        ))

        val padded = Node("gap", "spacer", style = NodeStyle(padding = 0f, paddingEnd = 274f))
        val sized = Node("gap", "spacer", size = NodeSize("dp:274", "dp:8"), style = padded.style)

        assertTrue(
            ScreenRenderer.render(screen(page(padded)), tablet, input()).bytes.contentEquals(
                ScreenRenderer.render(screen(page(sized)), tablet, input()).bytes,
            ),
        )
    }

    @Test
    fun aComponentThatFillsAWrappedBoxTakesItsContentsSize() {
        fun chip(fill: String) = Node(
            "root",
            "box",
            size = NodeSize("wrap", "wrap"),
            children = listOf(
                Node(
                    "words",
                    "column",
                    size = NodeSize(fill, fill),
                    props = mapOf("gap" to "4"),
                    children = listOf(
                        Node(
                            "name",
                            "text",
                            size = NodeSize("fill", "wrap"),
                            props = mapOf("text" to "mike"),
                        ),
                        Node(
                            "where",
                            "text",
                            size = NodeSize("fill", "wrap"),
                            props = mapOf("text" to "home"),
                        ),
                    ),
                ),
            ),
        )

        val wrapped = ScreenRenderer.render(screen(chip("wrap")), tablet, input()).bytes

        assertTrue(
            wrapped.contentEquals(
                ScreenRenderer.render(screen(chip("fill")), tablet, input()).bytes,
            ),
        )

        assertTrue(
            wrapped.contentEquals(
                ScreenRenderer.render(screen(chip("weight:2")), tablet, input()).bytes,
            ),
        )
    }

    @Test
    fun aComponentAlignsOnItsOwnWithinItsParent() {
        fun boxes(place: String?): List<Pair<Int, Int>> {
            val card = Node("card", "column", size = NodeSize("fill", "wrap"), children = listOf(
                Node("name", "text", props = mapOf("text" to "Ceiling fan")),
                Node(
                    "sw",
                    "switch",
                    bind = NodeBinding("light.kitchen"),
                    props = listOfNotNull(place?.let { "place" to it }).toMap(),
                ),
            ))

            val field = { name: String -> BoxLayout::class.java.getDeclaredField(
                name,
            ).apply { isAccessible = true } }

            return ops(parse(ScreenRenderer.render(screen(card), tablet, input()).bytes).operations)
                .filterIsInstance<BoxLayout>().map { field(
                    "mHorizontalPositioning",
                ).getInt(it) to field("mVerticalPositioning").getInt(it) }
        }

        val plain = boxes(null)
        val right = boxes("end")
        assertEquals(plain.size + 1, right.size, "the switch sits in a box of its own")

        assertEquals(
            1,
            right.count { it == BoxLayout.END to BoxLayout.TOP } - plain.count { it == BoxLayout.END to BoxLayout.TOP },
        )
    }

    @Test
    fun clockNumbersAndGaugeCaptionsAreDrawnAndAComponentSlidesInAndOut() {
        val dials = Node("root", "column", children = listOf(
            Node("face", "analog", props = mapOf("numbers" to "all")),
            Node(
                "ring",
                "gauge",
                bind = NodeBinding("light.living_room"),
                props = mapOf("caption" to "@name"),
            ),
            Node("dial", "gauge", props = mapOf("caption" to "Humidity")),
        ))

        // Twelve numbers round the face, one caption under each of the two gauges.
        assertEquals(
            14,
            ops(
                parse(ScreenRenderer.render(screen(dials), tablet, input()).bytes).operations,
            ).count { it is DrawTextAnchored },
        )

        val all = ops(
            parse(ScreenRenderer.render(screen(everyType), tablet, input()).bytes).operations,
        )

        // showWhen text puts animate on its wrapping Box (Text alone used to carry it).
        val slides = all.filterIsInstance<BoxLayout>().map { it.mAnimationSpec }
            .filter { it.enterAnimation == AnimationSpec.ANIMATION.SLIDE_TOP }

        assertEquals(1, slides.size)
        assertEquals(AnimationSpec.ANIMATION.SLIDE_TOP, slides.single().exitAnimation)
    }

}

class FreeFormBindingTest : FreeFormFixture() {
    @Test
    fun boundTextIsAVariableThatFollowsTheEntity() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        val states = ha.states.value
        val value = doc.vars(states)[nodeVar("temp")]?.value
        assertNotNull(value)
        assertTrue(value.startsWith("Kitchen "), "prefixed: $value")
        assertContains(doc.entities, "sensor.kitchen_temperature")
        val core = parse(doc.bytes)

        assertContains(
            core.getNamedVariables(NamedVariable.STRING_TYPE).toList(),
            "USER:" + nodeVar("temp"),
        )
    }

    @Test
    fun aBoundIconLightsUpWithItsEntity() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        val states = ha.states.value

        val on = doc.vars(
            states + ("light.table_lamp" to states.getValue("light.table_lamp").with("on")),
        )

        val off = doc.vars(
            states + ("light.table_lamp" to states.getValue("light.table_lamp").with("off")),
        )

        assertEquals(Pastel.YELLOW.argb, on["t.bulb.icon"]?.asColor())
        assertEquals(Role.INK_DIM.argb, off["t.bulb.icon"]?.asColor())
    }

    @Test
    fun aBoundIconUsesItsOwnOffAndOnColours() {
        val root = Node(
            "root",
            "column",
            children = listOf(
                Node(
                    "lamp",
                    "icon",
                    bind = NodeBinding("light.table_lamp"),
                    props = mapOf("colorOff" to "blue", "colorOn" to "danger"),
                ),
            ),
        )

        val doc = ScreenRenderer.render(screen(root), tablet, input())
        val states = ha.states.value

        val on = doc.vars(
            states + ("light.table_lamp" to states.getValue("light.table_lamp").with("on")),
        )

        val off = doc.vars(
            states + ("light.table_lamp" to states.getValue("light.table_lamp").with("off")),
        )

        assertEquals(Themes.RPI[Role.DANGER], on["t.lamp.icon"]?.asColor())
        assertEquals(Themes.RPI[Pastel.BLUE], off["t.lamp.icon"]?.asColor())
    }

    @Test
    fun aBoundIconUsesTheEntityRgbWhileOn() {
        val root = Node(
            "root",
            "column",
            children = listOf(
                Node("lamp", "icon", bind = NodeBinding("light.living_room")),
                Node(
                    "picked",
                    "icon",
                    bind = NodeBinding("light.living_room"),
                    props = mapOf("colorOn" to "danger"),
                ),
            ),
        )

        val doc = ScreenRenderer.render(screen(root), tablet, input())
        val states = ha.states.value

        val coloured = states.getValue("light.living_room").with(
            state = "on",
            attrs = mapOf("rgb_color" to buildJsonArray {
                add(JsonPrimitive(ORANGE_RED))
                add(JsonPrimitive(ORANGE_GREEN))
                add(JsonPrimitive(ORANGE_BLUE))
            }),
        )

        val on = doc.vars(states + ("light.living_room" to coloured))
        val off = doc.vars(states + ("light.living_room" to coloured.with("off")))
        assertEquals(coloured.readRgb(), on["t.lamp.icon"]?.asColor())
        assertEquals(Role.INK_DIM.argb, off["t.lamp.icon"]?.asColor())
        assertEquals(Themes.RPI[Role.DANGER], on["t.picked.icon"]?.asColor())
    }

    @Test
    fun componentsAreTappableThroughTheRouter() {
        val page = screen(everyType).pages.first()
        val ids = page.allTiles().map { it.id }.toSet()

        assertTrue(
            setOf("temp", "bulb", "go", "t1", "level", "cam").all { it in ids },
            "tappable: $ids",
        )

        val doc = ScreenRenderer.render(screen(everyType), tablet, input())

        assertTrue(
            "bulb|toggle|" in doc.docContext.predicted,
            "a bound light icon toggles, and the toggle is foreseen",
        )
    }

    @Test
    fun aSwitchTogglesAndItsKnobFollowsTheEntity() {
        val page = screen(everyType).pages.first()
        assertEquals(TapType.TOGGLE, page.allTiles().first { it.id == "sw" }.tap.type)
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        assertTrue("sw|toggle|" in doc.docContext.predicted)
        val states = ha.states.value

        val on = doc.vars(
            states + ("switch.coffee_machine" to states.getValue(
                "switch.coffee_machine",
            ).with("on")),
        )

        assertEquals(Vars.VISIBLE.toString(), on["e.switch.coffee_machine.on"]?.value)
        assertEquals(Vars.GONE.toString(), on["e.switch.coffee_machine.off"]?.value)
    }

    @Test
    fun aStepperStepsTheThermostatThroughTheRouter() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())

        assertTrue(
            doc.docContext.predicted.keys.any { it.startsWith("heat|temperature|+") },
            "predicted: ${doc.docContext.predicted.keys}",
        )

        assertTrue(doc.docContext.predicted.keys.any { it.startsWith("heat|temperature|-") })
        val tile = screen(everyType).pages.first().allTiles().first { it.id == "heat" }
        assertEquals("climate", tile.effectiveKind())
    }

    @Test
    fun aThermostatComponentStepsAndSetsModesThroughTheRouter() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())

        assertTrue(
            doc.docContext.predicted.keys.any { it.startsWith("climatePanel|temperature_low|+") },
            "predicted: ${doc.docContext.predicted.keys}",
        )

        assertTrue(
            doc.docContext.predicted.keys.any { it.startsWith("climatePanel|temperature_high|-") },
        )

        assertTrue(doc.docContext.predicted.keys.any { it.startsWith("climatePanel|mode|") })
        val tile = screen(everyType).pages.first().allTiles().first { it.id == "climatePanel" }
        assertEquals("climate", tile.effectiveKind())
        val states = ha.states.value
        val vars = doc.vars(states)
        assertTrue(vars.containsKey("t.climatePanel.current"))
        assertTrue(vars.containsKey("t.climatePanel.dial"))
        assertTrue(vars.containsKey("t.climatePanel.sweepLow"))
        assertTrue(vars.containsKey("t.climatePanel.low"))
        assertTrue(vars.containsKey("t.climatePanel.high"))
    }

    @Test
    fun choicesLightTheChosenOne() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        val states = ha.states.value
        val vars = doc.vars(states)
        val wash = states.getValue("input_select.washing_program")
        val i = wash.input.options.take(4).indexOf(wash.state)
        assertTrue(i >= 0, "the demo's option is among the first four")
        assertEquals(Role.KEY_ON.argb, vars["o.wash.c.$i.bg"]?.asColor())

        val mode = states.getValue(
            "climate.living_room",
        ).let { it.climate.hvacModes.take(4).indexOf(it.state) }

        assertEquals(Role.KEY_ON.argb, vars["o.modes.c.$mode.bg"]?.asColor())
    }

    @Test
    fun aProgressBarFillsWithTheValueBetweenItsLimits() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        val states = ha.states.value

        val at20 = doc.vars(
            states + ("sensor.kitchen_temperature" to states.getValue(
                "sensor.kitchen_temperature",
            ).with("20")),
        )

        assertEquals(0.5f, checkNotNull(at20[nodeLevel("bar")]?.value?.toFloat()), 0.001f)

        val at99 = doc.vars(
            states + ("sensor.kitchen_temperature" to states.getValue(
                "sensor.kitchen_temperature",
            ).with("99")),
        )

        assertEquals(1f, checkNotNull(at99[nodeLevel("bar")]?.value?.toFloat()), 0.001f)
    }

    @Test
    fun aGraphHasItsHistoryFetched() {
        val s = screen(everyType)
        val tile = s.pages.first().allTiles().first { it.id == "chart" }
        assertEquals("history", tile.effectiveKind())
        assertEquals("12", tile.options["hours"])
        val data = runBlocking { RenderDataRepository(ha).loadForScreen(s) }
        assertTrue("sensor.kitchen_temperature" in data.history.keys)
    }

    @Test
    fun aGaugeFillsWithTheLevelAndAComponentCanShowOnlyWhileOn() {
        val doc = ScreenRenderer.render(screen(everyType), tablet, input())
        val states = ha.states.value
        val lamp = states.getValue("light.living_room")

        val half = doc.vars(
            states + ("light.living_room" to lamp.with(
                "on",
                mapOf("brightness" to kotlinx.serialization.json.JsonPrimitive(128)),
            )),
        )

        assertEquals(0.5f, checkNotNull(half[nodeLevel("ring")]?.value?.toFloat()), 0.01f)

        val off = doc.vars(
            states + ("light.table_lamp" to states.getValue("light.table_lamp").with("off")),
        )

        assertEquals(
            Vars.GONE.toString(),
            off["e.light.table_lamp.on"]?.value,
            "the text bound with showWhen=on is hidden",
        )
    }

    @Test
    fun keysKeypadAndSwatchesTapThroughTheRouter() {
        val s = screen(everyType)
        val router = ActionRouter(ha, { i18n })
        val memory = TapMemory()
        fun tap(ref: ActionRef) = runBlocking { router.dispatch(ref, s, memory) }
        tap(ActionRef("remote", "next"))

        assertEquals(
            "media_player" to "media_next_track",
            ha.calls.last().let { it.first to it.second },
        )

        tap(ActionRef("hues", "hue", "120"))
        assertEquals("light" to "turn_on", ha.calls.last().let { it.first to it.second })
        tap(ActionRef("pad", "code_digit", "1"))
        tap(ActionRef("pad", "code_digit", "2"))
        assertIs<TapOutcome.Code>(tap(ActionRef("pad", "code_digit", "3")))
        tap(ActionRef("arm", "arm_away"))
        val (domain, service, data) = ha.calls.last()
        assertEquals("alarm_control_panel" to "alarm_arm_away", domain to service)

        assertEquals(
            "123",
            (data["code"] as kotlinx.serialization.json.JsonPrimitive).content,
            "the code typed on the keypad goes with the arm",
        )

        val doc = ScreenRenderer.render(s, tablet, input())
        val declared = parse(doc.bytes).getNamedVariables(NamedVariable.STRING_TYPE).toList()
        assertContains(declared, "USER:t.e:alarm_control_panel.house.code")
        assertContains(declared, "USER:t.door.confirm")
    }

    @Test
    fun everyDemoCardRendersAsAComponent() {
        val demo = DemoLayout.screen()

        val pages = demo.pages.map { p ->
            val cards = p.tiles.map { t -> Node(
                "n.${t.id}",
                "tile",
                size = NodeSize("weight:1", "fill"),
                tile = t,
            ) }

            p.copy(
                tiles = emptyList(),
                root = Node(
                    "root.${p.id}",
                    "row",
                    size = NodeSize("fill", "fill"),
                    children = cards,
                ),
            )
        }

        val screen = ScreenValidator.validate(demo.copy(pages = pages))
        val data = runBlocking { RenderDataRepository(ha).loadForScreen(screen) }

        val doc = ScreenRenderer.render(
            screen,
            tablet,
            input().let { RenderInput(it.states, it.i18n, it.homeAssistantConfig, data) },
        )

        val vars = doc.vars(ha.states.value)
        assertEquals("Ceiling light", vars["e.light.living_room.name"]?.value)

        val declared = parse(doc.bytes).let { core ->
            core.getNamedVariables(
                NamedVariable.STRING_TYPE,
            ).toSet() + core.getNamedVariables(NamedVariable.INT_TYPE) +
                core.getNamedVariables(
                    NamedVariable.FLOAT_TYPE,
                ) + core.getNamedVariables(NamedVariable.COLOR_TYPE)
        }

        val unread = vars.keys.filter { "USER:$it" !in declared && !it.startsWith("sys.") }
        assertTrue(unread.isEmpty(), "values sent but never declared: $unread")
    }

    @Test
    fun aValidTreePasses() {
        val s = ScreenValidator.validate(screen(everyType))
        assertEquals(everyType, s.pages.first().root)
    }

    @Test
    fun invalidTreesAreRejected() {
        fun rejects(root: Node) = assertFailsWith<BadRequestException> { ScreenValidator.validate(
            screen(root),
        ) }

        rejects(Node("a", "marquee"))
        rejects(Node("a", "text", children = listOf(Node("b", "text"))))
        rejects(Node("a", "column", children = listOf(Node("a", "text"))))
        rejects(Node("a", "tile"))
        rejects(Node("a", "text", size = NodeSize("huge", "wrap")))
        var deep = Node("leaf", "text")
        repeat(MAX_NODE_DEPTH) { deep = Node("c$it", "column", children = listOf(deep)) }
        rejects(deep)
        rejects(Node("a", "column", children = List(500) { Node("n$it", "spacer") }))
    }

    @Test
    fun aTileIdMustDifferFromEveryComponentId() {
        val clash = Node(
            "a",
            "column",
            children = listOf(
                Node("x", "tile", tile = Tile("dup", kind = "clock")),
                Node("dup", "text", bind = NodeBinding("light.kitchen")),
            ),
        )

        assertFailsWith<BadRequestException> { ScreenValidator.validate(screen(clash)) }
    }

    @Test
    fun presenceInkAndStatusColoursChangeTheDocument() {
        fun people(ink: String, color: String) = Node(
            "people",
            "presence",
            props = mapOf("people" to "person.sam", "ink" to ink, "color" to color),
        )

        val soft = ScreenRenderer.render(
            screen(people("ink", "accent_soft")),
            tablet,
            input(),
        ).bytes

        val bright = ScreenRenderer.render(
            screen(people("accent", "blue")),
            tablet,
            input(),
        ).bytes

        assertTrue(soft.isNotEmpty())

        assertTrue(
            !soft.contentEquals(bright),
            "presence ink/color props must change the document",
        )

        val vars = ScreenRenderer.render(screen(people("ink", "accent_soft")), tablet, input())
            .vars(ha.states.value)

        assertTrue(vars.containsKey("t.people.where.person.sam"))
    }

    @Test
    fun forecastDayAndTempColoursChangeTheDocument() {
        fun days(ink: String, color: String) = Node(
            "days",
            "forecast",
            bind = NodeBinding("weather.home"),
            props = mapOf("days" to "3", "ink" to ink, "color" to color),
        )

        val a = ScreenRenderer.render(screen(days("ink_soft", "ink")), tablet, input()).bytes
        val b = ScreenRenderer.render(screen(days("accent", "blue")), tablet, input()).bytes
        assertTrue(a.isNotEmpty())
        assertTrue(!a.contentEquals(b), "forecast ink/color props must change the document")
    }

    @Test
    fun currentWeatherDeclaresTempAndTuneCard() {
        val root = Node("outside", "weather", bind = NodeBinding("weather.home"))
        val doc = ScreenRenderer.render(screen(root), tablet, input())
        val vars = doc.vars(ha.states.value)
        assertEquals("14C", vars["t.outside.temp"]?.value)
        assertContains(doc.entities, "weather.home")
    }

    @Test
    fun nextEventDeclaresDayTimeTitleAndMeta() {
        val root = Node("next", "nextevent", bind = NodeBinding("calendar.family"))
        val doc = ScreenRenderer.render(screen(root), tablet, input())
        val vars = doc.vars(ha.states.value)
        assertEquals("Dentist appointment", vars["t.next.ev.title"]?.value)
        assertTrue(vars["t.next.ev.day"]?.value?.isNotBlank() == true)
        assertTrue(vars["t.next.ev.time"]?.value?.isNotBlank() == true)
        assertContains(vars["t.next.ev.meta"]?.value.orEmpty(), "Family")
        assertContains(vars["t.next.ev.meta"]?.value.orEmpty(), "Main St")

        val coloured = Node(
            "next",
            "nextevent",
            bind = NodeBinding("calendar.family"),
            props = mapOf("ink" to "accent", "color" to "blue"),
        )

        val plain = doc.bytes
        val tinted = ScreenRenderer.render(screen(coloured), tablet, input()).bytes
        assertTrue(!plain.contentEquals(tinted), "nextevent ink/color props must change the document")
    }

    @Test
    fun mediaBarDeclaresTrackTimeProgressVolumeSeekAndCard() {
        val root = Node("now", "mediabar", bind = NodeBinding("media_player.living_room"))
        val doc = ScreenRenderer.render(screen(root), tablet, input())
        val vars = doc.vars(ha.states.value)
        assertEquals("0:42", vars["e.media_player.living_room.pos"]?.value)
        assertEquals("3:15", vars["e.media_player.living_room.dur"]?.value)
        assertTrue(vars.containsKey("e.media_player.living_room.progress"))
        assertTrue(vars.containsKey("e.media_player.living_room.level"))

        assertEquals(
            0,
            doc.docContext.refreshSeconds,
            "media bar updates are variables; a timed rebuild flashed the home page",
        )

        assertTrue(
            doc.docContext.predicted.keys.any { it.startsWith("now|seek|") },
            "predicted: ${doc.docContext.predicted.keys}",
        )

        assertTrue(doc.docContext.predicted.keys.any { it.startsWith("now|volume|") })

        val closed = Node(
            "now",
            "mediabar",
            bind = NodeBinding("media_player.living_room"),
            props = mapOf("openCard" to "false"),
        )

        val openBytes = doc.bytes
        val closedBytes = ScreenRenderer.render(screen(closed), tablet, input()).bytes

        assertTrue(
            !openBytes.contentEquals(closedBytes),
            "openCard=false must omit the art/title card tap",
        )
    }
}
