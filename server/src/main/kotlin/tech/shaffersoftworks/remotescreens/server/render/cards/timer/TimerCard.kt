@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.timer

import androidx.compose.remote.creation.dsl.RcTextAlign
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.TimerState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.CardKey
import tech.shaffersoftworks.remotescreens.server.render.cards.cardWidth
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.cards.keyRow
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer

/** Timer card: the remaining time, keys that tap `start`, `pause` and `cancel`, and `finish` while active or paused. */
internal fun DocContext.timerCard(entityId: String, entityState: EntityState?) {
    spacer(CardChrome.PANEL_CORNER_DP)

    label(
        text = text(Vars.entity(entityId, Vars.KEY_VALUE)),
        sp = cardSizes.display,
        color = role(Role.INK),
        weight = Weight.NORMAL,
        align = RcTextAlign.Center,
    )

    spacer(CardChrome.CARD_GAP_DP)

    keyRow(
        listOf(
            CardKey(ref = entityAction(entityId, "start"), word = i18n.t("ui.start"), icon = "play"),
            CardKey(ref = entityAction(entityId, "pause"), word = i18n.t("ui.pause"), icon = "pause"),
            CardKey(ref = entityAction(entityId, "cancel"), word = i18n.t("ui.cancel"), icon = "close"),
        ),
    )

    if (entityState?.timerState in setOf(TimerState.ACTIVE, TimerState.PAUSED)) {
        spacer(CardChrome.PANEL_CORNER_DP)

        key(
            ref = entityAction(entityId, "finish"),
            text = i18n.t("ui.finish"),
            icon = "check",
            heightDp = CardChrome.FLOW_KEY_H_DP,
            modifier = cardWidth(),
        )
    }
}
