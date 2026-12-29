@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.HaRenderFlags
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.bindChoices
import tech.shaffersoftworks.remotescreens.server.render.surfaceColor
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.KEY_CORNER_DIVISOR
import tech.shaffersoftworks.remotescreens.server.render.widgets.KEY_ICON_DP
import tech.shaffersoftworks.remotescreens.server.render.widgets.KEY_ICON_GAP_DP
import tech.shaffersoftworks.remotescreens.server.render.widgets.KEY_PADDING_DP
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.choiceRow
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.levelBar
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.server.render.widgets.toggleIcon
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Catalogue

/** Sizes, in dp, shared by every card: the panel, its header, keys, level bars and swatches. */
internal object CardChrome {
    const val CAMERA_RESERVE_DP = 120f
    const val PANEL_CORNER_DP = 10f
    const val SECTION_GAP_DP = 12f
    const val HEADER_GAP_DP = 14f
    const val CARD_GAP_DP = 16f
    const val MEDIA_KEY_GAP_DP = 18f
    const val PANEL_PAD_DP = 20f
    const val CLOSE_KEY_DP = 40f
    const val SWATCH_DP = 46f
    const val FLOW_KEY_H_DP = 48f
    const val WIDE_KEY_H_DP = 52f
    const val MEDIA_CTRL_DP = 60f
    const val ROW_GAP_DP = 6f
    const val FLOW_PAD_DP = 8f
    const val PANEL_MARGIN_DP = 32f
    /** Space above and below the card, matching the lights detail dialog. */
    const val PANEL_MARGIN_V_DP = 24f
    const val PANEL_MAX_WIDTH_DP = 620f
    const val LEVEL_STEPS = HaRenderFlags.CARD_LEVEL_STEPS
    const val LEVEL_DEFAULT_MAX = 100.0
    const val FLOW_KEYS_SEGMENT_MAX = 5
    const val FLOW_KEY_SEG_H_DP = 42f
    /** Opaque alpha in the high byte; not a theme colour (see Color.kt / Themes.kt inventory). */
    const val OPAQUE_ALPHA_BYTE = 0xFF
    const val OPAQUE_ARGB = OPAQUE_ALPHA_BYTE shl 24
    const val SOURCES_TAKE = 16
    const val STACKED_ICON_DP = 24f
    /** The width of a letter that is wide enough for almost any word, in parts of the text size. */
    const val LETTER_RATIO = 0.56f
}

/** An action on the entity card for [entityId], stored on the tile id `e:` plus that id. */
internal fun entityAction(
    entityId: String,
    verb: String,
    arg: String = "",
) = ActionRef(
    tile = "e:$entityId",
    verb = verb,
    arg = arg,
)

/**
 * The card's top row: a round close key (`_`/`close`), then the entity's name and state, centred. The energy card
 * shows "House" instead.
 */
internal fun DocContext.header(entityId: String, card: CardType) {
    val ink = role(Role.INK)
    val soft = role(Role.INK_SOFT)

    // Mockup: circular close on the left, title centred (balanced by a matching spacer).
    rcScope.Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
        val doc = this@header

        doc.key(
            ref = ActionRef("_", "close"),
            icon = "close",
            heightDp = CardChrome.CLOSE_KEY_DP,
            widthDp = CardChrome.CLOSE_KEY_DP,
            round = true,
        )

        Column(Modifier.horizontalWeight(1f), horizontal = RcHorizontalPositioning.Center) {
            if (card == CardType.ENERGY) {
                doc.label(
                    text = doc.i18n.t("ui.house"),
                    sp = Type.HEADLINE,
                    color = ink,
                    weight = Weight.SEMI_BOLD,
                    align = RcTextAlign.Center,
                )
            } else {
                doc.label(
                    text = doc.text(Vars.entity(entityId, Vars.KEY_NAME)),
                    sp = Type.HEADLINE,
                    color = ink,
                    weight = Weight.SEMI_BOLD,
                    align = RcTextAlign.Center,
                )

                doc.label(
                    text = doc.text(Vars.entity(entityId, Vars.KEY_STATE)),
                    sp = Type.BODY,
                    color = soft,
                    align = RcTextAlign.Center,
                )
            }
        }

        Spacer(
            Modifier.size(
                width = doc.units.px(CardChrome.CLOSE_KEY_DP),
                height = doc.units.px(CardChrome.CLOSE_KEY_DP),
            ),
        )
    }
}

/** As wide as the body of the card. On a panel that leaves out the bar at its right, which shows the scrolling. */
internal fun DocContext.cardWidth(): Modifier =
    cardSizes.panelWidth?.let { Modifier.width(units.px(it)) } ?: Modifier.fillMaxWidth()

/**
 * The large round on/off key, coloured from the card's own tile colours, with the domain's catalogue icon. Taps
 * [verb] (`toggle` unless given) and registers it as a prediction, so the key flips before Home Assistant answers.
 */
internal fun DocContext.bigToggle(
    entityId: String,
    entityState: EntityState?,
    verb: String = "toggle",
) {
    val spec = Catalogue.of(entityState?.domain?.value.orEmpty())
    val action = entityAction(entityId, verb)
    registerPrediction(action, entityId)

    rcScope.Box(
        cardWidth(),
        horizontal = RcHorizontalPositioning.Center,
    ) {
        val doc = this@bigToggle

        Box(
            modifier = doc.withTapAction(
                Modifier.size(
                    width = doc.units.px(doc.cardSizes.toggle),
                    height = doc.units.px(doc.cardSizes.toggle),
                ).clip(
                    doc.rounded((doc.cardSizes.toggle) / 2f),
                ).background(
                    color = doc.color(
                        name = Vars.tile(
                            tileId = CardRenderer.TILE,
                            key = Vars.KEY_BG,
                        ),
                    ),
                ),
                action,
            ),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            doc.toggleIcon(
                entityId = entityId,
                off = spec?.icon ?: "power",
                on = spec?.iconOn,
                sizeDp = doc.cardSizes.toggleIcon,
                color = doc.color(
                    Vars.tile(
                        tileId = CardRenderer.TILE,
                        key = Vars.KEY_BG_INK,
                    ),
                ),
            )
        }
    }
}

/** A small heading between a card's sections. */
internal fun DocContext.section(title: String) {
    spacer(cardSizes.sectionGap)

    label(
        text = title,
        sp = Type.BODY,
        color = role(Role.INK_SOFT),
        weight = Weight.SEMI_BOLD,
    )

    spacer(CardChrome.FLOW_PAD_DP)
}

/**
 * A level bar the user taps along, in [CardChrome.LEVEL_STEPS] steps from [min] to [max]. Each step taps [verb] with
 * the value as its arg (whole numbers without a decimal), registered as a prediction. The fill follows the entity's
 * [level] variable.
 */
internal fun DocContext.bar(
    entityId: String,
    verb: String,
    width: Float,
    min: Double = 0.0,
    max: Double = CardChrome.LEVEL_DEFAULT_MAX,
    level: String = Vars.KEY_LEVEL,
) {
    levelBar(
        level = float(Vars.entity(entityId, level)),
        widthDp = width,
        heightDp = cardSizes.levelBar,
        fill = surfaceColor(Role.ACCENT),
        track = role(Role.TRACK),
        steps = CardChrome.LEVEL_STEPS,
    ) { step ->
        val value = min + (max - min) * step / CardChrome.LEVEL_STEPS.toDouble()

        val action = entityAction(
            entityId = entityId,
            verb = verb,
            arg = if (value % 1.0 == 0.0) {
                value.toInt().toString()
            } else {
                "%.1f".format(
                    java.util.Locale.ROOT,
                    value,
                )
            },
        )

        registerPrediction(action, entityId)
        action
    }
}

/** A row of round colour swatches, each tapping its own action. */
internal fun DocContext.swatches(colors: List<Pair<Int, ActionRef>>) {
    val panelWidth = cardSizes.panelWidth

    if (panelWidth != null) {
        keyRows(count = colors.size, keyDp = CardChrome.SWATCH_DP, widthDp = panelWidth) { index, modifier ->
            rcScope.Box(modifier, horizontal = RcHorizontalPositioning.Center) { swatch(colors[index]) }
        }

        return
    }

    rcScope.Row(
        cardWidth(),
        horizontal = RcRowHorizontalPositioning.SpaceBetween,
    ) {
        val doc = this@swatches

        for (color in colors) doc.swatch(color)
    }
}

private fun DocContext.swatch(color: Pair<Int, ActionRef>) {
    val [argb, ref] = color

    rcScope.Box(
        withTapAction(
            Modifier.size(units.px(CardChrome.SWATCH_DP), units.px(CardChrome.SWATCH_DP))
                .clip(rounded(CardChrome.SWATCH_DP / 2f))
                .background(constantColor(argb or CardChrome.OPAQUE_ARGB)),
            ref,
        ),
    )
}

/**
 * One key per choice, tapping [verb] with the choice's value; the key whose value [chosen] returns is lit, through
 * bound variables, so a change does not rebuild. Two to five choices (or [isSegmented]) draw as one segmented row;
 * more wrap as separate keys.
 */
internal fun DocContext.flowKeys(
    entityId: String,
    verb: String,
    choices: List<Pair<String, String>>,
    isSegmented: Boolean = false,
    chosen: (EntityState) -> String?,
) {
    bindChoices(
        scopeId = entityId,
        group = verb,
        entityId = entityId,
        choices = choices.map { it.first },
        chosen = chosen,
    )

    val panelWidth = cardSizes.panelWidth

    when {
        panelWidth != null -> {
            val keyDp = choices.maxOfOrNull { [_, word] -> wordKeyWidth(word) } ?: 0f

            keyRows(count = choices.size, keyDp = keyDp, widthDp = panelWidth) { index, modifier ->
                choiceKey(entityId = entityId, verb = verb, index = index, choice = choices[index], modifier = modifier)
            }
        }
        isSegmented || choices.size in 2..CardChrome.FLOW_KEYS_SEGMENT_MAX -> choiceRow(
            scopeId = entityId,
            group = verb,
            choices = choices,
            refFor = { entityAction(entityId = entityId, verb = verb, arg = it) },
            heightDp = CardChrome.FLOW_KEY_SEG_H_DP,
        )
        else -> wrappedChoices(entityId = entityId, verb = verb, choices = choices)
    }
}

private fun DocContext.wrappedChoices(entityId: String, verb: String, choices: List<Pair<String, String>>) {
    rcScope.Flow(cardWidth()) {
        val doc = this@wrappedChoices

        choices.forEachIndexed { index, choice ->
            Box(
                Modifier.padding(
                    start = 0f,
                    top = 0f,
                    end = doc.units.px(CardChrome.FLOW_PAD_DP),
                    bottom = doc.units.px(CardChrome.FLOW_PAD_DP),
                ),
            ) {
                doc.choiceKey(entityId = entityId, verb = verb, index = index, choice = choice)
            }
        }
    }
}

private fun DocContext.choiceKey(
    entityId: String,
    verb: String,
    index: Int,
    choice: Pair<String, String>,
    modifier: Modifier = Modifier,
) {
    val [value, word] = choice

    key(
        ref = entityAction(entityId = entityId, verb = verb, arg = value),
        text = word,
        bg = color(Vars.option(scope = entityId, group = verb, index = index, key = Vars.KEY_BG)),
        ink = color(Vars.option(scope = entityId, group = verb, index = index, key = Vars.KEY_INK)),
        heightDp = CardChrome.FLOW_KEY_SEG_H_DP,
        modifier = modifier,
    )
}

/** One key of [keyRow]. */
internal class CardKey(val ref: ActionRef, val word: String, val icon: String)

/** Two or three keys that share the width, each with an icon and a word. On a small panel the icon is over the word. */
internal fun DocContext.keyRow(keys: List<CardKey>) {
    rcScope.Row(cardWidth()) {
        val doc = this@keyRow

        keys.forEachIndexed { index, cardKey ->
            if (index > 0) Spacer(Modifier.width(doc.units.px(CardChrome.PANEL_CORNER_DP)))

            if (doc.cardSizes.isCompact) {
                doc.stackedKey(cardKey, Modifier.horizontalWeight(1f))
            } else {
                doc.key(
                    ref = cardKey.ref,
                    text = cardKey.word,
                    icon = cardKey.icon,
                    heightDp = doc.cardSizes.actionKey,
                    modifier = Modifier.horizontalWeight(1f),
                )
            }
        }
    }
}

private fun DocContext.stackedKey(cardKey: CardKey, modifier: Modifier) {
    val heightDp = cardSizes.actionKey

    val shape = modifier.height(units.px(heightDp))
        .clip(rounded(heightDp / KEY_CORNER_DIVISOR))
        .background(role(Role.KEY))

    rcScope.Column(
        modifier = withTapAction(shape, cardKey.ref),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@stackedKey
        val ink = doc.role(Role.INK)

        doc.icon(name = cardKey.icon, sizeDp = CardChrome.STACKED_ICON_DP, color = ink)
        doc.label(text = cardKey.word, sp = Type.CAPTION, color = ink, weight = Weight.MEDIUM)
    }
}

/**
 * [count] keys in rows, as many beside each other as are [keyDp] wide in [widthDp], and as even as that goes. [keyAt]
 * draws the key at an index with the modifier that gives it its part of the row.
 */
internal fun DocContext.keyRows(count: Int, keyDp: Float, widthDp: Float, keyAt: DocContext.(Int, Modifier) -> Unit) {
    val most = ((widthDp + CardChrome.FLOW_PAD_DP) / (keyDp + CardChrome.FLOW_PAD_DP)).toInt().coerceAtLeast(1)
    val rows = (count + most - 1) / most
    val perRow = if (rows == 0) return else (count + rows - 1) / rows

    for (indices in (0 until count).chunked(perRow)) {
        rcScope.Row(cardWidth()) {
            val doc = this@keyRows

            for (place in 0 until perRow) {
                if (place > 0) Spacer(Modifier.width(doc.units.px(CardChrome.FLOW_PAD_DP)))

                val index = indices.getOrNull(place)
                val cell = Modifier.horizontalWeight(1f)

                if (index == null) Spacer(cell) else doc.keyAt(index, cell)
            }
        }

        spacer(CardChrome.FLOW_PAD_DP)
    }
}

/** About how wide a key has to be to show all of [word], with an icon or without. */
internal fun wordKeyWidth(word: String, hasIcon: Boolean = false): Float =
    word.length * Type.BODY * CardChrome.LETTER_RATIO + 2 * KEY_PADDING_DP +
        if (hasIcon) KEY_ICON_DP + KEY_ICON_GAP_DP else 0f
