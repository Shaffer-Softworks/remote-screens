@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.notifications

import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureSource
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationKind
import tech.shaffersoftworks.remotescreens.server.notifications.ShadeItem
import tech.shaffersoftworks.remotescreens.server.notifications.ShadeView
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.keptVerticalScroll
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColor
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.verticalWeight
import androidx.compose.remote.creation.dsl.width

/**
 * The notification shade: a panel pulled down from the top of the tablet over a scrim, listing alerts that still
 * need someone, today's notifications, and the earlier ones folded under a key. A tap on a row opens it (its whole
 * message, the camera, every button); the × takes it out of this tablet's shade. Every tap is `shade|<verb>|<arg>`,
 * which the session answers; the scrim and the handle close it with `_|close`.
 */
object NotificationShadeRenderer {
    const val TILE = "shade"

    private const val PANEL_HEIGHT_RATIO = 0.92f
    private const val PANEL_CORNER_DP = 28f
    private const val PANEL_PAD_H_DP = 32f
    private const val PANEL_PAD_TOP_DP = 20f
    private const val HEADER_KEY_DP = 44f
    private const val HEADER_GAP_DP = 12f
    private const val BADGE_PAD_H_DP = 10f
    private const val BADGE_HEIGHT_DP = 26f
    private const val LIST_GAP_DP = 10f
    private const val SECTION_GAP_DP = 18f
    private const val ROW_CORNER_DP = 18f
    private const val ROW_PAD_DP = 16f
    private const val ROW_ICON_DP = 44f
    private const val ROW_ICON_GLYPH_DP = 24f
    private const val ROW_GAP_DP = 16f
    private const val ROW_KEY_DP = 44f
    private const val UNREAD_DOT_DP = 10f
    private const val MESSAGE_LINES = 8
    private const val CAMERA_ASPECT = 9f / 16f
    private const val CAMERA_MAX_WIDTH_DP = 420f
    private const val CAMERA_CORNER_DP = 14f
    private const val CAMERA_REFRESH_S = 5
    private const val ACTION_KEY_DP = 48f
    private const val HANDLE_WIDTH_DP = 64f
    private const val HANDLE_HEIGHT_DP = 6f
    private const val HANDLE_AREA_DP = 28f
    private const val EMPTY_ICON_DP = 56f
    private const val MAX_BUTTONS = 2

    fun render(view: ShadeView, device: Device, input: RenderInput): RenderedDoc {
        val panelH = device.heightDp * PANEL_HEIGHT_RATIO
        val panelW = device.widthDp.toFloat()

        val [bytes, docContext] = DocContext.build(
            widthPx = device.widthPx,
            heightPx = device.heightPx,
            description = "Notifications",
            newContext = { input.context(device) },
        ) { docContext ->
            val scrim = docContext.withTapAction(
                Modifier.fillMaxSize().background(docContext.role(Role.SCRIM)),
                ActionRef("_", "close"),
            )

            Box(scrim) {
                docContext.panel(view = view, widthDp = panelW, heightDp = panelH)
            }
        }

        return RenderedDoc(bytes, docContext)
    }

    /** The panel: square at the top, rounded at the bottom, so it reads as pulled down from the edge. */
    private fun DocContext.panel(view: ShadeView, widthDp: Float, heightDp: Float) {
        val doc = this
        val size = Modifier.size(units.px(widthDp), units.px(heightDp))

        rcScope.Box(withTapAction(size, ActionRef("_", "noop"))) {
            Box(Modifier.fillMaxSize().clip(doc.rounded(PANEL_CORNER_DP)).background(doc.role(Role.CARD))) {}

            val square = Modifier.fillMaxWidth().height(doc.units.px(heightDp - PANEL_CORNER_DP))

            Box(
                square.background(doc.role(Role.CARD)),
            ) {}

            Column(
                Modifier.fillMaxSize().padding(
                    start = doc.units.px(PANEL_PAD_H_DP),
                    top = doc.units.px(PANEL_PAD_TOP_DP),
                    end = doc.units.px(PANEL_PAD_H_DP),
                    bottom = 0f,
                ),
            ) {
                doc.header(view)
                Spacer(Modifier.height(doc.units.px(SECTION_GAP_DP)))

                Column(Modifier.fillMaxWidth().verticalWeight(1f).keptVerticalScroll("shade")) {
                    if (view.isEmpty) doc.emptyState() else doc.sections(view)
                }

                doc.handle()
            }
        }
    }

    private fun DocContext.header(view: ShadeView) {
        val doc = this

        rcScope.Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
            doc.label(
                text = doc.i18n.t("ui.shade.title"),
                sp = Type.VALUE,
                color = doc.role(Role.INK),
                weight = Weight.MEDIUM,
            )

            if (view.unread > 0) {
                Spacer(Modifier.width(doc.units.px(HEADER_GAP_DP)))
                doc.badge(doc.i18n.t("ui.shade.new", "count" to view.unread))
            }

            Spacer(Modifier.horizontalWeight(1f))

            if (view.unread > 0) {
                doc.key(
                    ref = ActionRef(tile = TILE, verb = Verb.SHADE_MARK_READ),
                    text = doc.i18n.t("ui.shade.mark_read"),
                    heightDp = HEADER_KEY_DP,
                )

                Spacer(Modifier.width(doc.units.px(HEADER_GAP_DP)))
            }

            if (!view.isEmpty) {
                doc.key(
                    ref = ActionRef(tile = TILE, verb = Verb.SHADE_CLEAR_ALL),
                    text = doc.i18n.t("ui.shade.clear_all"),
                    heightDp = HEADER_KEY_DP,
                )

                Spacer(Modifier.width(doc.units.px(HEADER_GAP_DP)))
            }

            doc.key(
                ref = ActionRef("_", "close"),
                icon = "chevron-up",
                heightDp = HEADER_KEY_DP,
                widthDp = HEADER_KEY_DP,
                round = true,
            )
        }
    }

    private fun DocContext.badge(text: String) {
        val doc = this

        rcScope.Box(
            Modifier.height(units.px(BADGE_HEIGHT_DP))
                .clip(rounded(BADGE_HEIGHT_DP / 2f))
                .background(role(Role.ACCENT))
                .padding(start = units.px(BADGE_PAD_H_DP), top = 0f, end = units.px(BADGE_PAD_H_DP), bottom = 0f),
            vertical = RcVerticalPositioning.Center,
        ) {
            doc.label(text = text, sp = Type.BODY, color = doc.role(Role.KEY_ON_INK), weight = Weight.BOLD)
        }
    }

    private fun DocContext.sections(view: ShadeView) {
        section(title = i18n.t("ui.shade.needs_you"), items = view.needsYou, isFirst = true)
        section(title = i18n.t("ui.shade.today"), items = view.today, isFirst = view.needsYou.isEmpty())

        if (view.older.isEmpty()) return

        val isFirst = view.needsYou.isEmpty() && view.today.isEmpty()

        if (!isFirst) rcScope.Spacer(Modifier.height(units.px(SECTION_GAP_DP)))

        val olderLabel = if (view.showOlder) {
            i18n.t("ui.shade.hide_earlier")
        } else {
            i18n.t("ui.shade.earlier", "count" to view.older.size)
        }

        key(
            ref = ActionRef(tile = TILE, verb = Verb.SHADE_OLDER),
            text = olderLabel,
            icon = if (view.showOlder) "chevron-up" else "chevron-down",
            heightDp = HEADER_KEY_DP,
        )

        if (view.showOlder) section(title = null, items = view.older, isFirst = false)
    }

    private fun DocContext.section(title: String?, items: List<ShadeItem>, isFirst: Boolean) {
        if (items.isEmpty()) return

        if (!isFirst) rcScope.Spacer(Modifier.height(units.px(SECTION_GAP_DP)))

        if (title != null) {
            label(
                text = title.uppercase(i18n.locale),
                sp = Type.CAPTION,
                color = role(Role.INK_DIM),
                weight = Weight.MEDIUM,
            )

            rcScope.Spacer(Modifier.height(units.px(LIST_GAP_DP)))
        }

        items.forEachIndexed { index, item ->
            if (index > 0) rcScope.Spacer(Modifier.height(units.px(LIST_GAP_DP)))

            row(item)
        }
    }

    private fun DocContext.row(item: ShadeItem) {
        val doc = this
        val tone = toneOf(item)

        // Every row on the same key colour: the "Needs you" heading and the red Acknowledge key mark those alerts.
        val card = Modifier.fillMaxWidth().clip(rounded(ROW_CORNER_DP)).background(role(Role.KEY))

        rcScope.Column(card.padding(units.px(ROW_PAD_DP))) {
            Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
                Row(
                    doc.withTapAction(
                        Modifier.horizontalWeight(1f),
                        ActionRef(tile = TILE, verb = Verb.SHADE_EXPAND, arg = item.id),
                    ),
                    vertical = RcVerticalPositioning.Center,
                ) {
                    doc.levelIcon(item = item, tone = tone)
                    Spacer(Modifier.width(doc.units.px(ROW_GAP_DP)))

                    Column(Modifier.horizontalWeight(1f)) {
                        doc.label(
                            text = item.title,
                            sp = Type.TITLE,
                            color = doc.role(Role.INK),
                            weight = if (item.isUnread) Weight.SEMI_BOLD else Weight.NORMAL,
                            lines = if (item.isExpanded) 2 else 1,
                        )

                        doc.label(text = item.meta, sp = Type.BODY, color = doc.role(Role.INK_DIM))
                    }
                }

                if (!item.isExpanded) doc.inlineKeys(item)
            }

            if (item.isExpanded) doc.details(item)
        }
    }

    private fun DocContext.levelIcon(item: ShadeItem, tone: RcColor) {
        val doc = this

        rcScope.Box(Modifier.size(units.px(ROW_ICON_DP), units.px(ROW_ICON_DP))) {
            Box(
                Modifier.fillMaxSize().clip(doc.rounded(ROW_ICON_DP / 2f)).background(tone),
                horizontal = RcHorizontalPositioning.Center,
                vertical = RcVerticalPositioning.Center,
            ) {
                doc.icon(name = item.icon, sizeDp = ROW_ICON_GLYPH_DP, color = doc.role(Role.KEY_ON_INK))
            }

            if (item.isUnread) {
                Box(
                    Modifier.size(doc.units.px(UNREAD_DOT_DP), doc.units.px(UNREAD_DOT_DP))
                        .clip(doc.rounded(UNREAD_DOT_DP / 2f))
                        .background(doc.role(Role.ACCENT)),
                ) {}
            }
        }
    }

    /** A folded row: its first button (or Acknowledge for an alert waiting for one), then ×. */
    private fun DocContext.inlineKeys(item: ShadeItem) {
        val first = item.buttons.firstOrNull()

        when {
            item.needsYou -> {
                rcScope.Spacer(Modifier.width(units.px(ROW_GAP_DP)))
                acknowledgeKey(item)
            }
            first != null -> {
                rcScope.Spacer(Modifier.width(units.px(ROW_GAP_DP)))

                key(
                    ref = ActionRef(tile = TILE, verb = Verb.SHADE_BUTTON, arg = "${item.id}:0"),
                    text = first,
                    heightDp = ROW_KEY_DP,
                    bg = role(Role.CARD),
                )
            }
        }

        rcScope.Spacer(Modifier.width(units.px(ROW_GAP_DP / 2f)))
        dismissKey(item)
    }

    private fun DocContext.details(item: ShadeItem) {
        val doc = this

        if (item.message.isNotBlank()) {
            rcScope.Spacer(Modifier.height(units.px(LIST_GAP_DP)))
            label(text = item.message, sp = Type.TITLE, color = role(Role.INK_SOFT), lines = MESSAGE_LINES)
        }

        item.camera?.let { camera(item.id, it) }

        rcScope.Spacer(Modifier.height(units.px(LIST_GAP_DP)))

        rcScope.Row(Modifier.fillMaxWidth(), horizontal = RcRowHorizontalPositioning.End) {
            if (item.needsYou) {
                doc.acknowledgeKey(item)
                Spacer(Modifier.width(doc.units.px(HEADER_GAP_DP)))
            }

            item.buttons.take(MAX_BUTTONS).forEachIndexed { index, title ->
                doc.key(
                    ref = ActionRef(tile = TILE, verb = Verb.SHADE_BUTTON, arg = "${item.id}:$index"),
                    text = title,
                    heightDp = ACTION_KEY_DP,
                    bg = if (index == 0 && !item.needsYou) doc.role(Role.KEY_ON) else doc.role(Role.CARD),
                    ink = if (index == 0 && !item.needsYou) doc.role(Role.KEY_ON_INK) else doc.role(Role.INK),
                )

                Spacer(Modifier.width(doc.units.px(HEADER_GAP_DP)))
            }

            doc.key(
                ref = ActionRef(tile = TILE, verb = Verb.SHADE_DISMISS, arg = item.id),
                text = doc.i18n.t("ui.shade.dismiss"),
                heightDp = ACTION_KEY_DP,
                bg = doc.role(Role.CARD),
            )
        }
    }

    private fun DocContext.camera(id: String, camera: String) {
        val widthDp = CAMERA_MAX_WIDTH_DP
        val heightDp = widthDp * CAMERA_ASPECT
        val name = "shade.cam.$id"
        val widthPx = units.px(widthDp).toInt()
        val heightPx = units.px(heightDp).toInt()

        requestPicture(
            PictureSlot(
                name = name,
                source = PictureSource.Camera(camera),
                widthPx = widthPx,
                heightPx = heightPx,
                refreshSeconds = CAMERA_REFRESH_S,
            ),
        )

        rcScope.Spacer(Modifier.height(units.px(LIST_GAP_DP)))

        rcScope.Image(
            image = image(name = name, width = widthPx, height = heightPx),
            modifier = Modifier.size(units.px(widthDp), units.px(heightDp)).clip(rounded(CAMERA_CORNER_DP)),
            contentScale = RcContentScale.Crop,
        )
    }

    private fun DocContext.acknowledgeKey(item: ShadeItem) {
        key(
            ref = ActionRef(tile = TILE, verb = Verb.SHADE_BUTTON, arg = "${item.id}:ack"),
            text = i18n.t("ui.shade.acknowledge"),
            heightDp = ROW_KEY_DP,
            bg = role(Role.DANGER),
            ink = role(Role.INK),
        )
    }

    private fun DocContext.dismissKey(item: ShadeItem) {
        key(
            ref = ActionRef(tile = TILE, verb = Verb.SHADE_DISMISS, arg = item.id),
            icon = "close",
            heightDp = ROW_KEY_DP,
            widthDp = ROW_KEY_DP,
            bg = role(Role.CARD),
            ink = role(Role.INK_DIM),
            round = true,
        )
    }

    private fun DocContext.emptyState() {
        val doc = this

        rcScope.Column(
            Modifier.fillMaxWidth().padding(units.px(PANEL_PAD_H_DP)),
            horizontal = RcHorizontalPositioning.Center,
        ) {
            doc.icon(name = "bell-check-outline", sizeDp = EMPTY_ICON_DP, color = doc.role(Role.INK_DIM))
            Spacer(Modifier.height(doc.units.px(SECTION_GAP_DP)))

            doc.label(
                text = doc.i18n.t("ui.shade.empty"),
                sp = Type.HEADLINE,
                color = doc.role(Role.INK),
                align = RcTextAlign.Center,
            )

            doc.label(
                text = doc.i18n.t("ui.shade.empty_hint"),
                sp = Type.TITLE,
                color = doc.role(Role.INK_DIM),
                align = RcTextAlign.Center,
                lines = 2,
            )
        }
    }

    /** The grab handle at the bottom; a tap on it closes the shade. */
    private fun DocContext.handle() {
        val doc = this

        rcScope.Box(
            withTapAction(Modifier.fillMaxWidth().height(units.px(HANDLE_AREA_DP)), ActionRef("_", "close")),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            Box(
                Modifier.size(doc.units.px(HANDLE_WIDTH_DP), doc.units.px(HANDLE_HEIGHT_DP))
                    .clip(doc.rounded(HANDLE_HEIGHT_DP / 2f))
                    .background(doc.role(Role.TRACK)),
            ) {}
        }
    }

    private fun DocContext.toneOf(item: ShadeItem): RcColor = when {
        item.kind == NotificationKind.ANNOUNCEMENT -> role(Role.BLUE)
        item.level == "danger" -> role(Role.DANGER)
        item.level == "warning" -> role(Role.WARN)
        else -> role(Role.ACCENT)
    }
}
