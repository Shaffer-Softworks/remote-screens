package tech.shaffersoftworks.remotescreens.server.feature.security

import tech.shaffersoftworks.remotescreens.server.data.ui.TileUiStore

/** Left-column section of the security page. */
enum class SecuritySection(val key: String) {
    OVERVIEW("overview"),
    LOCKS("locks"),
    OPENINGS("openings"),
    ;

    companion object {
        /** The section whose tap key is [key], or null. */
        fun of(key: String?): SecuritySection? = entries.firstOrNull { it.key == key }
    }
}

/** What a full security page shows besides Home Assistant's states: the chosen section. */
data class SecurityUiState(
    val selectedSection: SecuritySection = SecuritySection.OVERVIEW,
)

/**
 * Security page UI state keyed by tile id: the chosen section. Shared by every tablet showing the screen, in memory
 * only (see [TileUiStore]).
 */
class SecurityUiStore : TileUiStore<SecurityUiState>(SecurityUiState()) {
    /** Shows [section] in the page's right column. */
    fun selectSection(tileId: String, section: SecuritySection) {
        update(tileId) { it.copy(selectedSection = section) }
    }
}
