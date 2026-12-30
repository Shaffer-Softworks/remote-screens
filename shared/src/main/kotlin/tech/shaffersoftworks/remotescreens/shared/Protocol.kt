package tech.shaffersoftworks.remotescreens.shared

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The messages between the add-on and a player over the `/player` WebSocket, one JSON object per text frame.
 *
 * Version 1. A new message or field is negotiated through [Hello.capabilities] and [Welcome.features]; an
 * existing one never changes meaning. Unknown messages are ignored on both sides.
 */
object Protocol {
    const val VERSION = 1
    const val PORT = 8100
    const val INGRESS_PORT = 8099

    /** Intercom signaling for this add-on. The WebRTC signaling server app is a separate system and keeps 8765. */
    const val INTERCOM_PORT = 8766
    const val MDNS_TYPE = "_remotescreens._tcp.local."

    /** A player that reads documents deflated after their header. Others are sent them as they are. */
    const val CAPABILITY_DEFLATE = "deflate"

    /** A player that can play [ServerMessage.Video]. Only it is sent one, so no camera streams for one that can't. */
    const val CAPABILITY_VIDEO = "video"

    /** A player that can show an interactive [ServerMessage.LiveMap] over a map card. Others get a still bitmap. */
    const val CAPABILITY_MAP = "map"

    /** A player that can show a native Music Assistant search overlay ([ServerMessage.LiveSearch]). */
    const val CAPABILITY_MUSIC_SEARCH = "music_search"

    /** A player that can show the native calendar create and delete dialogs ([ServerMessage.CalendarDialog]). */
    const val CAPABILITY_CALENDAR_DIALOGS = "calendar_dialogs"

    /** A player that can show the native Energy dashboard ([ServerMessage.EnergyDashboard]). */
    const val CAPABILITY_ENERGY_DASHBOARD = "energy_dashboard"

    /** A player that reports its sensors and diagnostics ([PlayerMessage.Telemetry]) once the add-on accepts them. */
    const val CAPABILITY_TELEMETRY = "telemetry"

    /** A player that can place and answer an intercom call ([ServerMessage.IntercomCommand]). */
    const val CAPABILITY_INTERCOM = "intercom"

    /** A player that listens for a wake word and speaks Home Assistant Assist replies. */
    const val CAPABILITY_ASSIST = "assist"

    /** Player WebSocket path for one Assist turn. Audio is binary PCM; control messages are JSON text. */
    const val ASSIST_PATH = "/assist"

    const val CAPABILITY_NOTIFICATIONS = "notifications"
    const val CAPABILITY_SENTRY_TEST = "sentry_test"

    /** An add-on that writes [PlayerMessage.AppLog] batches to its log and answers with [ServerMessage.AppLogAck]. */
    const val CAPABILITY_APP_LOG = "app_log"

    /** A player that draws the photo screensaver ([ServerMessage.ScreensaverPhoto]). */
    const val CAPABILITY_SCREENSAVER = "screensaver"

    /**
     * A player that plays audio for Home Assistant ([ServerMessage.Media]) and reports it
     * ([PlayerMessage.MediaStatus]), so the integration gives it a media player entity.
     */
    const val CAPABILITY_MEDIA_PLAYER = "media_player"

    /** A player that restarts its own app on [ServerMessage.Restart], so the integration gives it a restart button. */
    const val CAPABILITY_RESTART = "restart"

    /**
     * A player that draws the notification pull tab ([ServerMessage.NotificationTab]) and asks for the shade with
     * [PlayerMessage.NotificationShade]. The shade itself is an add-on document in [Slot.OVERLAY].
     */
    const val CAPABILITY_NOTIFICATION_SHADE = "notification_shade"

    /** A player that hides its pull tab when the top bar shows the notification bell. */
    const val CAPABILITY_NOTIFICATION_BAR = "notification_bar"

    /**
     * A player on Remote Compose alpha25 or later that reads its text input layouts (`LAYOUT_TEXT_INPUT`) and path
     * clips (`MODIFIER_CLIP_PATH`), and sends [PlayerMessage.TextInput] when an editor closes. Older players crash
     * on either operation, so the add-on writes neither for them.
     */
    const val CAPABILITY_TEXT_INPUT_CLIP_PATH = "text_input_clip_path"

    /**
     * A small panel, such as the ESP32 player, that draws only part of Remote Compose. The add-on sends it a screen
     * cut down to what it can draw. The tablet app never sends this.
     */
    const val CAPABILITY_PANEL = "panel"

    /**
     * Sent beside [CAPABILITY_PANEL] by a panel whose rows and columns scroll. Its board tells where a finger moves.
     */
    const val CAPABILITY_PANEL_SCROLL = "panelScroll"

    /** Sent beside [CAPABILITY_PANEL] by a panel that shows an entity's card over its page. */
    const val CAPABILITY_PANEL_CARDS = "panelCards"

    /** Sent beside [CAPABILITY_PANEL_CARDS] by a panel that draws the picture of a card. It reads JPEG only. */
    const val CAPABILITY_PANEL_PICTURES = "panelPictures"

    /**
     * Sent beside [CAPABILITY_PANEL] by a panel that reports its Wi-Fi signal in [PlayerMessage.DeviceState.wifi]. Its
     * board tells how strong the signal is.
     */
    const val CAPABILITY_PANEL_SIGNAL = "panelSignal"

    /** The most entries in one [PlayerMessage.AppLog]; the add-on rejects a larger batch. */
    const val MAX_APP_LOG_BATCH = 20

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
        classDiscriminator = "type"
        explicitNulls = false
    }

    fun encode(message: ServerMessage): String = json.encodeToString(
        ServerMessage.serializer(),
        message,
    )
    fun encode(message: PlayerMessage): String = json.encodeToString(
        PlayerMessage.serializer(),
        message,
    )
    fun decodeServer(text: String): ServerMessage? =
        runCatching { json.decodeFromString(ServerMessage.serializer(), text) }.getOrNull()

    fun decodePlayer(text: String): PlayerMessage? =
        runCatching { json.decodeFromString(PlayerMessage.serializer(), text) }.getOrNull()
}

/** Which document a message is about. The main document holds the pages; the overlay holds a card or an alert. */
@Serializable
enum class Slot {
    @SerialName("main") MAIN,
    @SerialName("overlay") OVERLAY,
    @SerialName("alert") ALERT,
}

@Serializable
enum class VarType {
    @SerialName("s") STRING,
    @SerialName("i") INT,
    @SerialName("f") FLOAT,
    @SerialName("c") COLOR,
}

@Serializable
enum class AppLogLevel {
    @SerialName("warning") WARNING,
    @SerialName("error") ERROR,
}

/** One tablet warning or error. [eventId] is stable across retries, so the add-on writes it once. */
@Serializable
data class AppLogEntry(
    val eventId: String,
    val timestampMs: Long,
    val level: AppLogLevel,
    val tag: String,
    val message: String,
)

/** A named remote variable. The document declares it as `USER:<name>`; the player sets it by [name]. */
@Serializable
data class VarValue(val name: String, val type: VarType, val value: String) {
    companion object {
        private const val HEX_RADIX = 16
        private const val ARGB_HEX_DIGITS = 8

        fun string(name: String, value: String) = VarValue(name = name, type = VarType.STRING, value = value)
        fun int(name: String, value: Int) = VarValue(name = name, type = VarType.INT, value = value.toString())
        fun float(name: String, value: Float) = VarValue(name = name, type = VarType.FLOAT, value = value.toString())
        fun color(name: String, argb: Int) =
            VarValue(
                name = name,
                type = VarType.COLOR,
                value = argb.toUInt().toString(HEX_RADIX).padStart(ARGB_HEX_DIGITS, '0'),
            )
    }

    fun asInt(): Int = value.toIntOrNull() ?: 0
    fun asFloat(): Float = value.toFloatOrNull() ?: 0f
    fun asColor(): Int = value.toUIntOrNull(HEX_RADIX)?.toInt() ?: 0
}

/**
 * What a tap asks for, carried as the metadata of a host action: `tile|verb|arg`.
 * Tile `_` is the page itself: `_|page|2`, `_|back|`, `_|close|`, `_|settings|`.
 */
data class ActionRef(val tile: String, val verb: String, val arg: String = "") {
    /** A tap the add-on routes itself. The wire string is [Verb.wire], so the encoded ref is unchanged. */
    constructor(tile: String, verb: Verb, arg: String = "") : this(tile = tile, verb = verb.wire, arg = arg)

    /** The add-on verb this ref names, or null for a catalogue action (`toggle`, `brightness`, ...) or a local verb. */
    val routedVerb: Verb? get() = Verb.fromWire(verb)

    fun encode(): String = "$tile|$verb|$arg"

    /** Handled on the player without asking the add-on. */
    val local: Boolean get() = tile == "_" && verb in LOCAL_VERBS

    companion object {
        val LOCAL_VERBS = setOf(
            "page",
            "next",
            "prev",
            "back",
            "close",
            "noop",
            "settings",
            "set",
            "url",
            "assist",
        )
        const val ARG_TAP = "tap"
        const val ARG_HOLD = "hold"

        fun decode(encoded: String?): ActionRef? {
            val parts = encoded?.split('|', limit = 3) ?: return null
            val isValid = parts.size >= 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()

            return if (isValid) ActionRef(tile = parts[0], verb = parts[1], arg = parts.getOrElse(2) { "" }) else null
        }
    }
}

/**
 * A tap verb the add-on handles with code of its own, by its wire string in [ActionRef]. Two other kinds of verb are
 * not here: a catalogue action name (`toggle`, `brightness`, `preset`, ...), which the add-on looks up in the entity's
 * catalogue and calls as a service, and a local verb ([ActionRef.LOCAL_VERBS]), which the player handles itself.
 * Wire strings are stored in documents a tablet already has: never change one.
 */
enum class Verb(val wire: String) {
    /** Opens the entity's card; arg `history` opens its history card. */
    CARD("card"),

    /** Runs the tile's own tap or hold action ([ActionRef.ARG_TAP] / [ActionRef.ARG_HOLD]). */
    RUN("run"),
    FAVOURITE("favourite"),

    /** Fires the Home Assistant event named in arg. */
    EVENT("event"),
    CODE_DIGIT("code_digit"),
    CODE_BACK("code_back"),
    CODE_CLEAR("code_clear"),
    ALARM_ARM("alarm_arm"),
    ALARM_ZONE("alarm_zone"),
    ALARM_DISMISS("alarm_dismiss"),
    LIGHTS_ROOM("lights_room"),
    LIGHTS_DETAIL("lights_detail"),
    LIGHTS_DISMISS("lights_dismiss"),
    LIGHTS_MODE("lights_mode"),
    LIGHTS_PALETTE("lights_palette"),
    LIGHTS_EFFECTS("lights_effects"),
    LIGHTS_EFFECT("lights_effect"),
    BLINDS_ROOM("blinds_room"),
    CAMERAS_SELECT("cameras_select"),
    SECURITY_SECTION("security_section"),
    VACUUM_SELECT("vacuum_select"),
    VACUUM_ROOMS("vacuum_rooms"),
    VACUUM_ROOMS_DISMISS("vacuum_rooms_dismiss"),
    VACUUM_ROOMS_TOGGLE("vacuum_rooms_toggle"),
    VACUUM_ROOMS_CLEAN("vacuum_rooms_clean"),
    ENERGY_DASH_PREV("energy_dash_prev"),
    ENERGY_DASH_NEXT("energy_dash_next"),
    ENERGY_DASH_NOW("energy_dash_now"),
    ENERGY_DASH_PERIOD("energy_dash_period"),
    INTERCOM_CALL("intercom_call"),
    INTERCOM_HANGUP("intercom_hangup"),
    INTERCOM_MUTE("intercom_mute"),
    BROWSE_TYPE("browse_type"),
    LISTEN_MODE("listen_mode"),
    LOAD_MORE("load_more"),
    CLEAR_QUEUE("clear_queue"),
    PLAY_URI("play_uri"),
    ENQUEUE_URI("enqueue_uri"),
    VOLUME_UP("volume_up"),
    VOLUME_DOWN("volume_down"),
    CALENDAR_CREATE("calendar_create"),
    CALENDAR_DELETE("calendar_delete"),

    /** On tile `alert`: closes the alert. The session handles it before the action router. */
    ALERT_DISMISS("dismiss"),

    /** On tile `alert`: the alert's button at index arg. The session handles it before the action router. */
    ALERT_BUTTON("button"),

    /** On tile `shade`: opens or closes the notification with id arg. The session handles every shade verb. */
    SHADE_EXPAND("shade_expand"),

    /** On tile `shade`: takes the notification with id arg out of this tablet's shade. */
    SHADE_DISMISS("shade_dismiss"),

    /** On tile `shade`: arg is `<id>:<index>`, that notification's button. */
    SHADE_BUTTON("shade_button"),

    /** On tile `shade`: takes every notification out of this tablet's shade. */
    SHADE_CLEAR_ALL("shade_clear_all"),

    /** On tile `shade`: marks everything in this tablet's shade read. */
    SHADE_MARK_READ("shade_mark_read"),

    /** On tile `shade`: shows or hides the notifications from before today. */
    SHADE_OLDER("shade_older"),

    /** On tile `shade`: opens the shade, from the bell in the top bar. */
    SHADE_OPEN("shade_open"),
    ;

    companion object {
        private val byWire = entries.associateBy { it.wire }

        /** The verb whose wire string is [wire], or null for a catalogue action, a local verb, or anything else. */
        fun fromWire(wire: String?): Verb? = byWire[wire]
    }
}

@Serializable
sealed interface PlayerMessage {
    @Serializable
    @SerialName("hello")
    data class Hello(
        val protocol: Int = Protocol.VERSION,
        val deviceId: String,
        val deviceName: String,
        val token: String? = null,
        val widthDp: Int,
        val heightDp: Int,
        val density: Float,
        val appVersion: Int,
        val capabilities: List<String> = emptyList(),
        val darkSystem: Boolean = false,
    ) : PlayerMessage

    /**
     * A tap, from [ActionRef.encode].
     * [page] is the page the tablet is on when it taps, so a rebuild can bake that page in (older players omit it).
     */
    @Serializable
    @SerialName("action")
    data class Action(
        val slot: Slot,
        val rev: Int,
        val metadata: String,
        val page: Int? = null,
    ) : PlayerMessage

    @Serializable
    @SerialName("page")
    data class PageShown(val index: Int) : PlayerMessage

    /**
     * The tablet's keyboard closed on a text field of [ServerMessage.Document.textInputs] with new [text]. [metadata]
     * is that field's action, and the add-on runs it with [text] as its arg. Only from
     * [Protocol.CAPABILITY_TEXT_INPUT_CLIP_PATH].
     */
    @Serializable
    @SerialName("text_input")
    data class TextInput(
        val slot: Slot,
        val rev: Int,
        val metadata: String,
        val text: String,
        val page: Int? = null,
    ) : PlayerMessage

    /** A setting changed on the device itself, such as brightness from the settings sheet. */
    @Serializable
    @SerialName("settings")
    data class SettingsChanged(val settings: ScreenSettings) : PlayerMessage

    @Serializable
    @SerialName("state")
    data class DeviceState(
        val awake: Boolean,
        val page: Int,
        val battery: Int? = null,
        val charging: Boolean? = null,
        /** Wi‑Fi signal level 0–4, or null when not connected / unknown. */
        val wifi: Int? = null,
        /** `off`, `pinned` (screen pinning) or `locked` (lock task as the device owner); null from older players. */
        val kiosk: String? = null,
    ) : PlayerMessage

    /**
     * The tablet's sensors and diagnostics, for Home Assistant. Sent only to an add-on that lists
     * [Protocol.CAPABILITY_TELEMETRY] in its features, while [ScreenSettings.reportTelemetry] is on.
     */
    @Serializable
    @SerialName("telemetry")
    data class Telemetry(val telemetry: DeviceTelemetry) : PlayerMessage

    /** Up to [Protocol.MAX_APP_LOG_BATCH] queued diagnostics, sent only after a paired Welcome advertises app_log. */
    @Serializable
    @SerialName("app_log")
    data class AppLog(val entries: List<AppLogEntry>) : PlayerMessage

    /**
     * The video over [componentId] of document [rev] in [slot] stopped, so the add-on can start the camera's stream
     * again. [httpCode] is the add-on's answer when it was an error, such as 404 once Home Assistant ended the stream.
     */
    @Serializable
    @SerialName("video_failed")
    data class VideoFailed(
        val slot: Slot,
        val rev: Int,
        val componentId: Int,
        val httpCode: Int? = null,
    ) : PlayerMessage

    /**
     * A search query typed in the Music Assistant overlay for [tileId]. The add-on answers with
     * [ServerMessage.SearchResults].
     */
    @Serializable
    @SerialName("search_query")
    data class SearchQuery(val tileId: String, val query: String) : PlayerMessage

    /** Create an event from the native calendar dialog. Dates are `yyyy-MM-dd`; times are `HH:mm` when not all-day. */
    @Serializable
    @SerialName("calendar_create")
    data class CalendarCreate(
        val tileId: String,
        val entityId: String,
        val summary: String,
        val location: String? = null,
        val allDay: Boolean = false,
        val startDate: String,
        val startTime: String? = null,
        val endDate: String,
        val endTime: String? = null,
    ) : PlayerMessage

    /** Delete the event the native calendar dialog confirmed. */
    @Serializable
    @SerialName("calendar_delete")
    data class CalendarDelete(
        val tileId: String,
        val entityId: String,
        val uid: String,
        val recurrenceId: String? = null,
    ) : PlayerMessage

    /** The tablet's intercom: the status line, whether the mic is muted, and the other stations. */
    @Serializable
    @SerialName("intercom_report")
    data class IntercomReport(
        val status: String,
        val muted: Boolean = false,
        /** True while this tablet is calling, answering, or in a call, so every Call button hides. */
        val busy: Boolean = false,
        /** The station this tablet is connected to, once audio is up. */
        val connectedId: String? = null,
        val stations: List<IntercomStation> = emptyList(),
    ) : PlayerMessage

    @Serializable
    @SerialName("notification_action")
    data class NotificationAction(val id: String, val button: Int? = null) : PlayerMessage

    /**
     * The pull tab was tapped or dragged down, so the add-on opens the notification shade in [Slot.OVERLAY]. Only from
     * [Protocol.CAPABILITY_NOTIFICATION_SHADE].
     */
    @Serializable
    @SerialName("notification_shade")
    data object NotificationShade : PlayerMessage

    @Serializable
    @SerialName("sentry_test_result")
    data class SentryTestResult(val requestId: String, val result: CrashTestResult) : PlayerMessage

    @Serializable
    @SerialName("ping")
    data object Ping : PlayerMessage

    /** The photo screensaver is on screen, so the add-on should keep the next picture ready. */
    @Serializable
    @SerialName("screensaver")
    data class Screensaver(val showing: Boolean) : PlayerMessage

    /** What the tablet's speaker is doing, sent on every change. Only from [Protocol.CAPABILITY_MEDIA_PLAYER]. */
    @Serializable
    @SerialName("media_status")
    data class MediaStatus(val status: TabletMedia) : PlayerMessage
}

/** One other intercom station, as the signaling roster reported it. */
@Serializable
data class IntercomStation(
    val clientId: String,
    val displayName: String,
    val inCall: Boolean = false,
)

@Serializable
sealed interface ServerMessage {
    /**
     * The [AppLogEntry.eventId]s of one [PlayerMessage.AppLog] that are in the add-on log, written now or by an
     * earlier delivery. An entry the add-on rejected is left out, so the tablet keeps it.
     */
    @Serializable
    @SerialName("app_log_ack")
    data class AppLogAck(val eventIds: List<String>) : ServerMessage

    /** Explicit nonfatal connectivity check; requires the sentry_test capability. */
    @Serializable
    @SerialName("sentry_test")
    data class SentryTest(val requestId: String) : ServerMessage

    /** Answer to [PlayerMessage.Hello]. An unadopted player gets a [pairingCode] to show and nothing else. */
    @Serializable
    @SerialName("welcome")
    data class Welcome(
        val protocol: Int = Protocol.VERSION,
        val screenId: String? = null,
        val screenName: String? = null,
        val token: String? = null,
        val pairingCode: String? = null,
        val features: List<String> = emptyList(),
        val serverVersion: String = "",
        /** Home Assistant's time zone id, so analog clocks match the digital time the add-on sends. */
        val timeZone: String? = null,
        /**
         * This add-on's own id, kept across restarts, updates and backups. A player remembers the id of the add-on
         * that paired it and drops its token only when that add-on shows it a [pairingCode]; a pairing code from
         * any other server, such as a test add-on found over mDNS, leaves the pairing alone. Older add-ons omit it.
         */
        val serverId: String? = null,
    ) : ServerMessage

    /** A whole Remote Compose document, base64. [predictions] maps an action's metadata to what it will change. */
    @Serializable
    @SerialName("document")
    data class Document(
        val slot: Slot,
        val rev: Int,
        val data: String,
        val vars: List<VarValue> = emptyList(),
        val predictions: Map<String, List<VarValue>> = emptyMap(),
        val homePage: Int = 0,
        val pageCount: Int = 1,
        /** The pages a swipe moves through, in order; hidden pages are left out. Empty is every page. */
        val swipePages: List<Int> = emptyList(),
        /** Seconds before an alert closes by itself; 0 keeps it. */
        val timeout: Int = 0,
        val wakeOnShow: Boolean = true,
        /** False for a rebuild of the same alert: its original expiry continues. */
        val restartTimeout: Boolean = true,
        /** Present only for a main screen with a native modal navigation drawer. */
        val navigationDrawer: NavigationDrawer? = null,
        /**
         * Pages that have a native Energy dashboard. Null means an older add-on did not say,
         * so the player keeps the dashboard it already has. An empty list means this screen has none.
         */
        val energyPages: List<Int>? = null,
        /**
         * Pages that have a native Assist conversation. Null means an older add-on did not say,
         * so the player keeps the page it already has. An empty list means this screen has none.
         */
        val assistPages: List<Int>? = null,
        /** The page to show when the tablet wakes from standby or the screensaver; null stays where it was. */
        val wakePage: Int? = null,
        /** The home page by time of day, by minute of the day; empty keeps [homePage]. */
        val homeSchedule: List<ScheduledHome> = emptyList(),
        /** The document's editable text fields; see [TextInputField]. Empty for players without text input. */
        val textInputs: List<TextInputField> = emptyList(),
    ) : ServerMessage

    @Serializable
    @SerialName("vars")
    data class Vars(val vars: List<VarValue>, val predictions: Map<String, List<VarValue>> = emptyMap()) : ServerMessage

    /** A picture for a named bitmap of a document, PNG or JPEG, base64. */
    @Serializable
    @SerialName("bitmap")
    data class Bitmap(val name: String, val data: String) : ServerMessage

    /**
     * A camera's live video, played over the component with id [componentId] in document [rev] of [slot], where a
     * spinner or still shows until it plays. [path] is on the add-on's player port and wants the player's token.
     * [crop] fills the box and cuts the edges off; else the whole picture fits inside it.
     * Only for players with [Protocol.CAPABILITY_VIDEO]; it ends when the document goes.
     */
    @Serializable
    @SerialName("video")
    data class Video(
        val slot: Slot,
        val rev: Int,
        val componentId: Int,
        val path: String,
        val crop: Boolean,
        /** Page of the main document the video belongs to; it stops on the others. Older servers omit it (-1). */
        val page: Int = -1,
    ) : ServerMessage

    /**
     * An interactive OpenStreetMap over the component with id [componentId] in document [rev] of [slot].
     * [tileUrl] has `{z}`, `{x}` and `{y}` (the add-on's `map_tiles`). [markers] are people (or trackers) to pin.
     * Only for players with [Protocol.CAPABILITY_MAP]; it ends when the document goes.
     * Named [LiveMap] (not Map) so it does not clash with `kotlin.collections.Map` in this file.
     */
    @Serializable
    @SerialName("map")
    data class LiveMap(
        val slot: Slot,
        val rev: Int,
        val componentId: Int,
        val tileUrl: String,
        val dark: Boolean,
        val markers: List<MapMarker> = emptyList(),
    ) : ServerMessage

    /**
     * A native Music Assistant search field over the component with [componentId] in document [rev] of [slot].
     * Only for players with [Protocol.CAPABILITY_MUSIC_SEARCH]; it ends when the document goes.
     */
    @Serializable
    @SerialName("live_search")
    data class LiveSearch(
        val slot: Slot,
        val rev: Int,
        val componentId: Int,
        val tileId: String,
        val playerEntityId: String,
        /** Document pixels of the search slot. The player places the field here when the component has no size. */
        val x: Int = 0,
        val y: Int = 0,
        val width: Int = 0,
        val height: Int = 0,
        /** Page the field belongs to. Older servers omit it; the player then keeps the field up. */
        val page: Int = -1,
    ) : ServerMessage

    /** Rows for an open [LiveSearch] after [PlayerMessage.SearchQuery]. */
    @Serializable
    @SerialName("search_results")
    data class SearchResults(
        val tileId: String,
        val rows: List<MusicSearchRow> = emptyList(),
    ) : ServerMessage

    @Serializable
    @SerialName("settings")
    data class Settings(
        val settings: ScreenSettings,
        val sentry: SentrySettings = SentrySettings(),
    ) : ServerMessage

    @Serializable
    @SerialName("open_page")
    data class OpenPage(val index: Int) : ServerMessage

    @Serializable
    @SerialName("close")
    data class Close(val slot: Slot) : ServerMessage

    @Serializable
    @SerialName("identify")
    data class Identify(val seconds: Int = 5) : ServerMessage

    @Serializable
    @SerialName("wake")
    data class Wake(val awake: Boolean) : ServerMessage

    @Serializable
    @SerialName("update")
    data class UpdateAvailable(val versionCode: Int, val versionName: String, val path: String) : ServerMessage

    /** A message to show for a moment, such as "Couldn't reach Home Assistant". */
    @Serializable
    @SerialName("toast")
    data class Toast(val text: String) : ServerMessage

    @Serializable
    @SerialName("notification_banner")
    data class NotificationBanner(
        val id: String,
        val title: String,
        val message: String = "",
        val level: String = "info",
        val icon: String? = null,
        val buttons: List<String> = emptyList(),
        val timeout: Int = 10,
        val iconPath: String = "",
        val topInsetDp: Float = 0f,
        /**
         * The banner drawn as a Remote Compose document of the whole screen, base64, for a player with
         * [Protocol.CAPABILITY_PANEL]: it has no banner of its own. Its taps are `banner|button|<index>` and
         * `banner|dismiss`, which the player answers with a [PlayerMessage.NotificationAction].
         */
        val document: String? = null,
    ) : ServerMessage

    @Serializable
    @SerialName("notification_clear")
    data object NotificationClear : ServerMessage

    /**
     * The notification pull tab at the top edge. [unread] notifications are unread on this tablet; [needsYou] is
     * true while an alert here still waits to be acknowledged (a red dot). [visible] false hides the tab and the
     * swipe. Only for players with [Protocol.CAPABILITY_NOTIFICATION_SHADE].
     */
    @Serializable
    @SerialName("notification_tab")
    data class NotificationTab(
        val visible: Boolean,
        val unread: Int = 0,
        val needsYou: Boolean = false,
        /** False when the top bar shows the bell or the screen turned notifications off; the swipe stays. */
        val showTab: Boolean = true,
    ) : ServerMessage

    @Serializable
    @SerialName("pong")
    data object Pong : ServerMessage

    /** One screensaver photo, JPEG, base64. The player keeps the current picture until this has decoded. */
    @Serializable
    @SerialName("screensaver_photo")
    data class ScreensaverPhoto(val id: String, val data: String) : ServerMessage

    /**
     * Weather for the screensaver chip. [icon] is a small PNG of the coloured Home Assistant condition, base64.
     * Sent again when the condition or temperature changes.
     */
    @Serializable
    @SerialName("screensaver_weather")
    data class ScreensaverWeather(
        val condition: String,
        val temperature: String,
        val humidity: String = "",
        val icon: String = "",
    ) : ServerMessage

    /**
     * Whether this tablet should join intercom signaling, and the name other stations see.
     * Sent with [Settings] whenever the screen changes. [enabled] is false when the screen has no intercom page.
     * [pageIndexes] are the document pages that hold the tile, so a tablet that is not the device owner can ask
     * for the microphone again when one of those pages opens. [port] is the add-on's signaling port: only a dev
     * add-on running beside the store one moves it off [Protocol.INTERCOM_PORT]. An older player ignores it.
     */
    @Serializable
    @SerialName("intercom_config")
    data class IntercomConfig(
        val enabled: Boolean,
        val displayName: String,
        val pageIndexes: List<Int> = emptyList(),
        val port: Int = Protocol.INTERCOM_PORT,
    ) : ServerMessage

    /**
     * A tap on this tablet's intercom page. [verb] is `call`, `hangup`, or `mute`.
     * [clientId] is the station to call; hang up and mute leave it empty.
     */
    @Serializable
    @SerialName("intercom_command")
    data class IntercomCommand(
        val verb: String,
        val clientId: String = "",
    ) : ServerMessage

    /**
     * Opens, updates, or closes the native calendar dialog.
     * [mode] is `create`, `delete`, `error` (leave it open), or `close`.
     */
    @Serializable
    @SerialName("calendar_dialog")
    data class CalendarDialog(
        val mode: String,
        val tileId: String,
        val calendars: List<CalendarChoice> = emptyList(),
        val event: CalendarDeleteTarget? = null,
        val error: String? = null,
    ) : ServerMessage

    /**
     * Native Energy dashboard for page [page] of document [rev] in [slot].
     * Only for players with [Protocol.CAPABILITY_ENERGY_DASHBOARD]. A document rebuild keeps the
     * previous dashboard on screen until this message replaces it.
     */
    @Serializable
    @SerialName("energy_dashboard")
    data class EnergyDashboard(
        val slot: Slot,
        val rev: Int,
        val page: Int,
        val tileId: String,
        val componentId: Int,
        val periodLabel: String,
        val isNow: Boolean = true,
        val electricity: EnergyBarSeries = EnergyBarSeries(),
        val totals: List<EnergyTotalRow> = emptyList(),
        val devicesDetail: List<EnergyNamedSeries> = emptyList(),
        val devicesRank: List<EnergyRankBar> = emptyList(),
        val distribution: EnergyDistribution = EnergyDistribution(),
        val lowCarbonPercent: Double = 0.0,
        val sankey: EnergySankey = EnergySankey(),
        val supportsNative: Boolean = true,
        /** Page, card, ink, and accent from the screen theme. Older add-ons omit it. */
        val theme: EnergyDashboardTheme = EnergyDashboardTheme(),
    ) : ServerMessage

    /**
     * Native Assist conversation for page [page] of document [rev] in [slot].
     * Only for players with [Protocol.CAPABILITY_ASSIST]. Live lines stay on the tablet.
     */
    @Serializable
    @SerialName("assist_page")
    data class AssistPage(
        val slot: Slot,
        val rev: Int,
        val page: Int,
        val tileId: String,
        val componentId: Int,
        val wakeWord: String,
        val pipelineLabel: String,
        val theme: AssistTheme = AssistTheme(),
    ) : ServerMessage

    /**
     * Home Assistant playing on the tablet's speaker. Only for players with [Protocol.CAPABILITY_MEDIA_PLAYER].
     * [url] is for [MediaAction.PLAY] and [MediaAction.ANNOUNCE]; [volume] (0 to 1) and [isMuted] are for
     * [MediaAction.VOLUME], where a missing one stays as it is.
     */
    @Serializable
    @SerialName("media")
    data class Media(
        val action: MediaAction,
        val url: String? = null,
        val title: String? = null,
        val volume: Float? = null,
        @SerialName("muted") val isMuted: Boolean? = null,
    ) : ServerMessage

    /** Restart the player app (it reconnects on its own). Only for players with [Protocol.CAPABILITY_RESTART]. */
    @Serializable
    @SerialName("restart")
    data object Restart : ServerMessage
}

/**
 * Resolved theme roles for the native Energy dashboard.
 * Defaults are the previous fixed colours, so an older add-on that omits them still paints.
 */
@Serializable
data class EnergyDashboardTheme(
    val page: Long = PAGE,
    val card: Long = CARD,
    val ink: Long = INK,
    val inkDim: Long = INK_DIM,
    val accent: Long = ACCENT,
    val track: Long = TRACK,
) {
    companion object {
        const val PAGE = 0xFF121212L
        const val CARD = 0xFF1C1C1CL
        const val INK = 0xFFE8E8E8L
        const val INK_DIM = 0xFF9E9E9EL
        const val ACCENT = 0xFF03A9F4L
        const val TRACK = 0xFF333333L
    }
}

/** Colours for the native Assist page, packed ARGB. The add-on fills them from the screen theme. */
@Serializable
data class AssistTheme(
    val page: Long = EnergyDashboardTheme.PAGE,
    val ink: Long = EnergyDashboardTheme.INK,
    val inkDim: Long = EnergyDashboardTheme.INK_DIM,
    val accent: Long = EnergyDashboardTheme.ACCENT,
)

/** One electricity / source total in [ServerMessage.EnergyDashboard.totals]. */
@Serializable
data class EnergyTotalRow(
    val source: String,
    val energyKwh: Double,
    val cost: Double? = null,
)

/** A labelled bar series (hourly or daily) for electricity or a device stack. */
@Serializable
data class EnergyBarSeries(
    val title: String = "",
    val totalKwh: Double = 0.0,
    val unit: String = "kWh",
    val labels: List<String> = emptyList(),
    val values: List<Double> = emptyList(),
)

/** One named series in a stacked device chart. */
@Serializable
data class EnergyNamedSeries(
    val name: String,
    val colorArgb: Long,
    val values: List<Double> = emptyList(),
)

/** One horizontal ranking bar. */
@Serializable
data class EnergyRankBar(
    val name: String,
    val kwh: Double,
    val colorArgb: Long,
)

/** Low-carbon / grid / home nodes for the distribution card. */
@Serializable
data class EnergyDistribution(
    val lowCarbonKwh: Double = 0.0,
    val gridKwh: Double = 0.0,
    val homeKwh: Double = 0.0,
    val homeName: String = "Home",
)

/** Sankey nodes and links for the energy flow card. */
@Serializable
data class EnergySankey(
    val nodes: List<EnergySankeyNode> = emptyList(),
    val links: List<EnergySankeyLink> = emptyList(),
)

@Serializable
data class EnergySankeyNode(
    val id: String,
    val label: String,
    val column: Int,
    val colorArgb: Long = 0L,
)

@Serializable
data class EnergySankeyLink(
    val fromId: String,
    val toId: String,
    val kwh: Double,
)

/** A calendar the create dialog can write to. */
@Serializable
data class CalendarChoice(
    val entityId: String,
    val name: String,
)

/** The event a delete dialog is confirming. */
@Serializable
data class CalendarDeleteTarget(
    val entityId: String,
    val uid: String,
    val recurrenceId: String? = null,
    val summary: String,
)

/** [ServerMessage.CalendarDialog.mode] values. */
object CalendarDialogMode {
    const val CREATE = "create"
    const val DELETE = "delete"
    const val ERROR = "error"
    const val CLOSE = "close"
}

/** A pin on [ServerMessage.LiveMap]. [picture] is a named bitmap the add-on already sent, or null for initials. */
@Serializable
data class MapMarker(
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val picture: String? = null,
)

/** One hit in [ServerMessage.SearchResults]. */
@Serializable
data class MusicSearchRow(
    val title: String,
    val subtitle: String? = null,
    val uri: String,
    val imagePathOrUrl: String? = null,
)

/** [page] is the home page from [minute] past midnight until the next entry of the schedule. */
@Serializable
data class ScheduledHome(val minute: Int, val page: Int)

/**
 * One editable text field of a document: the named string `USER:<name>` the tablet's keyboard writes into, and the
 * encoded [ActionRef] to send back in [PlayerMessage.TextInput] with the text once the keyboard closes.
 */
@Serializable
data class TextInputField(val name: String, val metadata: String)
