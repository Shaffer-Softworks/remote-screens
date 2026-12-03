package tech.shaffersoftworks.remotescreens.server.data.ui

import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmUiStore
import tech.shaffersoftworks.remotescreens.server.feature.blinds.BlindsUiStore
import tech.shaffersoftworks.remotescreens.server.feature.cameras.CamerasUiStore
import tech.shaffersoftworks.remotescreens.server.feature.energydashboard.EnergyDashboardUiStore
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsUiStore
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicUiStore
import tech.shaffersoftworks.remotescreens.server.feature.security.SecurityUiStore
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumUiStore
import java.util.concurrent.ConcurrentHashMap

/**
 * One tablet's page choices on one screen: the blinds and lights room, the camera, the security section, the energy
 * period, the alarm zone, the vacuum and its rooms, the music browse type and rows, and the calendar's notice. Each
 * store is keyed by tile id (`e:<entity>` for a card).
 *
 * A tap changes only the tapping tablet's [PanelUi], and only that tablet is rebuilt, so tablets showing the same
 * screen never see each other's choices. Home Assistant's states, rooms, energy data and the calendar agenda are
 * not here: they stay shared in `RenderDataRepository`.
 */
class PanelUi {
    val alarm = AlarmUiStore()
    val blinds = BlindsUiStore()
    val cameras = CamerasUiStore()
    val energyDashboard = EnergyDashboardUiStore()
    val lights = LightsUiStore()
    val music = MusicUiStore()
    val security = SecurityUiStore()
    val vacuum = VacuumUiStore()

    /** The calendar page's short notice ("Event created"), by tile id, until it times out. */
    val calendarNotices: MutableMap<String, String> = ConcurrentHashMap()
}

/**
 * Every tablet's [PanelUi], by device id and screen id. Kept by device rather than by connection, so a tablet that
 * reconnects (Wi-Fi drop, app restart) finds its choices as it left them, as it did when they were shared. A
 * duplicated screen has its own id, so it starts from the defaults even though its tiles keep the original's ids.
 * Memory only: an add-on restart starts every tablet from the defaults.
 */
class PanelUiRegistry {
    private val byTablet = ConcurrentHashMap<Pair<String, String>, PanelUi>()

    /** [deviceId]'s choices on [screenId], made empty on first use. */
    fun forTablet(deviceId: String, screenId: String): PanelUi =
        byTablet.computeIfAbsent(deviceId to screenId) { PanelUi() }
}
