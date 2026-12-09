package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUi
import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmNotice
import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmUiState
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.VarValue

/**
 * The values a document is painted with, read when it is built or its vars are sent. The session owns them (its
 * pending taps, the tablet's battery and page, the intercom report); this only reads them.
 */
internal class LiveValues(
    private val states: () -> Map<String, EntityState>,
    private val predict: (ActionRef, EntityState) -> EntityState?,
    private val connection: () -> VarValue,
    private val deviceStatus: () -> List<VarValue>,
    private val intercom: () -> IntercomView,
    private val currentPage: () -> Int,
    /** The alarm dialogs open on this tablet, by tile id (`TapMemory.alarmNotices`). */
    private val alarmNotices: () -> Map<String, AlarmNotice> = { emptyMap() },
    /** This tablet's page choices on a screen, by screen id (`TapMemory.panels`). */
    private val panelsFor: (screenId: String?) -> PanelUi = { PanelUi() },
    /** The top bar bell's values (`SessionShade.barVars`). */
    private val notifications: () -> List<VarValue> = { emptyList() },
) {
    /** This tablet's page choices on [screenId], which its documents are built from. */
    fun panels(screenId: String?): PanelUi = panelsFor(screenId)

    /** The intercom stations and call state the tablet last reported. */
    val intercomView: IntercomView get() = intercom()

    /** The page the tablet last reported, baked into rebuilt main documents so they do not flash home. */
    val page: Int get() = currentPage()

    /**
     * States the tablet should paint. Pending setpoint and fan overlays stand in for Home Assistant attributes that
     * have not caught up, so a new card or a full var send cannot flash the pre-tap value.
     */
    fun displayStates(): Map<String, EntityState> = states()

    /** The state Home Assistant is expected to report after [ref], or null when that next state cannot be told. */
    fun predictState(ref: ActionRef, entity: EntityState): EntityState? = predict(ref, entity)

    /** 1 when Home Assistant is connected, otherwise 0, for the connection indicator. */
    fun connectionVar(): VarValue = connection()

    /** Tablet battery and Wi-Fi for the top bar. */
    fun deviceStatusVars(): List<VarValue> = deviceStatus()

    /** [data], the screen's shared render data, with this tablet's own alarm dialogs added to `alarmUi`. */
    fun forThisTablet(data: RenderData): RenderData {
        val notices = alarmNotices()

        if (notices.isEmpty()) return data

        val alarmUi = data.alarmUi + notices.mapValues { (tileId, notice) ->
            (data.alarmUi[tileId] ?: AlarmUiState()).copy(notice = notice)
        }

        return data.copy(alarmUi = alarmUi)
    }

    /** The top bar bell: whether it shows, the unread count and the red bell. */
    fun notificationVars(): List<VarValue> = notifications()
}
