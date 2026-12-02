package tech.shaffersoftworks.remotescreens.server.render.overlay

/**
 * A native view the player draws over one box of a document, the box given [componentId] with
 * `Modifier.componentId`: a camera's live video, an interactive map, the music search field, the Energy dashboard or
 * the Assist page. A renderer registers one with `DocContext.addOverlay`; after the document is sent, the session
 * sends each overlay's own message (see `SessionDocument.sendLiveAttachments`).
 *
 * Each kind numbers its ids from its own `FIRST_COMPONENT_ID`, far above the ids the player gives components, so no
 * two targets share an id. None of these types imports `DocContext`.
 */
sealed interface LiveOverlay {
    /** The id of the box the player draws this over. */
    val componentId: Int
}
