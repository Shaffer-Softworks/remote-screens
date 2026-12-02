package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.player.PlayerAuth
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.intercomPageIndexes
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.shared.PlayerRecord
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ScreenSettings
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

/**
 * Welcome, theme, preview, and layout-change lifecycle for a [SessionHost].
 *
 * Neither the state-change nor the tap flow: this runs when a player connects or is paired, when its saved layout
 * or theme changes, and for an editor preview. It hands the screen to [SessionDocument] to build and publish.
 */
internal class SessionLifecycle(
    private val host: SessionHost,
    private val documents: SessionDocument,
) {
    private val context get() = host.context
    private val layoutRepository get() = context.layoutRepository
    private val shownDocuments get() = host.shownDocuments

    /** Greets the player: with its screen when it is paired and its token matches, else with a pairing code. */
    suspend fun greetPlayer() {
        val record = layoutRepository.layout.value.players.firstOrNull { it.deviceId == host.hello.deviceId }
        val isTrusted = PlayerAuth.isTrusted(host.hello.token, record?.tokenHash)

        if (record?.tokenHash != null && !isTrusted) {
            // Leave the stored screen and token alone; the hub refuses this Hello.
            return
        }

        layoutRepository.update { layout ->
            val updated = (record ?: PlayerRecord(host.hello.deviceId, host.hello.deviceName)).copy(
                widthDp = host.hello.widthDp,
                heightDp = host.hello.heightDp,
                appVersion = host.hello.appVersion,
                lastSeen = System.currentTimeMillis(),
                screenId = if (isTrusted) record?.screenId else null,
                tokenHash = if (isTrusted) record?.tokenHash else null,
            )

            layout.copy(
                players = layout.players.filterNot { it.deviceId == host.hello.deviceId } + updated,
            )
        }

        val screen = if (isTrusted) {
            layoutRepository.layout.value.screens.firstOrNull { it.id == record?.screenId }
        } else {
            null
        }

        if (screen == null) {
            host.screenId = null
            val code = host.pairingCode ?: host.newPairingCode()
            host.pairingCode = code
            shownDocuments.clear()

            host.send(
                ServerMessage.Welcome(
                    pairingCode = code,
                    serverVersion = context.serverVersion,
                    features = host.features,
                    timeZone = timeZoneId(),
                ),
            )

            return
        }

        host.pairingCode = null
        host.screenId = screen.id

        host.send(
            ServerMessage.Welcome(
                screenId = screen.id,
                screenName = screen.name,
                serverVersion = context.serverVersion,
                features = host.features,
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
        host.pairingCode = null

        host.screenId = layoutRepository.layout.value.players.firstOrNull {
            it.deviceId == host.hello.deviceId
        }?.screenId

        val screen = host.screen() ?: return greetPlayer()

        host.send(
            ServerMessage.Welcome(
                screenId = screen.id,
                screenName = screen.name,
                token = token,
                serverVersion = context.serverVersion,
                features = host.features,
                timeZone = timeZoneId(),
            ),
        )

        showScreen(screen = screen, offerUpdate = true)
    }

    /** The clock zone sent in Welcome, so the tablet shows the add-on's local time. */
    fun timeZoneId(): String = context.screenClock.zone().id

    /** Picks the screen's theme for now, day or dark; true when it is another than before. */
    fun applyTheme(settings: ScreenSettings): Boolean {
        val newThemeId = context.screenClock.themeIdFor(settings)
        val previousThemeId = host.themeId
        host.themeId = newThemeId
        host.palette = Themes.resolve(newThemeId, layoutRepository.layout.value.themes)

        return newThemeId != previousThemeId
    }

    /**
     * Applies [screen]'s theme, sends its settings and intercom config, and shows it as the main document.
     * When [offerUpdate] is true, also offers an APK update if a newer one is stored.
     */
    suspend fun showScreen(screen: Screen, offerUpdate: Boolean) {
        applyTheme(screen.settings)
        sendScreenSettings(screen)
        documents.showMain(screen)

        if (!offerUpdate) return

        context.playerApkRepository.current()
            ?.takeIf { it.versionCode > host.hello.appVersion }
            ?.let { apk -> host.send(
                ServerMessage.UpdateAvailable(
                    versionCode = apk.versionCode,
                    versionName = apk.versionName,
                    path = "/player/apk",
                ),
            ) }
    }

    /** Rebuilds every document when night switches the screen to or from its dark theme. */
    suspend fun applyNightTheme() {
        val screen = host.screen() ?: return

        if (applyTheme(screen.settings)) {
            for (shown in shownDocuments.values.toList()) {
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

        if (host.screenId != null && screen == null) {
            closeAll()

            return greetPlayer()
        }

        if (screen == null) return

        val main = shownDocuments[Slot.MAIN]
        applyTheme(screen.settings)
        sendScreenSettings(screen)

        if (main != null) {
            documents.rebuild(main)
        } else {
            documents.showMain(screen)
        }
    }

    /** Shows [screen] for five minutes, then returns to the tablet's own screen. */
    suspend fun showPreview(screen: Screen) {
        cancelPreview()
        host.previewScreen = screen
        showScreen(screen = screen, offerUpdate = false)

        host.previewJob = context.scope.launch {
            delay(PREVIEW_MS.milliseconds)
            host.previewScreen = null
            host.screen()?.let { showScreen(screen = it, offerUpdate = false) }
        }.also { host.jobs += it }
    }

    /** Stops the preview timer and clears the preview screen. */
    fun cancelPreview() {
        host.previewJob?.cancel()
        host.previewJob = null
        host.previewScreen = null
    }

    private suspend fun sendScreenSettings(screen: Screen) {
        host.send(ServerMessage.Settings(
            settings = screen.settings.forPlayer(),
            sentry = layoutRepository.layout.value.preferences.sentry,
        ))

        host.send(intercomConfig(screen))
    }

    private fun intercomConfig(screen: Screen): ServerMessage.IntercomConfig {
        val name = layoutRepository.layout.value.players
            .firstOrNull { it.deviceId == host.hello.deviceId }
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?: NOT_SET

        val pageIndexes = screen.intercomPageIndexes()

        return ServerMessage.IntercomConfig(
            enabled = host.capabilities.intercom && pageIndexes.isNotEmpty(),
            displayName = name,
            pageIndexes = pageIndexes,
        )
    }

    /** Closes the overlay and alert slots and clears the current alert. */
    suspend fun closeAll() {
        for (slot in listOf(Slot.OVERLAY, Slot.ALERT)) {
            if (shownDocuments.remove(slot) != null) {
                host.send(ServerMessage.Close(slot))
            }
        }

        host.currentAlert = null
    }

    companion object {
        const val PREVIEW_MS = 5 * 60_000L
        const val NOT_SET = "Not Set"
    }
}
