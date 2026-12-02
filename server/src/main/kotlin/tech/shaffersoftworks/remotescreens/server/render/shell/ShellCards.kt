package tech.shaffersoftworks.remotescreens.server.render.shell

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.lights.LightsRoom
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.bindEntity
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.tap
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.VarValue

private const val POWER_KILOWATT = "kw"
private const val READING_FRACTION = 1

internal fun DocContext.rooms(): List<LightsRoom> = data.lightsRooms.take(ShellMetrics.MAX_ROOMS)

internal fun DocContext.first(domain: Domain): EntityState? =
    states.values.firstOrNull { domain.owns(it.entityId) }

internal fun DocContext.roomLight(room: LightsRoom?): EntityState? =
    room?.entityIds?.firstOrNull { Domain.LIGHT.owns(it) }?.let { states[it] }

internal fun EntityState.isPower(): Boolean {
    val unit = common.unitOfMeasurement?.lowercase().orEmpty()

    return Domain.SENSOR.owns(entityId) && (unit == "w" || unit == POWER_KILOWATT || common.deviceClass == "power")
}

internal fun DocContext.bindReading(entityId: String, key: String, power: Boolean) {
    bind(entityId) { latest ->
        val entity = latest[entityId]
        val temperature = entity?.climate?.currentTemperature
        val number = if (power) entity?.numericState() else temperature ?: entity?.numericState()
        val unit = entity?.common?.unitOfMeasurement.orEmpty()
        val digits = if (unit.lowercase() == POWER_KILOWATT) READING_FRACTION else 0
        val text = number?.let { i18n.number(it, digits) + if (power) " $unit" else "°" } ?: entity?.state.orEmpty()

        listOf(VarValue.string(key, text))
    }
}

private fun DocContext.shellCard(wDp: Float, hDp: Float, ref: ActionRef?, block: DocContext.() -> Unit) {
    var modifier = Modifier.size(units.px(wDp), units.px(hDp))
        .clip(rounded(ShellMetrics.CORNER_DP))
        .background(role(Role.CARD))
        .padding(units.px(ShellMetrics.PAD_DP))

    if (ref != null) modifier = tap(modifier, ref)

    rcScope.Column(modifier) { this@shellCard.block() }
}

internal fun DocContext.glanceCard(wDp: Float, hDp: Float) {
    val event = data.agenda?.events?.firstOrNull()?.summary.orEmpty()

    shellCard(wDp = wDp, hDp = hDp, ref = null) {
        label(text = text(Vars.TIME), sp = Type.DISPLAY, color = role(Role.INK), weight = Weight.LIGHT)
        label(text = text(Vars.DAY), sp = Type.TITLE, color = role(Role.INK_SOFT))
        label(text = text(Vars.TEMP), sp = Type.TITLE, color = role(Role.INK))
        label(text = text(Vars.SHELL_PEOPLE), sp = Type.BODY, color = role(Role.INK_SOFT))

        if (event.isNotEmpty()) {
            label(text = event, sp = Type.BODY, color = role(Role.ACCENT))
        }
    }
}

internal fun DocContext.readingCard(
    wDp: Float,
    hDp: Float,
    title: String,
    value: String,
    ref: ActionRef?,
) {
    shellCard(wDp = wDp, hDp = hDp, ref = ref) {
        label(text = title, sp = Type.BODY, color = role(Role.INK_SOFT))

        label(
            text = text(value),
            sp = Type.DISPLAY,
            color = role(Role.INK),
            weight = Weight.MEDIUM,
            align = RcTextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        label(text = i18n.t("ui.shell_now"), sp = Type.BODY, color = role(Role.INK_DIM))
    }
}

internal fun DocContext.destinations(wDp: Float, hDp: Float, links: List<ShellLink>) {
    val columns = ShellMetrics.DESTINATION_COLUMNS
    val rows = ShellMetrics.DESTINATION_ROWS
    val cellW = (wDp - ShellMetrics.GAP_DP * (columns - 1)) / columns
    val cellH = (hDp - ShellMetrics.GAP_DP * (rows - 1)) / rows

    rcScope.Column(Modifier.size(units.px(wDp), units.px(hDp))) {
        val doc = this@destinations

        for (row in 0 until rows) {
            if (row > 0) Spacer(Modifier.height(doc.units.px(ShellMetrics.GAP_DP)))

            rcScope.Row(Modifier.size(doc.units.px(wDp), doc.units.px(cellH))) {
                for (column in 0 until columns) {
                    val link = links.getOrNull(row * columns + column)

                    if (column > 0) Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

                    if (link == null) {
                        Spacer(Modifier.size(doc.units.px(cellW), doc.units.px(cellH)))
                    } else {
                        doc.destination(link = link, wDp = cellW, hDp = cellH)
                    }
                }
            }
        }
    }
}

private fun DocContext.destination(link: ShellLink, wDp: Float, hDp: Float) {
    val fill = if (link.isCurrent) role(Role.ACCENT) else role(Role.CARD)

    rcScope.Column(
        modifier = tap(
            Modifier.size(units.px(wDp), units.px(hDp)).clip(rounded(ShellMetrics.CORNER_DP)).background(fill),
            link.ref,
        ),
        horizontal = RcHorizontalPositioning.Center,
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@destination

        doc.icon(name = link.icon, sizeDp = ShellMetrics.ICON_DP, color = doc.role(Role.INK))
        Spacer(Modifier.height(doc.units.px(ShellMetrics.LABEL_GAP_DP)))

        doc.label(
            text = link.title,
            sp = Type.BODY,
            color = doc.role(Role.INK),
            align = RcTextAlign.Center,
            lines = 2,
            modifier = Modifier.width(doc.units.px(wDp - ShellMetrics.PAD_DP)),
        )
    }
}

internal fun DocContext.entityCard(wDp: Float, hDp: Float, title: String, entity: EntityState?) {
    val entityId = entity?.entityId
    val opensCard = entityId != null && !Domain.LIGHT.owns(entityId)

    val ref = entityId?.let { id ->
        ActionRef(tile = "e:$id", verb = if (opensCard) "card" else "toggle")
    }

    if (entityId != null) bindEntity(entityId)

    shellCard(wDp = wDp, hDp = hDp, ref = ref) {
        label(text = title, sp = Type.BODY, color = role(Role.INK_SOFT))

        if (entityId != null) {
            icon(name = iconFor(entityId), sizeDp = ShellMetrics.ICON_DP, color = role(Role.ACCENT))

            label(
                text = text(Vars.entity(entityId, Vars.KEY_NAME)),
                sp = Type.TITLE,
                color = role(Role.INK),
                weight = Weight.MEDIUM,
            )

            label(text = text(Vars.entity(entityId, Vars.KEY_STATE)), sp = Type.BODY, color = role(Role.INK_SOFT))
        }
    }
}

internal fun DocContext.hero(room: LightsRoom, wDp: Float, hDp: Float) {
    val camera = room.entityIds.firstOrNull { Domain.CAMERA.owns(it) }
    val pictureW = units.px(wDp).toInt().coerceAtLeast(1)
    val pictureH = units.px(hDp).toInt().coerceAtLeast(1)

    if (camera != null) {
        picture(
            PictureSlot(
                name = "shell.cam.$camera",
                source = "/api/camera_proxy/$camera",
                widthPx = pictureW,
                heightPx = pictureH,
                refreshSeconds = ShellMetrics.CAMERA_REFRESH_S,
                crop = true,
            ),
        )
    }

    rcScope.Box(
        modifier = Modifier.size(units.px(wDp), units.px(hDp))
            .clip(rounded(ShellMetrics.CORNER_DP))
            .background(role(Role.CARD)),
    ) {
        val doc = this@hero

        if (camera != null) {
            Image(
                image = doc.image(name = "shell.cam.$camera", width = pictureW, height = pictureH),
                modifier = Modifier.fillMaxSize(),
                contentScale = RcContentScale.Crop,
            )
        }

        rcScope.Column(Modifier.fillMaxSize().padding(doc.units.px(ShellMetrics.PAD_DP))) {
            doc.label(text = room.name, sp = Type.HEADLINE, color = doc.role(Role.INK), weight = Weight.MEDIUM)
            doc.label(text = doc.text(Vars.TEMP), sp = Type.BODY, color = doc.role(Role.INK))
            doc.label(text = doc.text(Vars.SHELL_PEOPLE), sp = Type.BODY, color = doc.role(Role.INK_SOFT))
            doc.label(text = doc.text(Vars.SHELL_POWER), sp = Type.BODY, color = doc.role(Role.INK_SOFT))
        }
    }
}

internal fun DocContext.roomList(rooms: List<LightsRoom>, selected: Int, wDp: Float, hDp: Float) {
    shellCard(wDp = wDp, hDp = hDp, ref = null) {
        label(text = i18n.t("ui.shell_rooms"), sp = Type.TITLE, color = role(Role.INK), weight = Weight.MEDIUM)

        rooms.forEachIndexed { index, room ->
            val fill = if (index == selected) role(Role.ACCENT) else role(Role.STRIP)
            val ref = ActionRef(tile = "_", verb = "set", arg = "${Vars.SHELL_ROOM}|$index")

            rcScope.Row(
                modifier = tap(
                    Modifier.fillMaxWidth().height(units.px(ShellMetrics.HEADER_DP))
                        .clip(rounded(ShellMetrics.CORNER_DP))
                        .background(fill)
                        .padding(start = units.px(ShellMetrics.PAD_DP), top = 0f, end = 0f, bottom = 0f),
                    ref,
                ),
                vertical = RcVerticalPositioning.Center,
            ) {
                this@roomList.label(text = room.name, sp = Type.BODY, color = role(Role.INK))
            }
        }
    }
}

private fun iconFor(entityId: String): String = when {
    Domain.LIGHT.owns(entityId) -> "lightbulb"
    Domain.LOCK.owns(entityId) -> "lock"
    Domain.CLIMATE.owns(entityId) -> "thermostat"
    Domain.VACUUM.owns(entityId) -> "robot-vacuum"
    else -> "circle"
}
