package tech.shaffersoftworks.remotescreens.server.player.action

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ControlVerb
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HvacMode
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceRef
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.SwitchState
import tech.shaffersoftworks.remotescreens.shared.ActionSpec
import tech.shaffersoftworks.remotescreens.shared.Tile
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val DEFAULT_CLIMATE_MIN_TEMPERATURE = 5.0
private const val DEFAULT_CLIMATE_MAX_TEMPERATURE = 35.0
private const val DEFAULT_HUMIDITY_MIN = 0.0
private const val DEFAULT_HUMIDITY_MAX = 100.0
private const val DEFAULT_MIN_VALUE = 0.0
private const val DEFAULT_MAX_VALUE = 100.0
private const val MAX_WHOLE_NUMBER = 1e9
private const val FAHRENHEIT_FREEZE_POINT = 32.0
private const val FAHRENHEIT_SCALE = 1.8
/** ESPHome/mini-split signal that 1°F steps are not real device steps. */
private const val MINI_SPLIT_FAHRENHEIT_STEP = 2.0
private const val ARG_PLACEHOLDER = "\$arg"
private const val CODE_PLACEHOLDER = "\$code"

/** The tap's argument as typed text: always a string, never read as a number or a boolean like `$arg`. */
private const val TEXT_PLACEHOLDER = "\$text"
private val ARG_PART = Regex("\\\$arg[0-9]")
private val CLIMATE_SET_TEMPERATURE = ServiceRef(Domain.CLIMATE, "set_temperature")
private const val ATTR_TARGET_TEMP_LOW = "target_temp_low"
private const val ATTR_TARGET_TEMP_HIGH = "target_temp_high"
private const val ATTR_TEMPERATURE = "temperature"
private val FAHRENHEIT_UNIT_MARKERS = setOf("°F", "F", "°f", "f")

/** Fills the service data of a catalogue action with the tap's argument and a typed code. */
object ServiceDataBuilder {

    /** The service data of [action], with `$arg` and `$code` filled in. */
    fun build(
        action: ActionSpec,
        verb: String,
        arg: String,
        entity: EntityState?,
        code: String? = null,
    ): ServiceData {
        var resolvedArg = resolveArg(action = action, arg = arg, entity = entity)
        val serviceData = LinkedHashMap<String, JsonElement>()

        if (verb == "play_media" && resolvedArg.contains('|')) {
            val (contentType, contentId) = resolvedArg.split('|', limit = 2)
            resolvedArg = contentId
            serviceData["media_content_type"] = JsonPrimitive(contentType)
        }

        for ((key, template) in action.data) {
            if (key in serviceData) continue

            val filled = substitutePlaceholders(template = template, arg = resolvedArg, code = code)

            if (filled != JsonNull) serviceData[key] = filled
        }

        completeClimateTemperatureRange(serviceData = serviceData, action = action, entity = entity)

        return ServiceData(JsonObject(serviceData))
    }

    /**
     * Home Assistant requires `target_temp_low` and `target_temp_high` together in heat/cool,
     * and rejects a lone `temperature` in that mode. Catalogue steps often change one side (or the
     * compact tile still uses `temperature`); complete or rewrite the payload so HA accepts it.
     */
    private fun completeClimateTemperatureRange(
        serviceData: MutableMap<String, JsonElement>,
        action: ActionSpec,
        entity: EntityState?,
    ) {
        if (ServiceRef.parse(action.service) != CLIMATE_SET_TEMPERATURE || entity == null) return

        when {
            "temperature" in serviceData && entity.usesTemperatureRange() ->
                rewriteSingleTemperatureToRange(serviceData, entity)
            "temperature" in serviceData -> Unit
            else -> pairClimateRangeTargets(serviceData, entity)
        }
    }

    /** Copy the unchanged range side from the entity, then keep low ≤ high. */
    private fun pairClimateRangeTargets(
        serviceData: MutableMap<String, JsonElement>,
        entity: EntityState,
    ) {
        val changedLow = ATTR_TARGET_TEMP_LOW in serviceData
        val changedHigh = ATTR_TARGET_TEMP_HIGH in serviceData

        if (!changedLow && !changedHigh) return

        if (!changedLow) {
            entity.climate.targetTempLow?.let {
                serviceData[ATTR_TARGET_TEMP_LOW] = JsonPrimitive(integerWhenWhole(it))
            }
        }

        if (!changedHigh) {
            entity.climate.targetTempHigh?.let {
                serviceData[ATTR_TARGET_TEMP_HIGH] = JsonPrimitive(integerWhenWhole(it))
            }
        }

        coerceTemperatureRange(serviceData = serviceData, changedLow = changedLow, changedHigh = changedHigh)
    }

    /** Shift both ends of the range by the same delta the single setpoint would have applied. */
    private fun rewriteSingleTemperatureToRange(
        serviceData: MutableMap<String, JsonElement>,
        entity: EntityState,
    ) {
        val newTemp = (serviceData.remove("temperature") as? JsonPrimitive)?.doubleOrNull
        val low = entity.climate.targetTempLow
        val high = entity.climate.targetTempHigh

        if (newTemp == null || low == null || high == null) return

        val oldTemp = entity.climate.temperature ?: ((low + high) / 2.0)
        val delta = newTemp - oldTemp
        val range = allowedRange(entity, "temperature")
        serviceData[ATTR_TARGET_TEMP_LOW] = JsonPrimitive(integerWhenWhole((low + delta).coerceIn(range)))
        serviceData[ATTR_TARGET_TEMP_HIGH] = JsonPrimitive(integerWhenWhole((high + delta).coerceIn(range)))
        coerceTemperatureRange(serviceData = serviceData, changedLow = true, changedHigh = true)
    }

    private fun coerceTemperatureRange(
        serviceData: MutableMap<String, JsonElement>,
        changedLow: Boolean,
        changedHigh: Boolean,
    ) {
        val low = (serviceData[ATTR_TARGET_TEMP_LOW] as? JsonPrimitive)?.doubleOrNull
        val high = (serviceData[ATTR_TARGET_TEMP_HIGH] as? JsonPrimitive)?.doubleOrNull

        if (low == null || high == null || low <= high) return

        when {
            changedLow && !changedHigh ->
                serviceData[ATTR_TARGET_TEMP_HIGH] = JsonPrimitive(integerWhenWhole(low))
            changedHigh && !changedLow ->
                serviceData[ATTR_TARGET_TEMP_LOW] = JsonPrimitive(integerWhenWhole(high))
            else ->
                serviceData[ATTR_TARGET_TEMP_HIGH] = JsonPrimitive(integerWhenWhole(low))
        }
    }

    private fun EntityState.usesTemperatureRange(): Boolean =
        when (hvacMode) {
            HvacMode.HEAT_COOL -> true
            HvacMode.AUTO -> climate.hasTemperatureRange
            else -> false
        }

    /** An argument of `+0.5` or `-10` counts from the entity's current value, within its limits. */
    fun resolveArg(
        action: ActionSpec,
        arg: String,
        entity: EntityState?,
    ): String {
        val relativeTo = action.relative
        val delta = arg.takeIf { it.startsWith('+') || it.startsWith('-') }?.toDoubleOrNull()

        if (relativeTo == null || entity == null || delta == null) return arg

        return scaledValue(relativeTo, entity)
            ?.let { base ->
                val stepped = (base + delta).coerceIn(allowedRange(entity, relativeTo))

                formatNumber(
                    snapClimateFahrenheitToWholeCelsius(value = stepped, relativeTo = relativeTo, entity = entity)
                )
            }
            ?: arg
    }

    /**
     * Mini-splits that only accept whole °C look jumpy in °F: 64−2 → 62, then the unit reports 63.
     * Snap only when `target_temp_step` is at least 2 (the device's signal that 1°F steps are not real).
     * Normal 1°F thermostats keep true ±1.
     */
    private fun snapClimateFahrenheitToWholeCelsius(
        value: Double,
        relativeTo: String,
        entity: EntityState,
    ): Double {
        if (!shouldSnapClimateFahrenheit(relativeTo = relativeTo, entity = entity)) {
            return value
        }

        val celsius = (value - FAHRENHEIT_FREEZE_POINT) / FAHRENHEIT_SCALE

        val wholeCelsiusFahrenheit =
            kotlin.math.round(celsius) * FAHRENHEIT_SCALE + FAHRENHEIT_FREEZE_POINT

        return kotlin.math.round(wholeCelsiusFahrenheit)
    }

    private fun shouldSnapClimateFahrenheit(relativeTo: String, entity: EntityState): Boolean {
        val isClimateTemperature = entity.domain == Domain.CLIMATE &&
            relativeTo in setOf(ATTR_TEMPERATURE, ATTR_TARGET_TEMP_LOW, ATTR_TARGET_TEMP_HIGH)

        val unit = entity.climate.temperatureUnit?.trim().orEmpty()
        val step = entity.climate.targetTempStep ?: return false

        return isClimateTemperature && unit in FAHRENHEIT_UNIT_MARKERS && step >= MINI_SPLIT_FAHRENHEIT_STEP
    }

    /** `$arg`, `$arg*2.55` or `$arg/100`, as a number where the argument is one. */
    fun argValue(expression: String, arg: String): JsonPrimitive {
        if (expression == ARG_PLACEHOLDER && (arg == Tile.OPTION_TRUE || arg == Tile.OPTION_FALSE)) {
            return JsonPrimitive(arg == Tile.OPTION_TRUE)
        }

        val (_, operator, factor) = parseExpression(expression)
        val number = arg.toDoubleOrNull()

        return if (number == null) {
            JsonPrimitive(arg)
        } else {
            val value = when (operator) {
                '*' -> number * factor
                '/' -> number / factor
                else -> number
            }

            if (operator == '*') {
                JsonPrimitive(
                    value.roundToInt(),
                )
            } else {
                JsonPrimitive(integerWhenWhole(value))
            }
        }
    }

    /** True when [template] is `$text`, the argument kept as typed. */
    fun isTextPlaceholder(template: String): Boolean = template == TEXT_PLACEHOLDER

    /** True when [text] starts with `$arg`, including scaled forms such as `$arg*2.55` and `$arg0`. */
    fun isArgExpression(text: String): Boolean = text.startsWith(ARG_PLACEHOLDER)

    /** A number as the tablet shows it: whole numbers without a decimal point, others with at most two decimals. */
    fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) {
            value.toLong().toString()
        } else {
            String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
        }

    private data class Expression(val key: String, val operator: Char?, val factor: Double)

    private fun parseExpression(expression: String): Expression {
        val operatorIndex = expression.indexOfFirst { it == '*' || it == '/' }

        if (operatorIndex < 0) return Expression(key = expression, operator = null, factor = 1.0)

        return Expression(
            key = expression.substring(0, operatorIndex),
            operator = expression[operatorIndex],
            factor = expression.substring(operatorIndex + 1).toDoubleOrNull() ?: 1.0,
        )
    }

    private fun scaledValue(expression: String, entity: EntityState): Double? {
        val (key, operator, factor) = parseExpression(expression)
        val raw = if (key == "state") entity.numericState() else entity.attributeNumber(key)
        raw ?: return if (key == ControlVerb.BRIGHTNESS && entity.switchState == SwitchState.OFF) 0.0 else null

        return when (operator) {
            '*' -> raw * factor
            '/' -> raw / factor
            else -> raw
        }
    }

    /** The min and max [entity] accepts for [relativeTo]. */
    private fun allowedRange(entity: EntityState, relativeTo: String): ClosedFloatingPointRange<Double> = when {
        entity.domain == Domain.CLIMATE || entity.domain == Domain.WATER_HEATER ->
            (entity.climate.minTemp ?: DEFAULT_CLIMATE_MIN_TEMPERATURE)..
                (entity.climate.maxTemp ?: DEFAULT_CLIMATE_MAX_TEMPERATURE)
        entity.domain == Domain.HUMIDIFIER && relativeTo == "humidity" ->
            (entity.humidifier.minHumidity ?: DEFAULT_HUMIDITY_MIN)..
                (entity.humidifier.maxHumidity ?: DEFAULT_HUMIDITY_MAX)
        relativeTo.startsWith("state") ->
            (entity.input.min ?: DEFAULT_MIN_VALUE)..(entity.input.max ?: DEFAULT_MAX_VALUE)
        else -> DEFAULT_MIN_VALUE..DEFAULT_MAX_VALUE
    }

    /** Replaces `$arg`, `$argN`, and `$code` in [template]. A missing code or argument part becomes JSON null. */
    private fun substitutePlaceholders(template: Any, arg: String, code: String?): JsonElement = when (template) {
        is String -> when {
            template == CODE_PLACEHOLDER -> code?.let { JsonPrimitive(it) } ?: JsonNull
            isTextPlaceholder(template) -> JsonPrimitive(arg)
            ARG_PART.matches(template) -> argumentPart(template, arg)
            isArgExpression(template) -> argValue(template, arg)
            else -> JsonPrimitive(template)
        }
        is List<*> -> JsonArray(
            template.filterNotNull().map {
                substitutePlaceholders(template = it, arg = arg, code = code)
            },
        )
        is Map<*, *> -> JsonObject(
            template.entries
                .filter { (_, value) -> value != null }
                .associate { (key, value) -> key.toString() to substitutePlaceholders(
                    template = checkNotNull(value),
                    arg = arg,
                    code = code,
                ) },
        )
        is Boolean -> JsonPrimitive(template)
        is Number -> JsonPrimitive(template)
        else -> JsonPrimitive(template.toString())
    }

    /** `$arg1` is the second comma-separated part of the argument, so `255,0,0` fills `[$arg0, $arg1, $arg2]`. */
    private fun argumentPart(template: String, arg: String): JsonElement {
        val part = arg.split(',').getOrNull(template.removePrefix(ARG_PLACEHOLDER).toInt())?.trim()
            ?: return JsonNull

        return argValue(ARG_PLACEHOLDER, part)
    }

    /** A whole number as a long, otherwise [value] itself. */
    private fun integerWhenWhole(value: Double): Number =
        if (value % 1.0 == 0.0 && abs(value) < MAX_WHOLE_NUMBER) value.toLong() else value
}
