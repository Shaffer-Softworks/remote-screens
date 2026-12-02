package tech.shaffersoftworks.remotescreens.server.service

import tech.shaffersoftworks.remotescreens.shared.GridSize
import kotlinx.serialization.Serializable

/**
 * The editor's request for a new screen: its [name], and optionally a [grid] and the design size in dp. Missing
 * values take the defaults in `ScreenService.createScreen`.
 */
@Serializable
data class CreateScreenRequest(
    val name: String,
    val grid: GridSize? = null,
    val widthDp: Int? = null,
    val heightDp: Int? = null,
)
