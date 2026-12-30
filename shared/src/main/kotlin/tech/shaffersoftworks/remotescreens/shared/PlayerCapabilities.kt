package tech.shaffersoftworks.remotescreens.shared

/**
 * What a player can do, read once from [PlayerMessage.Hello.capabilities]. Each field is one capability string. A
 * player that does not send a string is an older APK (or a different client) without that feature: the field is false
 * and the add-on falls back as described on the field. Unknown strings are ignored.
 *
 * The other direction, what the add-on offers, is [ServerMessage.Welcome.features]: telemetry and the app log are
 * switched on there, not here.
 *
 * A new capability is one constant in [Protocol], one field here, its use, and the player's hello list. The
 * player's `PlayerCapabilitiesHelloTest` fails when the hello sends a string this class does not read.
 */
data class PlayerCapabilities(
    /** [Protocol.CAPABILITY_DEFLATE], since Oct 2026: documents deflated after their header. Without it, plain. */
    val deflate: Boolean = false,

    /** [Protocol.CAPABILITY_VIDEO], since Oct 2026: live camera video. Without it, no stream; the still stays. */
    val video: Boolean = false,

    /** [Protocol.CAPABILITY_MAP], since Oct 2026: the interactive map over a map card. Without it, a still map. */
    val map: Boolean = false,

    /** [Protocol.CAPABILITY_MUSIC_SEARCH], since Oct 2026: the native music search field. Without it, none. */
    val musicSearch: Boolean = false,

    /**
     * [Protocol.CAPABILITY_CALENDAR_DIALOGS], since Oct 2026: native create and delete dialogs. Without it, the
     * calendar page has no add key and no hold-to-delete.
     */
    val calendarDialogs: Boolean = false,

    /**
     * [Protocol.CAPABILITY_ENERGY_DASHBOARD], since Nov 2026: the native Energy dashboard. Without it, the page shows
     * an update prompt.
     */
    val energyDashboard: Boolean = false,

    /** [Protocol.CAPABILITY_ASSIST], since Nov 2026: the native Assist page. Without it, an update prompt. */
    val assist: Boolean = false,

    /**
     * [Protocol.CAPABILITY_INTERCOM], since Oct 2026: intercom calls. Without it, the page asks for an update, its
     * keys do nothing, and intercom is off in the tablet's config.
     */
    val intercom: Boolean = false,

    /**
     * [Protocol.CAPABILITY_NOTIFICATIONS], since Oct 2026: banners and notification clears. Without it, only an
     * alert that wakes the screen is delivered; anything else is reported `unsupported`. A [panel] without it, whose
     * program is older, can't show an alert either: see [showsAlerts].
     */
    val notifications: Boolean = false,

    /** [Protocol.CAPABILITY_SCREENSAVER], since Nov 2026: the photo screensaver. Without it, no photos are sent. */
    val screensaver: Boolean = false,

    /** [Protocol.CAPABILITY_SENTRY_TEST], since Nov 2026: the editor's crash-report test. Without it, `unsupported`. */
    val sentryTest: Boolean = false,

    /**
     * [Protocol.CAPABILITY_MEDIA_PLAYER], since Dec 2026: plays Home Assistant media and announcements. Without it,
     * the tablet has no media player entity.
     */
    val mediaPlayer: Boolean = false,

    /** [Protocol.CAPABILITY_RESTART], since Dec 2026: restarts its app on request. Without it, no restart button. */
    val restart: Boolean = false,

    /**
     * [Protocol.CAPABILITY_NOTIFICATION_SHADE], since Dec 2026: the notification pull tab. Without it, no tab and no
     * shade; notifications are still logged for the editor.
     */
    val notificationShade: Boolean = false,

    val notificationBar: Boolean = false,

    /**
     * [Protocol.CAPABILITY_TEXT_INPUT_CLIP_PATH], since Dec 2026: Remote Compose text fields and path clips. Without
     * it, text helpers stay read-only with their Clear key, the to-do card has no Add item field, and a squircle or
     * hexagon photo falls back to rounded corners.
     */
    val textInputClipPath: Boolean = false,

    /**
     * [Protocol.CAPABILITY_PANEL], since Dec 2026: a small panel that draws only part of Remote Compose, and gets a
     * screen cut down to that. Without it, the whole screen. The tablet app leaves it out.
     */
    val panel: Boolean = false,

    /**
     * [Protocol.CAPABILITY_PANEL_SCROLL], since Dec 2026: a small panel whose free-form rows and columns scroll.
     * Without it, a panel gets them without scrolling.
     */
    val panelScroll: Boolean = false,

    /**
     * [Protocol.CAPABILITY_PANEL_CARDS], since Dec 2026: a small panel that shows a card over its page. Without it,
     * nothing on a panel opens a card.
     */
    val panelCards: Boolean = false,

    /**
     * [Protocol.CAPABILITY_PANEL_PICTURES], since Dec 2026: a small panel that draws the picture of a card. Without
     * it, a media card has no album art. A page has no pictures either way.
     */
    val panelPictures: Boolean = false,

    /**
     * [Protocol.CAPABILITY_PANEL_SIGNAL], since Dec 2026: a small panel that reports its Wi-Fi signal. Without it, its
     * top bar has no Wi-Fi icon.
     */
    val panelSignal: Boolean = false,
) {
    /** Whether the player opens an alert. Every tablet does, since the first version. */
    val showsAlerts: Boolean get() = notifications || !panel

    companion object {
        /** A player that sent no capabilities. */
        val NONE = PlayerCapabilities()

        /** The capabilities in [capabilities], a hello's list. Unknown strings are ignored. */
        fun from(capabilities: Collection<String>): PlayerCapabilities = PlayerCapabilities(
            deflate = Protocol.CAPABILITY_DEFLATE in capabilities,
            video = Protocol.CAPABILITY_VIDEO in capabilities,
            map = Protocol.CAPABILITY_MAP in capabilities,
            musicSearch = Protocol.CAPABILITY_MUSIC_SEARCH in capabilities,
            calendarDialogs = Protocol.CAPABILITY_CALENDAR_DIALOGS in capabilities,
            energyDashboard = Protocol.CAPABILITY_ENERGY_DASHBOARD in capabilities,
            assist = Protocol.CAPABILITY_ASSIST in capabilities,
            intercom = Protocol.CAPABILITY_INTERCOM in capabilities,
            notifications = Protocol.CAPABILITY_NOTIFICATIONS in capabilities,
            screensaver = Protocol.CAPABILITY_SCREENSAVER in capabilities,
            sentryTest = Protocol.CAPABILITY_SENTRY_TEST in capabilities,
            mediaPlayer = Protocol.CAPABILITY_MEDIA_PLAYER in capabilities,
            restart = Protocol.CAPABILITY_RESTART in capabilities,
            notificationShade = Protocol.CAPABILITY_NOTIFICATION_SHADE in capabilities,
            notificationBar = Protocol.CAPABILITY_NOTIFICATION_BAR in capabilities,
            textInputClipPath = Protocol.CAPABILITY_TEXT_INPUT_CLIP_PATH in capabilities,
            panel = Protocol.CAPABILITY_PANEL in capabilities,
            panelScroll = Protocol.CAPABILITY_PANEL_SCROLL in capabilities,
            panelCards = Protocol.CAPABILITY_PANEL_CARDS in capabilities,
            panelPictures = Protocol.CAPABILITY_PANEL_PICTURES in capabilities,
            panelSignal = Protocol.CAPABILITY_PANEL_SIGNAL in capabilities,
        )
    }
}
