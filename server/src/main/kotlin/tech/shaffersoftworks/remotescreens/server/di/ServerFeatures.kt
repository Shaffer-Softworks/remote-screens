package tech.shaffersoftworks.remotescreens.server.di

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.feature.alarm.AlarmActions
import tech.shaffersoftworks.remotescreens.server.feature.blinds.BlindsActions
import tech.shaffersoftworks.remotescreens.server.feature.calendar.CalendarActions
import tech.shaffersoftworks.remotescreens.server.feature.cameras.CamerasActions
import tech.shaffersoftworks.remotescreens.server.feature.energydashboard.EnergyDashboardActions
import tech.shaffersoftworks.remotescreens.server.feature.intercom.IntercomActions
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsActions
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicActions
import tech.shaffersoftworks.remotescreens.server.feature.security.SecurityActions
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumActions
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions

/**
 * The features that own their tap verbs, as [tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter]
 * gets them. A new feature slice adds its actions here.
 */
object ServerFeatures {
    /** Each feature's [FeatureActions], sharing [renderData]'s stores with the renderers. [i18n] words dialogs. */
    fun actions(
        homeAssistant: HomeAssistant,
        renderData: RenderDataRepository,
        i18n: () -> I18n,
    ): List<FeatureActions> = listOf(
        MusicActions(homeAssistant = homeAssistant, music = renderData.music),
        LightsActions(homeAssistant = homeAssistant, lights = renderData.lights),
        VacuumActions(homeAssistant = homeAssistant, vacuum = renderData.vacuum),
        AlarmActions(homeAssistant = homeAssistant, i18n = i18n, alarm = renderData.alarm),
        EnergyDashboardActions(energyDashboard = renderData.energyDashboard),
        CalendarActions(calendar = renderData.calendar),
        BlindsActions(blinds = renderData.blinds),
        CamerasActions(cameras = renderData.cameras),
        SecurityActions(security = renderData.security),
        IntercomActions,
    )
}
