package tech.shaffersoftworks.remotescreens.server.render

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.freeform.nodeVar
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.ColorRule
import tech.shaffersoftworks.remotescreens.shared.ColorTarget
import tech.shaffersoftworks.remotescreens.shared.Condition
import tech.shaffersoftworks.remotescreens.shared.ConditionOp
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.NodeStyle
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TextRule
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.VarValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val LAMP = "light.table_lamp"
private const val KITCHEN = "sensor.kitchen_temperature"

/** Show-when and colour-when rules: worked out from Home Assistant states as live values, with no rebuild. */
class RulesTest {
    private val ha = DemoHome()
    private val i18n = I18n("en", I18n.load("en"), emptyMap(), true)
    private val tablet = Device(1280, 800, 1.5f)
    private val states = ha.states.value

    private fun input() = RenderInput(states, i18n, ha.config.value, RenderData())

    private fun gridScreen(vararg tiles: Tile) = Screen(
        id = "s",
        name = "Rules",
        pages = listOf(Page(id = "home", title = "Home", tiles = tiles.toList())),
    )

    /** Every value the document's bindings work out, drawn or not. */
    private fun computed(doc: RenderedDoc, at: Map<String, EntityState>): Map<String, VarValue> =
        doc.docContext.bindings.flatMap { it.compute(at) }.associateBy { it.name }

    private fun withState(entityId: String, state: String): Map<String, EntityState> =
        states + (entityId to states.getValue(entityId).copy(state = state))

    private fun holds(condition: Condition, own: String? = null, at: Map<String, EntityState> = states) =
        condition.holds(states = at, ownEntityId = own, isOn = { it.state == "on" })

    @Test
    fun conditionsCompareStatesAttributesAndNumbers() {
        assertTrue(holds(Condition(op = ConditionOp.OFF), own = LAMP))
        assertFalse(holds(Condition(op = ConditionOp.ON), own = LAMP))
        assertTrue(holds(Condition(LAMP, op = ConditionOp.IS, value = "OFF")))
        assertTrue(holds(Condition(LAMP, op = ConditionOp.IS_NOT, value = "on")))
        assertTrue(holds(Condition(KITCHEN, op = ConditionOp.ABOVE, value = "21")))
        assertFalse(holds(Condition(KITCHEN, op = ConditionOp.BELOW, value = "21")))
        assertFalse(holds(Condition(KITCHEN, op = ConditionOp.ABOVE, value = "warm")), "not a number")

        assertTrue(
            holds(Condition(KITCHEN, attribute = "unit_of_measurement", op = ConditionOp.IS, value = "°C")),
        )
    }

    @Test
    fun missingAndUnavailableEntitiesOnlyMatchUnavailable() {
        val gone = withState(LAMP, "unavailable")

        assertTrue(holds(Condition(LAMP, op = ConditionOp.UNAVAILABLE), at = gone))
        assertFalse(holds(Condition(LAMP, op = ConditionOp.OFF), at = gone))
        assertTrue(holds(Condition("light.nowhere", op = ConditionOp.UNAVAILABLE)))
        assertFalse(holds(Condition(op = ConditionOp.UNAVAILABLE)), "no entity to test")
    }

    @Test
    fun anAttributeThatIsNotAPrimitiveReadsAsJson() {
        val entityState = EntityState(
            entityId = "sensor.list",
            state = "1",
            attributes = buildJsonObject { put("mode", JsonPrimitive("eco")) },
        )

        val at = mapOf(entityState.entityId to entityState)

        assertTrue(holds(Condition("sensor.list", attribute = "mode", op = ConditionOp.IS, value = "eco"), at = at))
        assertFalse(holds(Condition("sensor.list", attribute = "absent", op = ConditionOp.IS, value = ""), at = at))
    }

    @Test
    fun aGridTileIsShownOnlyWhileItsConditionsHold() {
        val tile = Tile(id = "lamp", entityId = LAMP, showWhen = listOf(Condition(op = ConditionOp.ON)))
        val doc = ScreenRenderer.render(gridScreen(tile), tablet, input())
        val name = Vars.tile("lamp", KEY_SHOWN)

        assertEquals(Vars.GONE.toString(), doc.vars(states)[name]?.value)
        assertEquals(Vars.VISIBLE.toString(), doc.vars(withState(LAMP, "on"))[name]?.value)
    }

    @Test
    fun aTileWithoutRulesDeclaresNoVisibility() {
        val doc = ScreenRenderer.render(gridScreen(Tile(id = "lamp", entityId = LAMP)), tablet, input())

        assertFalse(doc.docContext.declares(Vars.tile("lamp", KEY_SHOWN)))
    }

    @Test
    fun theFirstColourRuleThatHoldsLightsTheTile() {
        val tile = Tile(
            id = "temp",
            entityId = KITCHEN,
            colorWhen = listOf(
                ColorRule(Condition(op = ConditionOp.ABOVE, value = "30"), color = "red"),
                ColorRule(Condition(op = ConditionOp.ABOVE, value = "20"), color = "orange"),
            ),
        )

        val doc = ScreenRenderer.render(gridScreen(tile), tablet, input())
        val background = Vars.tile("temp", Vars.KEY_BG)

        fun colour(argb: Int) = VarValue.color(background, argb)

        assertEquals(colour(Themes.RPI[Pastel.ORANGE]), computed(doc, states)[background])
        assertEquals(colour(Themes.RPI[Pastel.RED]), computed(doc, withState(KITCHEN, "31"))[background])
        assertEquals(colour(Themes.RPI[Role.KEY]), computed(doc, withState(KITCHEN, "12"))[background])
    }

    @Test
    fun aFreeFormComponentFollowsAnotherEntity() {
        val root = Node(
            "root",
            "column",
            size = NodeSize("fill", "fill"),
            children = listOf(
                Node(
                    "note",
                    "text",
                    props = mapOf("text" to "Lamp is on"),
                    showWhen = listOf(Condition(LAMP, op = ConditionOp.IS, value = "on")),
                ),
                Node("temp", "text", bind = NodeBinding(KITCHEN), props = mapOf("showWhen" to "on")),
            ),
        )

        val screen = Screen("s", "Free", pages = listOf(Page("home", "Home", root = root)))
        val doc = ScreenRenderer.render(screen, tablet, input())
        val name = Vars.tile("note", KEY_SHOWN)

        assertEquals(Vars.GONE.toString(), doc.vars(states)[name]?.value)
        assertEquals(Vars.VISIBLE.toString(), doc.vars(withState(LAMP, "on"))[name]?.value)
        assertTrue(doc.docContext.declares(Vars.entity(KITCHEN, Vars.KEY_ON)), "the older showWhen prop still works")
    }

    private fun freeForm(vararg children: Node): RenderedDoc {
        val root = Node("root", "column", size = NodeSize("fill", "fill"), children = children.toList())
        val screen = Screen("s", "Free", pages = listOf(Page("home", "Home", root = root)))

        return ScreenRenderer.render(screen, tablet, input())
    }

    @Test
    fun aCardsBackgroundTurnsGreenWhileASwitchIsOn() {
        val card = Node(
            "card",
            "column",
            style = NodeStyle(background = "card"),
            children = listOf(Node("label", "text", props = mapOf("text" to "Lamp"))),
            colorWhen = listOf(ColorRule(Condition(LAMP, op = ConditionOp.ON), color = "green")),
        )

        val doc = freeForm(card)
        val name = Vars.tile("card", "rule_background")

        assertEquals(VarValue.color(name, Themes.RPI[Role.CARD]), doc.vars(states)[name], "off keeps its own fill")
        assertEquals(VarValue.color(name, Themes.RPI[Pastel.GREEN]), doc.vars(withState(LAMP, "on"))[name])
    }

    @Test
    fun eachRuleColoursItsOwnPart() {
        val on = Condition(LAMP, op = ConditionOp.ON)

        val text = Node(
            "word",
            "text",
            props = mapOf("text" to "Lamp", "color" to "ink_soft"),
            colorWhen = listOf(
                ColorRule(on, color = "#FF112233", target = ColorTarget.COLOR),
                ColorRule(on, color = "accent", target = ColorTarget.BORDER),
            ),
        )

        val doc = freeForm(text)
        val ink = Vars.tile("word", "rule_color")
        val edge = Vars.tile("word", "rule_border")
        val lit = withState(LAMP, "on")

        assertEquals(VarValue.color(ink, Themes.RPI[Role.INK_SOFT]), doc.vars(states)[ink])
        assertEquals(VarValue.color(ink, 0xFF112233.toInt()), doc.vars(lit)[ink])
        assertEquals(VarValue.color(edge, 0), doc.vars(states)[edge], "a border only a rule colours is clear")
        assertEquals(VarValue.color(edge, Themes.RPI[Role.ACCENT]), doc.vars(lit)[edge])
        assertFalse(doc.docContext.declares(Vars.tile("word", "rule_background")), "no rule paints its fill")
    }

    @Test
    fun aBoundIconsColourRuleWinsOverItsOnColour() {
        val icon = Node(
            "bulb",
            "icon",
            bind = NodeBinding(LAMP),
            props = mapOf("icon" to "mdi:lightbulb", "colorOn" to "yellow"),
            colorWhen = listOf(
                ColorRule(Condition(KITCHEN, op = ConditionOp.ABOVE, value = "30"), "red", ColorTarget.COLOR),
            ),
        )

        val doc = freeForm(icon)
        val name = Vars.tile("bulb", Vars.KEY_ICON)
        val warmAndOn = withState(LAMP, "on") + (KITCHEN to states.getValue(KITCHEN).copy(state = "31"))

        assertEquals(VarValue.color(name, Themes.RPI[Pastel.YELLOW]), doc.vars(withState(LAMP, "on"))[name])
        assertEquals(VarValue.color(name, Themes.RPI[Pastel.RED]), doc.vars(warmAndOn)[name])
    }

    @Test
    fun oneLabelSaysOneThingWhileOnAndAnotherWhileOff() {
        val label = Node(
            "porch",
            "text",
            props = mapOf("text" to "Porch light is off"),
            textWhen = listOf(TextRule(Condition(LAMP, op = ConditionOp.ON), text = "Porch light is on")),
        )

        val doc = freeForm(label)
        val name = nodeVar("porch")

        assertEquals(VarValue.string(name, "Porch light is off"), doc.vars(states)[name])
        assertEquals(VarValue.string(name, "Porch light is on"), doc.vars(withState(LAMP, "on"))[name])
    }
}
