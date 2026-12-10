package tech.shaffersoftworks.remotescreens.server.data.security

import java.io.File
import java.util.UUID

/**
 * This add-on's id, made once and kept with the layouts so a restart, an update or a restored backup keeps it.
 * Tablets remember it when they are paired and only this add-on can then unpair them; another Remote Screens
 * server on the network has its own id. It is not a secret.
 */
class ServerIdRepository(dataDir: File) {
    private val file = File(dataDir, "server_id")

    val serverId: String by lazy {
        file.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() } ?: createId()
    }

    private fun createId(): String {
        val id = UUID.randomUUID().toString()
        file.writeText(id)

        return id
    }
}
