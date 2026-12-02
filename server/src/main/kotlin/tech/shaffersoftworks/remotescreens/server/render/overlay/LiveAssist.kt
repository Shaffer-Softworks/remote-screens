package tech.shaffersoftworks.remotescreens.server.render.overlay

/** Assist page registered while a document is drawn. The conversation itself is native. */
data class LiveAssist(
    val tileId: String,
    val page: Int,
    override val componentId: Int,
) : LiveOverlay {
    companion object {
        const val FIRST_COMPONENT_ID = 0x62_0000
    }
}
