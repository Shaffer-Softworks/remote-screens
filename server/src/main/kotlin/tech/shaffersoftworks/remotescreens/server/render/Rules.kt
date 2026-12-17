package tech.shaffersoftworks.remotescreens.server.render

import androidx.compose.remote.creation.dsl.RcInteger
import kotlinx.serialization.json.JsonPrimitive
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Availability
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.ColorRule
import tech.shaffersoftworks.remotescreens.shared.Condition
import tech.shaffersoftworks.remotescreens.shared.ConditionOp
import tech.shaffersoftworks.remotescreens.shared.TextRule
import tech.shaffersoftworks.remotescreens.shared.VarValue

/** The variable a tile or component with `showWhen` is drawn by: [Vars.VISIBLE] while its conditions hold. */
const val KEY_SHOWN = "shown"

/**
 * Whether this condition holds in [states]. A condition without an entity tests [ownEntityId]; with neither it
 * fails. [isOn] says whether an available entity reads as on, as its tile would light up.
 */
fun Condition.holds(
    states: Map<String, EntityState>,
    ownEntityId: String?,
    isOn: (EntityState) -> Boolean,
): Boolean {
    val id = entityId?.ifBlank { null } ?: ownEntityId ?: return false
    val entityState = states[id]?.takeIf { Availability.of(it.state) == Availability.AVAILABLE }
    val reading = reading(states[id])

    return when (op) {
        ConditionOp.UNAVAILABLE -> entityState == null
        ConditionOp.ON -> entityState != null && isOn(entityState)
        ConditionOp.OFF -> entityState != null && !isOn(entityState)
        ConditionOp.IS -> reading?.equals(value.trim(), ignoreCase = true) == true
        ConditionOp.IS_NOT -> reading?.equals(value.trim(), ignoreCase = true) != true
        ConditionOp.ABOVE -> compared(reading)?.let { it > 0 } == true
        ConditionOp.BELOW -> compared(reading)?.let { it < 0 } == true
    }
}

/** The state, or the attribute the condition names, as text; null when the entity or attribute is missing. */
private fun Condition.reading(entityState: EntityState?): String? {
    val name = attribute?.ifBlank { null }
    val element = if (name == null) null else entityState?.attributes?.get(name)

    return when {
        entityState == null -> null
        name == null -> entityState.state
        element is JsonPrimitive -> element.content
        else -> element?.toString()
    }
}

/** [reading] against the value as numbers, or null when either is not a number. */
private fun Condition.compared(reading: String?): Int? {
    val number = reading?.trim()?.toDoubleOrNull()
    val limit = value.trim().toDoubleOrNull()

    return if (number == null || limit == null) null else number.compareTo(limit)
}

/**
 * The ARGB of the first of [rules] that holds in [states], in this document's palette, or null when none holds or
 * its colour is not a pastel key, a hex colour or a theme role.
 */
fun DocContext.ruleColor(rules: List<ColorRule>, states: Map<String, EntityState>, ownEntityId: String?): Int? =
    rules.firstOrNull { rule -> rule.condition.holds(states = states, ownEntityId = ownEntityId, isOn = ::isOn) }
        ?.let { rule -> Pastel.of(rule.color)?.argb ?: Themes.parse(rule.color) ?: Role.of(rule.color)?.argb }

/** The text of the first of [rules] that holds in [states], or null when none holds. */
fun DocContext.ruleText(rules: List<TextRule>, states: Map<String, EntityState>, ownEntityId: String?): String? =
    rules.firstOrNull { rule -> rule.condition.holds(states = states, ownEntityId = ownEntityId, isOn = ::isOn) }
        ?.text

/** Whether an available entity reads as on, in this document's language. */
fun DocContext.isOn(entityState: EntityState): Boolean = EntityPresenter.entityView(entityState, i18n).on

/**
 * The visibility of a tile or component that is drawn only while every condition in [conditions] holds:
 * `<scope>.shown`, recomputed whenever Home Assistant changes, with no rebuild.
 */
fun DocContext.shownWhen(name: String, conditions: List<Condition>, ownEntityId: String?): RcInteger {
    bindValues(entityId = null) { states ->
        val isShown = conditions.all { condition ->
            condition.holds(states = states, ownEntityId = ownEntityId, isOn = ::isOn)
        }

        listOf(VarValue.int(name, if (isShown) Vars.VISIBLE else Vars.GONE))
    }

    return int(name)
}
