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

    /** The notification log entry of [alert], or null for one that is not logged. */
    var alertLogId: String? = null
        private set

    private var bannerId: String? = null
    private var bannerAlert: Alert? = null
    private var bannerExpiresAtNanos = 0L

    /** The notification log entry of the banner shown now, or null. */
    var bannerLogId: String? = null
        private set

    /** Opens [opened] in the alert slot, replacing any other. [logId] is its notification log entry. */
    fun openAlert(opened: Alert, logId: String? = null) {
        alert = opened
        alertLogId = logId
    }

    /** Closes the alert; returns the one that was open. */
    fun closeAlert(): Alert? = alert.also {
        alert = null
        alertLogId = null
    }

    /** Shows [shown] as the banner for [durationSeconds]; returns the new banner's id. */
    fun showBanner(shown: Alert, durationSeconds: Int, logId: String? = null): String {
        val id = UUID.randomUUID().toString()
        bannerId = id
        bannerAlert = shown
        bannerLogId = logId
        bannerExpiresAtNanos = nanoTime() + durationSeconds.seconds.inWholeNanoseconds

        return id
    }

    /** The banner with [id] while it is still the one shown and has not timed out, else null. */
    fun banner(id: String): Alert? = bannerAlert?.takeIf { bannerId == id && nanoTime() < bannerExpiresAtNanos }

    /** Forgets the banner: a later tap on it does nothing. */
    fun clearBanner() {
        bannerId = null
        bannerAlert = null
        bannerLogId = null
    }
}
