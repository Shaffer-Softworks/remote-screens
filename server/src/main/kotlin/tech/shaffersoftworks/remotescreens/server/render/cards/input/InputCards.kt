@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.input

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.padding
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.cardWidth
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer

/**
 * Input text card: the current text, and a key that taps `clear`. On a player with text input the text is a field:
 * a tap opens the keyboard, and closing it sets the entity. Older players show it read-only.
 */
internal fun DocContext.inputTextCard(entityId: String, entityState: EntityState?) {
    spacer(CardChrome.PANEL_CORNER_DP)

    if (capabilities.textInputClipPath) {
        entityTextInput(
            entityId = entityId,
            entityState = entityState,
            sp = Type.HEADLINE,
            ink = role(Role.INK),
            hintInk = role(Role.INK_FAINT),
            hint = i18n.t("ui.tap_to_type"),
            modifier = Modifier
                .fillMaxWidth()
                .clip(rounded(CardChrome.PANEL_CORNER_DP))
                .background(role(Role.TRACK))
                .padding(units.px(CardChrome.PANEL_CORNER_DP)),
        )
    } else {
        label(
            text = entityState?.state?.ifBlank { i18n.t("ui.empty_text") } ?: "—",
            sp = Type.HEADLINE,
            color = role(Role.INK),
            weight = Weight.MEDIUM,
        )
    }

    spacer(CardChrome.CARD_GAP_DP)

    key(
        ref = entityAction(entityId, "clear"),
        text = i18n.t("ui.clear"),
        icon = "close",
        heightDp = CardChrome.FLOW_KEY_H_DP,
        modifier = cardWidth(),
    )
}

/** Input datetime card: the state as text with a hint; it cannot be changed from the tablet. No taps. */
internal fun DocContext.inputDatetimeCard(
    @Suppress("UNUSED_PARAMETER") entityId: String,
    entityState: EntityState?,
) {
    spacer(CardChrome.PANEL_CORNER_DP)

    label(
        text = entityState?.state ?: "—",
        sp = cardSizes.display,
        color = role(Role.INK),
        weight = Weight.NORMAL,
        align = RcTextAlign.Center,
    )

    spacer(CardChrome.FLOW_PAD_DP)
    label(text = i18n.t("ui.datetime_hint"), sp = Type.BODY, color = role(Role.INK_SOFT), align = RcTextAlign.Center)
}
