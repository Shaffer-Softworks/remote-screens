package tech.shaffersoftworks.remotescreens.server.esp32

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A small ESP32 board that shows a page, as the add-on saves it. The board cannot draw a page itself: a bridge process
 * draws it and is an ordinary player to the add-on, with [deviceId] as its id. See [Esp32PanelService].
 *
 * [key] and [token] are secrets, so this never goes to the editor: [Esp32PanelStatus] does.
 */
@Serializable
data class Esp32Panel(
    val deviceId: String,
    val name: String,
    /** `host` or `host:port`, as somebody typed it. */
    val address: String,
    /** The screen it gets once it is paired. After that its player record says what it shows. */
    val screenId: String,
    /** What only this board and the add-on know, as 64 hexadecimal digits; null until the code was typed. */
    val key: String? = null,
    /** What the bridge shows as a player, and which add-on it is from. */
    val token: String? = null,
    val serverId: String? = null,
    /** How far the page is turned to the right on the glass, one of [ROTATIONS]. The board itself does not know. */
    val rotation: Int = 0,
    /**
     * Where a tap really is on the glass, in the bridge's own words; null until somebody calibrated the touch. The
     * board itself does not know.
     */
    val correction: String? = null,
) {
    /** Leaves out the secrets, so that a log line cannot hold them. */
    override fun toString(): String = "Esp32Panel($deviceId, $name, $address)"

    companion object {
        /** In degrees. */
        val ROTATIONS = listOf(0, 90, 180, 270)
    }
}

/** How it goes with a board. The names are the words that the bridge prints. */
@Serializable
enum class Esp32PanelState(val word: String) {
    @SerialName("starting")
    STARTING("starting"),

    /** Nothing answers at its address. */
    @SerialName("offline")
    OFFLINE("offline"),

    /** Something else answers there. */
    @SerialName("not_a_panel")
    NOT_A_PANEL("not_a_panel"),

    /** Its firmware is too old for this add-on. */
    @SerialName("needs_update")
    NEEDS_UPDATE("needs_update"),

    /** Its firmware is too new for this add-on. */
    @SerialName("too_new")
    TOO_NEW("too_new"),

    @SerialName("unpaired")
    UNPAIRED("unpaired"),

    /** It has a key that is not ours. It has to be reset on the board itself. */
    @SerialName("paired_elsewhere")
    PAIRED_ELSEWHERE("paired_elsewhere"),

    @SerialName("no_touch")
    NO_TOUCH("no_touch"),

    /** It shows six digits that somebody has to type in the editor. */
    @SerialName("waiting_for_code")
    WAITING_FOR_CODE("waiting_for_code"),

    @SerialName("wrong_code")
    WRONG_CODE("wrong_code"),

    /** The code was right. Somebody has to tap the board. */
    @SerialName("waiting_for_tap")
    WAITING_FOR_TAP("waiting_for_tap"),

    /** It takes no next attempt until some seconds have passed. */
    @SerialName("wait")
    WAIT("wait"),

    @SerialName("pairing_failed")
    PAIRING_FAILED("pairing_failed"),

    @SerialName("connected")
    CONNECTED("connected"),
    ;

    /** Whether an attempt to pair is under way. */
    val isPairing: Boolean get() = this == WAITING_FOR_CODE || this == WAITING_FOR_TAP

    companion object {
        /** The state for a [word] of the bridge, or null for one that this add-on does not know. */
        fun of(word: String): Esp32PanelState? = entries.firstOrNull { it.word == word }
    }
}

/** How it goes with calibrating the touch of a board. The names are the words that the bridge prints. */
@Serializable
enum class Esp32CalibrationState(val word: String) {
    /** The board shows the crosses. */
    @SerialName("running")
    RUNNING("running"),

    @SerialName("done")
    DONE("done"),

    /** The taps were not where the crosses are. The touch is as it was. */
    @SerialName("failed")
    FAILED("failed"),

    /** Somebody stopped it, nobody tapped, or the board was gone. The touch is as it was. */
    @SerialName("stopped")
    STOPPED("stopped"),
    ;

    companion object {
        /** The state for a [word] of the bridge, or null for one that this add-on does not know. */
        fun of(word: String): Esp32CalibrationState? = entries.firstOrNull { it.word == word }
    }
}

/** What the editor shows about a board. */
@Serializable
data class Esp32PanelStatus(
    val deviceId: String,
    val name: String,
    val address: String,
    val state: Esp32PanelState,
    /** Seconds until a next attempt to pair, while [state] is [Esp32PanelState.WAIT]. */
    val waitSeconds: Int = 0,
    /** Whether it was paired once. It can be offline all the same. */
    @SerialName("paired") val isPaired: Boolean = false,
    /** How far the page is turned to the right, in degrees. */
    val rotation: Int = 0,
    /** The board's own size in pixels, whichever way the page is turned; 0 until it has connected. */
    val width: Int = 0,
    val height: Int = 0,
    /** Whether its taps are corrected. */
    @SerialName("calibrated") val isCalibrated: Boolean = false,
    /** How the last calibration went; null when there was none since the add-on started. */
    val calibration: Esp32CalibrationState? = null,
)
