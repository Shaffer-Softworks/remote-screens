@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.valve

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ControlVerb
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.CardKey
import tech.shaffersoftworks.remotescreens.server.render.cards.bar
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.cards.keyRow
import tech.shaffersoftworks.remotescreens.server.render.cards.section
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer

/** Valve card. Taps `open`, `stop` and `close`, and `position` on a bar when it reports `current_position`. */
internal fun DocContext.valveCard(entityId: String, entityState: EntityState?, width: Float) {
    spacer(CardChrome.FLOW_PAD_DP)

    keyRow(
        listOf(
            CardKey(ref = entityAction(entityId, "open"), word = i18n.t("ui.open"), icon = "valve-open"),
            CardKey(ref = entityAction(entityId, "stop"), word = i18n.t("ui.stop"), icon = "stop"),
            CardKey(ref = entityAction(entityId, "close"), word = i18n.t("ui.close_cover"), icon = "valve-closed"),
        ),
    )

    if (entityState?.cover?.currentPosition != null) {
        section(i18n.t("ui.position"))
        bar(entityId = entityId, verb = ControlVerb.POSITION, width = width)
    }
}
