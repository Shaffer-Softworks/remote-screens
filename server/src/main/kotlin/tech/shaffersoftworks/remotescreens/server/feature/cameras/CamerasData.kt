package tech.shaffersoftworks.remotescreens.server.feature.cameras

/**
 * The cameras feature's data: each cameras page's [ui] state (the camera chosen in its list). `RenderDataRepository`
 * copies it into `RenderData.camerasUi`; [CamerasActions] changes it.
 *
 * One instance serves the whole add-on, so every tablet shares it (see [CamerasUiStore]).
 */
class CamerasData(
    val ui: CamerasUiStore = CamerasUiStore(),
)
