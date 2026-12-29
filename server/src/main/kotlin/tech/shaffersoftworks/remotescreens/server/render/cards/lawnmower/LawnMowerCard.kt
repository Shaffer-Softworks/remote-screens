@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.lawnmower

import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.CardKey
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.cards.keyRow
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer

/** Lawn mower card: keys that tap `start`, `pause` and `dock`. No attributes read. */
internal fun DocContext.lawnMowerCard(entityId: String) {
    spacer(CardChrome.FLOW_PAD_DP)

    keyRow(
        listOf(
            CardKey(ref = entityAction(entityId, "start"), word = i18n.t("ui.start"), icon = "play"),
            CardKey(ref = entityAction(entityId, "pause"), word = i18n.t("ui.pause"), icon = "pause"),
            CardKey(ref = entityAction(entityId, "dock"), word = i18n.t("ui.dock"), icon = "home-import-outline"),
        ),
    )
}
