package tech.shaffersoftworks.remotescreens.server.data.homeassistant

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/** The made-up domain of [templateEntityId]s. Home Assistant has no entities of its own in it. */
const val TEMPLATE_DOMAIN = "template"
private const val TEMPLATE_KEY_LENGTH = 16

/**
 * Where [HomeAssistant.states] keeps Home Assistant's rendering of [template] while it is followed
 * ([HomeAssistant.followTemplates]). Its state is the rendered text. The same template always gets the same id.
 */
fun templateEntityId(template: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(template.toByteArray())

    return "$TEMPLATE_DOMAIN." + digest.joinToString(separator = "") { "%02x".format(it) }.take(TEMPLATE_KEY_LENGTH)
}

/** Whether [entityId] is a [templateEntityId] rather than one of Home Assistant's entities. */
fun isTemplateEntityId(entityId: String): Boolean = entityId.startsWith("$TEMPLATE_DOMAIN.")

/** The text of a template's [result]: a string or number as it is, a list or a mapping as JSON. */
fun templateText(result: JsonElement?): String = when (result) {
    null, JsonNull -> ""
    is JsonPrimitive -> result.content
    else -> result.toString()
}

/** A rendering of [template] as the made-up state [HomeAssistant.states] keeps it in. */
fun templateState(template: String, text: String): EntityState =
    EntityState(entityId = templateEntityId(template), state = text)
