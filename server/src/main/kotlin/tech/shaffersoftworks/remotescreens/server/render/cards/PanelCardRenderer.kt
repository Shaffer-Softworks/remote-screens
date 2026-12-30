@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.cards

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.leaveVacuumRooms
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.openVacuumRooms
import tech.shaffersoftworks.remotescreens.server.render.panels.vacuum.panelVacuumRooms
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.Verb

/**
 * An entity's card for an ESP32 panel, down to 240 × 320. It takes the whole glass: a Back key beside the entity's name
 * and state, and under them the same body as on a tablet, in a column that scrolls.
 */
internal object PanelCardRenderer {
    private const val MARGIN_DP = 10f

    /** At the right of the body, where the panel draws how far it is scrolled. */
    private const val SCROLL_BAR_DP = 8f
    private const val BACK_KEY_DP = 44f
    private const val HEADER_GAP_DP = 8f
    private const val NAME_DP = 19f

    /** The cards that need what a panel can't draw: a live picture, a map, or moving lines between energy sources. */
    val NOT_ON_PANEL = setOf(CardType.CAMERA, CardType.MAP, CardType.ENERGY)

    /** The catalogue's entries whose card is [NOT_ON_PANEL], for the editor. */
    val KINDS_WITHOUT_CARD: Set<String> = Catalogue.types.filterValues { spec ->
        CardType.fromWire(spec.card) in NOT_ON_PANEL
    }.keys

    /** The card document of [entityId]. [kind] and [colorKey] are as for [CardRenderer.render]. */
    fun render(
        entityId: String,
        kind: String?,
        device: Device,
        input: RenderInput,
        colorKey: String? = null,
    ): RenderedDoc {
        val entityState = input.states[entityId]
        val card = CardRenderer.cardTypeOf(kind = kind, entityId = entityId)
        val density = CardSizes.panelDensity(widthPx = device.widthPx, heightPx = device.heightPx)
        val widthDp = device.widthPx / density
        val heightDp = device.heightPx / density
        val bodyWidthDp = widthDp - 2 * MARGIN_DP - SCROLL_BAR_DP
        val bodyHeightDp = heightDp - 2 * MARGIN_DP - BACK_KEY_DP - HEADER_GAP_DP

        val [bytes, docContext] = DocContext.build(
            widthPx = device.widthPx,
            heightPx = device.heightPx,
            description = entityState?.name ?: entityId,
            newContext = {
                input.context(device.copy(density = density)).also { docContext ->
                    docContext.cardSizes = CardSizes.panel(
                        widthDp = widthDp,
                        heightDp = heightDp,
                        bodyWidthDp = bodyWidthDp,
                        bodyHeightDp = bodyHeightDp,
                    )
                }
            },
        ) { docContext ->
            CardRenderer.inCardColors(docContext, card, entityId, entityState, colorKey) {
                val glass = Modifier.fillMaxSize().background(docContext.role(Role.CARD))

                val rooms = if (card == CardType.VACUUM) docContext.openVacuumRooms(entityId) else null

                docContext.rcScope.Column(glass.padding(docContext.units.px(MARGIN_DP))) {
                    if (rooms != null) {
                        docContext.panelHeader(entityId = entityId, back = leaveVacuumRooms(entityId))
                        docContext.spacer(HEADER_GAP_DP)
                        docContext.panelVacuumRooms(entityId = entityId, vacuumRooms = rooms)

                        return@Column
                    }

                    docContext.panelHeader(entityId)
                    docContext.spacer(HEADER_GAP_DP)

                    Column(Modifier.fillMaxWidth().verticalWeight(1f).keptVerticalScroll("card.$entityId")) {
                        CardRenderer.body(
                            docContext = docContext,
                            card = card,
                            entityId = entityId,
                            entityState = entityState,
                            bodyWidthDp = bodyWidthDp,
                            historyHeightDp = bodyHeightDp,
                            pictureHeightDp = bodyHeightDp,
                        )
                    }
                }
            }
        }

        return RenderedDoc(bytes, docContext)
    }

    private fun DocContext.panelHeader(entityId: String, back: ActionRef = ActionRef("_", "close")) {
        rcScope.Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
            val doc = this@panelHeader

            doc.key(
                ref = back,
                icon = "arrow-left",
                heightDp = BACK_KEY_DP,
                widthDp = BACK_KEY_DP,
                round = true,
            )

            Spacer(Modifier.width(doc.units.px(MARGIN_DP)))

            Column(Modifier.horizontalWeight(1f)) {
                doc.label(
                    text = doc.text(Vars.entity(entityId, Vars.KEY_NAME)),
                    sp = NAME_DP,
                    color = doc.role(Role.INK),
                    weight = Weight.SEMI_BOLD,
                )

                doc.label(
                    text = doc.text(Vars.entity(entityId, Vars.KEY_STATE)),
                    sp = Type.BODY,
                    color = doc.role(Role.INK_SOFT),
                )
            }
        }
    }
}

/** [ref], or null when it opens a card and the tablet or panel being drawn for can't show the card of [kind]. */
internal fun DocContext.withoutMissingCard(ref: ActionRef?, kind: String?, entityId: String?): ActionRef? {
    if (ref == null || !capabilities.panel || ref.routedVerb != Verb.CARD) return ref

    val card = CardRenderer.cardTypeOf(kind = kind, entityId = entityId.orEmpty())
    val isShown = capabilities.panelCards && card !in PanelCardRenderer.NOT_ON_PANEL

    return if (isShown) ref else null
}

/** What a tap on something about [entityId] sends to open its card. Null when the player can't show that card. */
internal fun DocContext.cardRef(entityId: String): ActionRef? =
    withoutMissingCard(ref = ActionRef("e:$entityId", Verb.CARD), kind = null, entityId = entityId)
