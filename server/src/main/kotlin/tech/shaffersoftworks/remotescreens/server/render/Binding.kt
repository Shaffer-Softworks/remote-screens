package tech.shaffersoftworks.remotescreens.server.render

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.shared.VarValue

/**
 * How to compute some named variables from Home Assistant states. [entityId] is the entity they follow, used to
 * find the values a predicted tap changes, or null when they follow several entities.
 */
class Binding(
    val entityId: String?,
    val compute: (Map<String, EntityState>) -> List<VarValue>,
)
