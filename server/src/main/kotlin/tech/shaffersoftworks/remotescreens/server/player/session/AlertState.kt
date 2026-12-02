package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.render.Alert
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/**
 * What one tablet is alerting about: the [alert] open in the alert slot, and the notification banner it shows
 * now. A tap on the alert or on a banner button acts on what is held here; once closed or replaced, an old tap
 * does nothing.
 *
 * [SessionDocument] opens alerts and [SessionBanner] shows banners; closing goes through [closeAlert] and
 * [clearBanner]. The banner is changed only under [SessionBanner]'s lock.
 */
internal class AlertState(private val nanoTime: () -> Long = System::nanoTime) {
    /** The alert open in the alert slot, or null. */
    var alert: Alert? = null
        private set

    private var bannerId: String? = null
    private var bannerAlert: Alert? = null
    private var bannerExpiresAtNanos = 0L

    /** Opens [opened] in the alert slot, replacing any other. */
    fun openAlert(opened: Alert) {
        alert = opened
    }

    /** Closes the alert; returns the one that was open. */
    fun closeAlert(): Alert? = alert.also { alert = null }

    /** Shows [shown] as the banner for [durationSeconds]; returns the new banner's id. */
    fun showBanner(shown: Alert, durationSeconds: Int): String {
        val id = UUID.randomUUID().toString()
        bannerId = id
        bannerAlert = shown
        bannerExpiresAtNanos = nanoTime() + durationSeconds.seconds.inWholeNanoseconds

        return id
    }

    /** The banner with [id] while it is still the one shown and has not timed out, else null. */
    fun banner(id: String): Alert? = bannerAlert?.takeIf { bannerId == id && nanoTime() < bannerExpiresAtNanos }

    /** Forgets the banner: a later tap on it does nothing. */
    fun clearBanner() {
        bannerId = null
        bannerAlert = null
    }
}
