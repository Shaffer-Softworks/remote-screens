package tech.shaffersoftworks.remotescreens.server.render.shell

import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.fillMaxSize
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.PresenceState
import tech.shaffersoftworks.remotescreens.server.data.lights.LightsRoom
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.widgets.at
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.VarValue

internal fun DocContext.bindShellFacts() {
    val climate = first(Domain.CLIMATE)
    val power = states.values.firstOrNull { it.isPower() }

    bind(null) { latest ->
        val count = latest.values.count { Domain.PERSON.owns(it.entityId) && it.presenceState == PresenceState.HOME }

        val text = if (count == 0) {
            i18n.t("ui.nobody_home")
        } else {
            i18n.t("ui.people_home", "count" to count.toString())
        }

        listOf(VarValue.string(Vars.SHELL_PEOPLE, text))
    }

    climate?.let { entity -> bindReading(entityId = entity.entityId, key = Vars.SHELL_CLIMATE, power = false) }
    power?.let { entity -> bindReading(entityId = entity.entityId, key = Vars.SHELL_POWER, power = true) }
}

internal fun DocContext.shellHome(screen: Screen, frame: ShellFrame, links: List<ShellLink>) {
    if (screen.shell == Screen.DASHBOARD) {
        dashboard(frame = frame)
    } else {
        board(frame = frame, links = links)
    }
}

private fun DocContext.board(frame: ShellFrame, links: List<ShellLink>) {
    val innerW = frame.contentW - ShellMetrics.PAD_DP * 2
    val innerH = frame.contentH - ShellMetrics.PAD_DP * 2
    val topH = (innerH - ShellMetrics.GAP_DP) * ShellMetrics.TOP_SHARE
    val bottomH = innerH - ShellMetrics.GAP_DP - topH
    val clockW = (innerW - ShellMetrics.GAP_DP * 2) / 2
    val gaugeW = (innerW - ShellMetrics.GAP_DP * 2 - clockW) / 2
    val sideW = (innerW - ShellMetrics.GAP_DP * 2) / ShellMetrics.BOARD_SIDE_SLICES
    val destinationsW = innerW - ShellMetrics.GAP_DP * 2 - sideW * 2

    at(frame.contentX + ShellMetrics.PAD_DP, frame.contentY + ShellMetrics.PAD_DP) {
        rcScope.Column(Modifier.size(units.px(innerW), units.px(innerH))) {
            val doc = this@board

            rcScope.Row(Modifier.size(doc.units.px(innerW), doc.units.px(topH))) {
                doc.glanceCard(wDp = clockW, hDp = topH)

                Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

                doc.readingCard(
                    wDp = gaugeW,
                    hDp = topH,
                    title = doc.i18n.t("ui.shell_climate"),
                    value = Vars.SHELL_CLIMATE,
                    ref = doc.first(Domain.CLIMATE)?.let { ActionRef("e:${it.entityId}", "card") },
                )

                Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

                doc.readingCard(
                    wDp = gaugeW,
                    hDp = topH,
                    title = doc.i18n.t("ui.shell_power"),
                    value = Vars.SHELL_POWER,
                    ref = doc.states.values.firstOrNull { it.isPower() }?.let {
                        ActionRef("e:${it.entityId}", "card")
                    },
                )
            }

            Spacer(Modifier.height(doc.units.px(ShellMetrics.GAP_DP)))

            rcScope.Row(Modifier.size(doc.units.px(innerW), doc.units.px(bottomH))) {
                doc.destinations(
                    wDp = destinationsW,
                    hDp = bottomH,
                    links = links.dropLast(1).take(ShellMetrics.MAX_DESTINATIONS),
                )

                Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

                doc.entityCard(
                    wDp = sideW,
                    hDp = bottomH,
                    title = doc.i18n.t("ui.shell_lighting"),
                    entity = doc.roomLight(doc.rooms().firstOrNull()) ?: doc.first(Domain.LIGHT),
                )

                Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

                doc.entityCard(
                    wDp = sideW,
                    hDp = bottomH,
                    title = doc.i18n.t("ui.shell_security"),
                    entity = doc.first(Domain.LOCK),
                )
            }
        }
    }
}

private fun DocContext.dashboard(frame: ShellFrame) {
    val rooms = rooms().ifEmpty {
        listOf(LightsRoom(areaId = "", name = i18n.t("state.home"), entityIds = emptyList()))
    }

    val innerW = frame.contentW - ShellMetrics.PAD_DP * 2
    val innerH = frame.contentH - ShellMetrics.PAD_DP * 2
    val heroH = (innerH - ShellMetrics.GAP_DP) * ShellMetrics.HERO_SHARE
    val cardsH = innerH - ShellMetrics.GAP_DP - heroH
    val roomsW = innerW * ShellMetrics.ROOMS_SHARE
    val heroW = innerW - ShellMetrics.GAP_DP - roomsW
    val cardW = (innerW - ShellMetrics.GAP_DP * 2) / ShellMetrics.DASHBOARD_CARDS
    val roomIndex = int(Vars.SHELL_ROOM, 0)

    at(frame.contentX + ShellMetrics.PAD_DP, frame.contentY + ShellMetrics.PAD_DP) {
        rcScope.StateLayout(roomIndex, Modifier.size(units.px(innerW), units.px(innerH))) {
            val doc = this@dashboard

            rooms.forEachIndexed { selected, _ ->
                Box(Modifier.fillMaxSize()) {
                    doc.roomBody(
                        rooms = rooms,
                        selected = selected,
                        heroW = heroW,
                        heroH = heroH,
                        roomsW = roomsW,
                        cardsH = cardsH,
                        cardW = cardW,
                        innerW = innerW,
                    )
                }
            }
        }
    }
}

private fun DocContext.roomBody(
    rooms: List<LightsRoom>,
    selected: Int,
    heroW: Float,
    heroH: Float,
    roomsW: Float,
    cardsH: Float,
    cardW: Float,
    innerW: Float,
) {
    val room = rooms[selected]
    val light = roomLight(room) ?: first(Domain.LIGHT)

    rcScope.Column(Modifier.size(units.px(innerW), units.px(heroH + ShellMetrics.GAP_DP + cardsH))) {
        val doc = this@roomBody

        rcScope.Row(Modifier.size(doc.units.px(innerW), doc.units.px(heroH))) {
            doc.hero(room = room, wDp = heroW, hDp = heroH)

            Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

            doc.roomList(rooms = rooms, selected = selected, wDp = roomsW, hDp = heroH)
        }

        Spacer(Modifier.height(doc.units.px(ShellMetrics.GAP_DP)))

        rcScope.Row(Modifier.size(doc.units.px(innerW), doc.units.px(cardsH))) {
            doc.entityCard(
                wDp = cardW,
                hDp = cardsH,
                title = doc.i18n.t("ui.shell_vacuum"),
                entity = doc.first(Domain.VACUUM),
            )

            Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

            doc.entityCard(
                wDp = cardW,
                hDp = cardsH,
                title = doc.i18n.t("ui.shell_climate"),
                entity = doc.first(Domain.CLIMATE),
            )

            Spacer(Modifier.width(doc.units.px(ShellMetrics.GAP_DP)))

            doc.entityCard(wDp = cardW, hDp = cardsH, title = room.name, entity = light)
        }
    }
}
