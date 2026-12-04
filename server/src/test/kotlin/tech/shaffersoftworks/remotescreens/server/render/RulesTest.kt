package tech.shaffersoftworks.remotescreens.server.render

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.ColorRule
import tech.shaffersoftworks.remotescreens.shared.Condition
import tech.shaffersoftworks.remotescreens.shared.ConditionOp
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.NodeBinding
import tech.shaffersoftworks.remotescreens.shared.NodeSize
import tech.shaffersoftworks.remotescreens.shared.Page
import tech.shaffersoftworks.remotescreens.shared.Screen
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
}
