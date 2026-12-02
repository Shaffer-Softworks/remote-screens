package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.Screen
import kotlinx.coroutines.Job

/** What one tablet shows, read-only: the session and its helpers read it, [SessionLifecycle] changes it. */
internal interface ShownScreen {
    /** The screen this tablet is paired with, or null while it shows a pairing code. */
    val screenId: String?

    /** The pairing code on screen, or null once paired. */
    val pairingCode: String?

    /** The colours of the theme the screen wears now. */
    val palette: Palette

    /** The screen this tablet is showing: an editor preview while one runs, else its own screen. */
    fun screen(): Screen?
}

/**
 * One tablet's screen state: paired or pairing, an editor preview, and the theme it wears. Only
 * [SessionLifecycle] calls the functions that change it.
 */
internal class SessionScreen(
    private val layout: () -> LayoutData,
    /** A pairing code no other connected tablet shows. */
    private val newPairingCode: () -> String,
) : ShownScreen {
    override var screenId: String? = null
        private set
    override var pairingCode: String? = null
        private set
    override var palette: Palette = Themes.RPI
        private set
    private var themeId = Themes.DEFAULT
    private var previewScreen: Screen? = null
    private var previewTimer: Job? = null

    override fun screen(): Screen? = previewScreen ?: layout().screens.firstOrNull { it.id == screenId }

    /** Unpaired: no screen, and a pairing code on show, the one already shown if any. Returns that code. */
    fun showPairingCode(): String {
        val code = pairingCode ?: newPairingCode()
        screenId = null
        pairingCode = code

        return code
    }

    /** Paired with [id] (null when that screen is gone); the pairing code goes. */
    fun pair(id: String?) {
        pairingCode = null
        screenId = id
    }

    /** Wears [id] from now on. True when it is another theme than before. */
    fun wearTheme(id: String): Boolean {
        val previous = themeId
        themeId = id
        palette = Themes.resolve(id, layout().themes)

        return id != previous
    }

    /** Shows [screen] in place of the tablet's own until [endPreview] or [cancelPreview]. */
    fun startPreview(screen: Screen) {
        previewScreen = screen
    }

    /** The job that ends the preview; [cancelPreview] cancels it. There is only ever one. */
    fun setPreviewTimer(timer: Job) {
        previewTimer = timer
    }

    /** The preview timer ran out: the tablet's own screen again. */
    fun endPreview() {
        previewScreen = null
    }

    /** Stops the preview timer and drops the preview. */
    fun cancelPreview() {
        previewTimer?.cancel()
        previewTimer = null
        previewScreen = null
    }
}
