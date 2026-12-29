@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards.alarm

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AlarmState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.AlarmVerb
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.cards.CardChrome
import tech.shaffersoftworks.remotescreens.server.render.cards.cardWidth
import tech.shaffersoftworks.remotescreens.server.render.cards.entityAction
import tech.shaffersoftworks.remotescreens.server.render.cards.keyRows
import tech.shaffersoftworks.remotescreens.server.render.cards.section
import tech.shaffersoftworks.remotescreens.server.render.cards.wordKeyWidth
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.Verb

private const val ALARM_FEAT_ARM_HOME = 1
private const val ALARM_FEAT_ARM_AWAY = 2
private const val ALARM_FEAT_ARM_NIGHT = 4
private const val ALARM_FEAT_ARM_VACATION = 32
private const val KEYPAD_COLS = 3
private const val WIDE_KEYPAD_COLS = 6
private const val WIDE_KEYPAD_MIN_DP = 280f
private const val KEYPAD_KEY_MAX_DP = 110f

/**
 * Alarm panel card. Reads `supported_features` (arm home, away, night, vacation) and `code_format`. Taps one key per
 * supported arm mode (`arm_home`, `arm_away`, `arm_night`, `arm_vacation`) plus `disarm`; with a code format it adds
 * the [keypad].
 */
internal fun DocContext.alarmCard(entityId: String, entityState: EntityState?, width: Float) {
    val features = entityState?.features() ?: 0

    val modes = listOfNotNull(
        AlarmVerb.ARM_HOME.takeIf { features and ALARM_FEAT_ARM_HOME != 0 },
        AlarmVerb.ARM_AWAY.takeIf { features and ALARM_FEAT_ARM_AWAY != 0 },
        AlarmVerb.ARM_NIGHT.takeIf { features and ALARM_FEAT_ARM_NIGHT != 0 },
        AlarmVerb.ARM_VACATION.takeIf { features and ALARM_FEAT_ARM_VACATION != 0 },
    )

    bindValues(entityId) {
        listOf(
            VarValue.string(
                name = Vars.tile("e:$entityId", "code"),
                value = "",
            ),
        )
    }

    spacer(CardChrome.FLOW_PAD_DP)

    val panelWidth = cardSizes.panelWidth
    val keys = modes + AlarmVerb.DISARM

    if (panelWidth != null) {
        val keyDp = keys.maxOf { wordKeyWidth(word = armWord(it), hasIcon = true) }

        keyRows(count = keys.size, keyDp = keyDp, widthDp = panelWidth) { index, modifier ->
            armKey(entityId = entityId, verb = keys[index], modifier = modifier)
        }
    } else {
        rcScope.Flow(cardWidth()) {
            val doc = this@alarmCard

            for (mode in keys) {
                Box(
                    Modifier.padding(
                        start = 0f,
                        top = 0f,
                        end = doc.units.px(CardChrome.FLOW_PAD_DP),
                        bottom = doc.units.px(CardChrome.FLOW_PAD_DP),
                    ),
                ) {
                    doc.armKey(entityId = entityId, verb = mode)
                }
            }
        }
    }

    if (entityState?.alarm?.codeFormat != null) {
        section(i18n.t("ui.code"))
        keypad(entityId, width)
    }
}

private fun DocContext.armKey(entityId: String, verb: String, modifier: Modifier = Modifier) {
    key(
        ref = entityAction(entityId, verb),
        text = armWord(verb),
        icon = if (verb == AlarmVerb.DISARM) "shield-off" else "shield-lock",
        heightDp = CardChrome.WIDE_KEY_H_DP,
        modifier = modifier,
    )
}

private fun DocContext.armWord(verb: String): String = i18n.state(
    Domain.ALARM_PANEL.value,
    if (verb == AlarmVerb.DISARM) {
        AlarmState.DISARMED.wire
    } else {
        verb.replace(AlarmVerb.ARM_PREFIX, AlarmVerb.ARMED_PREFIX)
    },
)

/**
 * The code shown as typed (the tile variable `code`, cleared on each build) above a 3×4 keypad. Taps `code_digit`
 * with the digit, `code_clear` and `code_back`; the code itself is kept by the session, not here.
 */
internal fun DocContext.keypad(entityId: String, w: Float) {
    rcScope.Box(cardWidth(), horizontal = RcHorizontalPositioning.Center) {
        this@keypad.label(
            text = this@keypad.text(Vars.tile("e:$entityId", "code")),
            sp = cardSizes.display,
            color = this@keypad.role(Role.INK),
            weight = Weight.MEDIUM,
            align = RcTextAlign.Center,
        )
    }

    spacer(CardChrome.FLOW_PAD_DP)

    // On its side a small panel has no height for four rows and the code above them.
    val columns = if (cardSizes.isCompact && w >= WIDE_KEYPAD_MIN_DP) WIDE_KEYPAD_COLS else KEYPAD_COLS

    val keyW = minOf(
        (w - (columns - 1) * CardChrome.SECTION_GAP_DP) / columns,
        KEYPAD_KEY_MAX_DP,
    )

    for (row in keypadKeys(columns)) {
        rcScope.Row(cardWidth(), horizontal = RcRowHorizontalPositioning.Center) {
            val doc = this@keypad

            row.forEachIndexed { i, digit ->
                if (i > 0) {
                    Spacer(Modifier.width(doc.units.px(CardChrome.SECTION_GAP_DP)))
                }

                when (digit) {
                    "clear" -> doc.key(
                        ref = entityAction(entityId, Verb.CODE_CLEAR.wire),
                        icon = "close",
                        heightDp = cardSizes.keypadKey,
                        widthDp = keyW,
                    )
                    "back" -> doc.key(
                        ref = entityAction(entityId, Verb.CODE_BACK.wire),
                        icon = "backspace-outline",
                        heightDp = cardSizes.keypadKey,
                        widthDp = keyW,
                    )
                    else -> doc.key(
                        ref = entityAction(entityId = entityId, verb = Verb.CODE_DIGIT.wire, arg = digit),
                        text = digit,
                        heightDp = cardSizes.keypadKey,
                        widthDp = keyW,
                    )
                }
            }
        }

        spacer(CardChrome.PANEL_CORNER_DP)
    }
}

/** Clear and back are at the ends of the last row, so where they go depends on how many [columns] there are. */
private fun keypadKeys(columns: Int): List<List<String>> {
    val digits = ('1'..'9').map { it.toString() }
    val last = digits.drop(digits.size / columns * columns)

    return digits.dropLast(last.size).chunked(columns) + listOf(last + listOf("clear", "0", "back"))
}
