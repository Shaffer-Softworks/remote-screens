package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.intercomPageIndexes
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ScreenSettings
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlin.time.Duration.Companion.milliseconds

/**
 * Welcome, theme, preview, and layout-change lifecycle for one tablet.
 *
 * Neither the state-change nor the tap flow: this runs when a player connects or is paired, when its saved layout
 * or theme changes, and for an editor preview. It hands the screen to [SessionDocument] to build and publish.
 */
internal class SessionLifecycle(
    private val link: TabletLink,
    private val screenState: SessionScreen,
    private val slots: SlotDocuments,
    private val alerts: AlertState,
    private val documents: SessionDocument,
    private val services: LifecycleServices,
) {
    private val layoutRepository get() = services.layoutRepository

    /** The settings this tablet has now, or null before it got any. */
    private var sentSettings: ScreenSettings? = null

    /**
     * Greets the player: with its screen when it is paired and its token matches, else with a pairing code. Going
     * back to pairing closes the card and the alert and drops an editor preview first.
     */
    suspend fun greetPlayer() {
        // A token that does not match leaves the stored screen and token alone; the hub refuses this Hello.
        val record = services.playerRegistry.recordHello(link.hello) ?: return
        val screens = layoutRepository.layout.value.screens
        val screen = record.screenId?.let { screenId -> screens.firstOrNull { it.id == screenId } }

        if (screen == null) {
            cancelPreview()
            closeAll()
            val code = screenState.showPairingCode()
            slots.clear()

            link.send(
                ServerMessage.Welcome(
                    pairingCode = code,
                    serverVersion = services.serverVersion,
                    serverId = services.serverId,
                    features = FEATURES,
                    timeZone = timeZoneId(),
                ),
            )

            return
        }

        screenState.pair(screen.id)

        link.send(
            ServerMessage.Welcome(
                screenId = screen.id,
                screenName = screen.name,
                serverVersion = services.serverVersion,
                serverId = services.serverId,
                features = FEATURES,
                timeZone = timeZoneId(),
            ),
        )

        showScreen(screen = screen, offerUpdate = true)
    }

    /**
     * Sends a Welcome for the screen just assigned to this tablet, including [token] when a new one
     * was issued. Returns to pairing when that screen is gone.
     */
    suspend fun completePairing(token: String?) {
        screenState.pair(services.playerRegistry.player(link.hello.deviceId)?.screenId)

        val screen = screenState.screen() ?: return greetPlayer()

        link.send(
            ServerMessage.Welcome(
                screenId = screen.id,
                screenName = screen.name,
                token = token,
                serverVersion = services.serverVersion,
                serverId = services.serverId,
                features = FEATURES,
                timeZone = timeZoneId(),
            ),
        )

        showScreen(screen = screen, offerUpdate = true)
    }

    /** The clock zone sent in Welcome, so the tablet shows the add-on's local time. */
    fun timeZoneId(): String = services.screenClock.zone().id

    /** Picks the screen's theme for now, day or dark; true when it is another than before. */
    fun applyTheme(settings: ScreenSettings): Boolean = screenState.wearTheme(services.screenClock.themeIdFor(settings))

    /**
     * Applies [screen]'s theme, sends its settings and intercom config, and shows it as the main document.
     * When [offerUpdate] is true, also offers an APK update if a newer one is stored.
     */
    suspend fun showScreen(screen: Screen, offerUpdate: Boolean) {
        applyTheme(screen.settings)
        sendScreenSettings(screen)
        documents.showMain(screen)

        if (!offerUpdate) return

        services.playerApkRepository.current()
            ?.takeIf { it.versionCode > link.hello.appVersion }
            ?.let { apk -> link.send(
                ServerMessage.UpdateAvailable(
                    versionCode = apk.versionCode,
                    versionName = apk.versionName,
                    path = "/player/apk",
                ),
            ) }
    }

    /**
     * When night begins or ends: sends a panel its other brightness, and rebuilds every document when the screen
     * switches to or from its dark theme.
     */
    suspend fun applyNightSchedule() {
        val screen = screenState.screen() ?: return

        if (link.capabilities.panel && settingsFor(screen) != sentSettings) sendSettings(screen)

        if (applyTheme(screen.settings)) {
            for (shown in slots.all()) {
                documents.rebuild(shown)
            }
        }
    }

    /**
     * Drops a preview. A removed screen returns the tablet to pairing. Otherwise the main document
     * is rebuilt, or shown for the first time.
     */
    suspend fun layoutChanged(screen: Screen?) {
        cancelPreview()

        if (screenState.screenId != null && screen == null) {
            closeAll()

            return greetPlayer()
        }

        if (screen == null) return

        val main = slots[Slot.MAIN]
        applyTheme(screen.settings)
        sendScreenSettings(screen)

        if (main != null) {
            documents.rebuild(main)
        } else {
            documents.showMain(screen)
        }
    }

    /**
     * Shows [screen] for five minutes, then returns to the tablet's own screen. [SessionScreen] holds the one
     * timer; a new preview or the end of the session cancels it.
     */
    suspend fun showPreview(screen: Screen) {
        cancelPreview()
        screenState.startPreview(screen)
        showScreen(screen = screen, offerUpdate = false)

        val timer = services.scope.launch {
            delay(PREVIEW_MS.milliseconds)
            screenState.endPreview()
            screenState.screen()?.let { showScreen(screen = it, offerUpdate = false) }
        }

        screenState.setPreviewTimer(timer)
    }

    /** Stops the preview timer and clears the preview screen. */
    fun cancelPreview() = screenState.cancelPreview()

    /**
     * Sends the tablet its own screen again from scratch: drops an editor preview, then sends the theme, settings,
     * and the main document with its pictures, even when the same bytes are showing. The card, alert and banner
     * stay. Does nothing while the tablet has no screen.
     */
    suspend fun reload() {
        cancelPreview()
        val screen = screenState.screen() ?: return

        applyTheme(screen.settings)
        sendScreenSettings(screen)
        documents.showMain(screen = screen, force = true)
    }

    private suspend fun sendScreenSettings(screen: Screen) {
        sendSettings(screen)
        link.send(intercomConfig(screen))
    }

    private suspend fun sendSettings(screen: Screen) {
        val settings = settingsFor(screen)
        sentSettings = settings

        link.send(ServerMessage.Settings(
            settings = settings,
            sentry = layoutRepository.layout.value.preferences.sentry,
        ))
    }

    private fun settingsFor(screen: Screen): ScreenSettings {
        val settings = screen.settings.forPlayer()

        return if (link.capabilities.panel) services.screenClock.panelSettingsFor(settings) else settings
    }

    private fun intercomConfig(screen: Screen): ServerMessage.IntercomConfig {
        val name = services.playerRegistry.player(link.hello.deviceId)
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?: NOT_SET

        val pageIndexes = screen.intercomPageIndexes()

        return ServerMessage.IntercomConfig(
            enabled = link.capabilities.intercom && pageIndexes.isNotEmpty(),
            displayName = name,
            pageIndexes = pageIndexes,
            port = services.intercomPort,
        )
    }

    /** Closes the overlay and alert slots and clears the current alert. */
    suspend fun closeAll() {
        for (slot in listOf(Slot.OVERLAY, Slot.ALERT)) {
            if (slots.remove(slot) != null) {
                link.send(ServerMessage.Close(slot))
            }
        }

        alerts.closeAlert()
    }

    companion object {
        /** What the add-on offers, sent in every Welcome. What the tablet can do is [TabletLink.capabilities]. */
        val FEATURES = listOf(
            "predictions",
            "bitmaps",
            "alerts",
            "cards",
            "settings",
            Protocol.CAPABILITY_VIDEO,
            Protocol.CAPABILITY_MAP,
            Protocol.CAPABILITY_MUSIC_SEARCH,
            Protocol.CAPABILITY_CALENDAR_DIALOGS,
            Protocol.CAPABILITY_ENERGY_DASHBOARD,
            Protocol.CAPABILITY_ASSIST,
            Protocol.CAPABILITY_TELEMETRY,
            Protocol.CAPABILITY_APP_LOG,
            Protocol.CAPABILITY_INTERCOM,
            Protocol.CAPABILITY_NOTIFICATIONS,
            Protocol.CAPABILITY_SCREENSAVER,
        )
        const val PREVIEW_MS = 5 * 60_000L
        const val NOT_SET = "Not Set"
    }
}
