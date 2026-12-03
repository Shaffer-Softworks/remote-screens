package tech.shaffersoftworks.remotescreens.server.di

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.feature.lights.LightsActions
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicActions
import tech.shaffersoftworks.remotescreens.server.feature.vacuum.VacuumActions
import tech.shaffersoftworks.remotescreens.server.player.action.FeatureActions

/**
 * The features that own their tap verbs, as [tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter]
 * gets them. A new feature slice adds its actions here.
 */
object ServerFeatures {
    /** Each feature's [FeatureActions], sharing [renderData]'s stores with the renderers. */
    fun actions(homeAssistant: HomeAssistant, renderData: RenderDataRepository): List<FeatureActions> = listOf(
        MusicActions(homeAssistant = homeAssistant, music = renderData.music),
        LightsActions(homeAssistant = homeAssistant, lights = renderData.lights),
        VacuumActions(homeAssistant = homeAssistant, vacuum = renderData.vacuum),
    )
}
