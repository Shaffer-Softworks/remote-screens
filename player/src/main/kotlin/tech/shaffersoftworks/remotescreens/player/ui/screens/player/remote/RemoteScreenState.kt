package tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote

import android.graphics.Bitmap
import tech.shaffersoftworks.remotescreens.shared.AssistLayout
import tech.shaffersoftworks.remotescreens.shared.CalendarChoice
import tech.shaffersoftworks.remotescreens.shared.CalendarDeleteTarget
import tech.shaffersoftworks.remotescreens.shared.CalendarDialogMode
import tech.shaffersoftworks.remotescreens.shared.MapMarker
import tech.shaffersoftworks.remotescreens.shared.MusicSearchRow
import tech.shaffersoftworks.remotescreens.shared.ScheduledHome
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.TextInputField
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.homeAt

/**
 * A document shown in a slot. Compared by identity, so the renderer loads each one into its player exactly once.
 * [predictions] maps an action's metadata to the values it will change, and may be updated in place when vars
 * arrive so the document object stays the same and the player is not reloaded.
 */
class SlotDocument(
    val revision: Int,
    val bytes: ByteArray,
    val predictions: MutableMap<String, List<VarValue>>,
    /** The document's text fields, whose typed text the player sends back. */
    val textInputs: List<TextInputField> = emptyList(),
)

/**
 * A camera's live video over the component with [componentId] in document [revision] of a slot. [url] is on the add-on
 * and wants [token], the player's own, as a bearer. [crop] fills the box; else the whole picture fits inside it.
 */
data class SlotVideo(
    val revision: Int,
    val componentId: Int,
    val url: String,
    val token: String,
    val crop: Boolean,
    /** Page of the main document the video belongs to. Negative means an older add-on that did not say. */
    val page: Int = -1,
)

/**
 * An interactive map over the component with [componentId] in document [revision] of a slot. [tileUrl] has
 * `{z}`, `{x}` and `{y}`; [markers] are people (or trackers) to pin.
 */
data class SlotMap(
    val revision: Int,
    val componentId: Int,
    val tileUrl: String,
    val dark: Boolean,
    val markers: List<MapMarker>,
)

/** Native Music Assistant search over [componentId] in document [revision] of a slot. */
data class SlotSearch(
    val revision: Int,
    val componentId: Int,
    val tileId: String,
    val playerEntityId: String,
    val rows: List<MusicSearchRow> = emptyList(),
    /** Document pixels. Used when the remote component has not been measured. */
    val x: Int = 0,
    val y: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    /** Page this field belongs to. Negative means an older add-on that did not say. */
    val page: Int = -1,
) {
    /** True on the music page, and for an older add-on that did not name a page. */
    fun isShowingOn(currentPage: Int): Boolean = page < 0 || page == currentPage
}

/**
 * Everything the Remote Compose players show: the pages of the screen, a card over them, an alert over both.
 * Values go to every shown document; each document takes the ones it names.
 */
data class RemoteScreenState(
    /** The shown documents. A slot without a document is hidden. */
    val documents: Map<Slot, SlotDocument> = emptyMap(),
    val values: Map<String, VarValue> = emptyMap(),
    val bitmaps: Map<String, Bitmap> = emptyMap(),
    /** Live video the add-on started for a shown document; it goes with the document. */
    val videos: Map<Slot, SlotVideo> = emptyMap(),
    /** Interactive map the add-on started for a shown document; it goes with the document. */
    val maps: Map<Slot, SlotMap> = emptyMap(),
    /** Native music search overlay for a shown document; it goes with the document. */
    val searches: Map<Slot, SlotSearch> = emptyMap(),
    /** Native Energy dashboard payloads for a shown document; they go with the document. */
    val energyDashboards: Map<Slot, List<SlotEnergyDashboard>> = emptyMap(),
    val assistPages: Map<Slot, List<SlotAssistPage>> = emptyMap(),
    /** Named integers the player sets itself (free-form tabs), kept across document rebuilds. */
    val localInts: Map<String, Int> = emptyMap(),
    val page: Int = 0,
    val homePage: Int = 0,
    /** The page to open when the tablet wakes, or null to stay where it was. */
    val wakePage: Int? = null,
    /** The home page by time of day, sorted by minute; empty keeps [homePage]. */
    val homeSchedule: List<ScheduledHome> = emptyList(),
    val pageCount: Int = 1,
    /** The pages a swipe moves through, in order. */
    val swipePages: List<Int> = listOf(0),
    /** Home Assistant's time zone for analog clocks; null keeps the tablet's zone. */
    val timeZone: String? = null,
    /** Native create or delete dialog for the calendar page. */
    val calendarDialog: CalendarDialogState? = null,
    val navigationDrawer: tech.shaffersoftworks.remotescreens.shared.NavigationDrawer? = null,
    /**
     * Values a local prediction applied that Home Assistant has not confirmed yet.
     * Only the pre-tap value is ignored briefly; corrections, rounded setpoints, and timeouts apply.
     */
    val pendingOptimistic: Map<String, PendingOptimistic> = emptyMap(),
) {
    val hasMainDocument: Boolean get() = Slot.MAIN in documents

    val isOverlayShown: Boolean get() = Slot.OVERLAY in documents || Slot.ALERT in documents

    /** The topmost shown overlay, which Back closes first. */
    val topOverlay: Slot?
        get() = when {
            Slot.ALERT in documents -> Slot.ALERT
            Slot.OVERLAY in documents -> Slot.OVERLAY
            else -> null
        }

    /**
     * The video to play: only the topmost document's, as a tablet may decode one stream at a time. That is the
     * topmost card's or alert's, or the page's own (a cameras page) when none is shown and the tablet is on that page.
     */
    val playingVideo: Pair<Slot, SlotVideo>?
        get() {
            val slot = topOverlay ?: Slot.MAIN

            return videos[slot]
                ?.takeIf { video -> video.revision == documents[slot]?.revision }
                ?.takeIf { video -> slot != Slot.MAIN || video.page < 0 || video.page == page }
                ?.let { video -> slot to video }
        }

    /** The interactive map to show: only the topmost overlay's, matching its document revision. */
    val playingMap: Pair<Slot, SlotMap>?
        get() {
            val slot = topOverlay ?: return null

            return maps[slot]
                ?.takeIf { map -> map.revision == documents[slot]?.revision }
                ?.let { map -> slot to map }
        }

    /** Music search overlay matching a shown document revision, and only on its page. */
    val playingSearch: Pair<Slot, SlotSearch>?
        get() = searches.entries.firstOrNull { (slot, search) ->
            documents[slot]?.revision == search.revision && search.isShowingOn(page)
        }?.let { it.key to it.value }

    /**
     * Energy dashboard for the current main page. A rebuild keeps the previous one visible until
     * the payload for the new document arrives, so the charts are not torn down and drawn again.
     */
    val playingEnergyDashboard: SlotEnergyDashboard?
        get() {
            val onPage = energyDashboards[Slot.MAIN].orEmpty().filter { it.page == page }

            if (onPage.isEmpty()) return null

            val revision = documents[Slot.MAIN]?.revision

            return onPage.firstOrNull { it.revision == revision } ?: onPage.last()
        }

    /** Assist conversation for the current main page. Live lines are not part of this message. */
    val playingAssist: SlotAssistPage?
        get() {
            val onPage = assistPages[Slot.MAIN].orEmpty().filter { it.page == page }

            if (onPage.isEmpty()) return null

            val revision = documents[Slot.MAIN]?.revision

            return onPage.firstOrNull { it.revision == revision } ?: onPage.last()
        }

    /** The page to show after a new main document: the same one if it still exists, otherwise home. */
    val pageAfterNewDocument: Int get() = if (page < pageCount) page else homePage

    /** From a hidden page, a swipe goes to the nearest swipeable page in that direction. */
    val nextSwipePage: Int? get() = swipePages.firstOrNull { it > page }

    val previousSwipePage: Int? get() = swipePages.lastOrNull { it < page }

    fun withDocument(message: ServerMessage.Document, bytes: ByteArray): RemoteScreenState {
        val document = SlotDocument(
            revision = message.rev,
            bytes = bytes,
            predictions = message.predictions.toMutableMap(),
            textInputs = message.textInputs,
        )

        val (mergedValues, nextPending) = mergeIncoming(
            current = values,
            pending = pendingOptimistic,
            incoming = message.vars.associateBy(VarValue::name),
        )

        val updated = copy(
            documents = documents + (message.slot to document),
            values = mergedValues,
            pendingOptimistic = nextPending,
            videos = videos - message.slot,
            maps = maps - message.slot,
            searches = searches - message.slot,
            energyDashboards = retainedEnergyDashboards(message),
            assistPages = retainedAssistPages(message),
        )

        if (message.slot != Slot.MAIN) return updated

        val newPageCount = message.pageCount.coerceAtLeast(1)

        return updated.copy(
            navigationDrawer = message.navigationDrawer,
            homePage = message.homePage,
            wakePage = message.wakePage?.takeIf { it in 0 until newPageCount },
            homeSchedule = message.homeSchedule.filter { it.page in 0 until newPageCount }.sortedBy { it.minute },
            pageCount = newPageCount,
            swipePages = message.swipePages
                .filter { it in 0 until newPageCount }
                .sorted()
                .ifEmpty { (0 until newPageCount).toList() },
        )
    }

    fun withVars(message: ServerMessage.Vars): RemoteScreenState {
        if (message.predictions.isNotEmpty()) {
            for (document in documents.values) document.predictions.putAll(message.predictions)
        }

        val (mergedValues, nextPending) = mergeIncoming(
            current = values,
            pending = pendingOptimistic,
            incoming = message.vars.associateBy(VarValue::name),
        )

        return copy(values = mergedValues, pendingOptimistic = nextPending)
    }

    fun withCalendarDialog(message: ServerMessage.CalendarDialog): RemoteScreenState = when (message.mode) {
        CalendarDialogMode.CLOSE -> copy(calendarDialog = null)
        CalendarDialogMode.ERROR -> {
            val current = calendarDialog ?: CalendarDialogState(
                mode = CalendarDialogMode.CREATE,
                tileId = message.tileId,
            )

            copy(calendarDialog = current.copy(error = message.error, isMutating = false))
        }
        CalendarDialogMode.DELETE -> copy(
            calendarDialog = CalendarDialogState(
                mode = CalendarDialogMode.DELETE,
                tileId = message.tileId,
                event = message.event,
            ),
        )
        else -> copy(
            calendarDialog = CalendarDialogState(
                mode = CalendarDialogMode.CREATE,
                tileId = message.tileId,
                calendars = message.calendars,
                error = message.error,
            ),
        )
    }

    fun withCalendarMutating(isMutating: Boolean): RemoteScreenState {
        val current = calendarDialog ?: return this
        val error = if (isMutating) null else current.error

        return copy(calendarDialog = current.copy(isMutating = isMutating, error = error))
    }

    fun withTimeZone(timeZone: String?): RemoteScreenState =
        if (timeZone == null || timeZone == this.timeZone) this else copy(timeZone = timeZone)

    /** What a tap will change, applied before Home Assistant answers. Null when the tap predicts nothing. */
    fun withPrediction(slot: Slot, metadata: String): RemoteScreenState? {
        val predictedValues = documents[slot]?.predictions?.get(metadata) ?: return null
        val applied = predictedValues.associateBy(VarValue::name)
        val nowMs = System.currentTimeMillis()

        val pending = pendingOptimistic.toMutableMap()

        for ((name, value) in applied) {
            pending[name] = PendingOptimistic(
                expected = value,
                previous = values[name],
                sinceMs = nowMs,
            )
        }

        return copy(values = values + applied, pendingOptimistic = pending)
    }

    fun withBitmap(name: String, bitmap: Bitmap): RemoteScreenState = copy(
        bitmaps = bitmaps + (name to bitmap),
    )

    /** A video for a document that is no longer shown is dropped. */
    fun withVideo(slot: Slot, video: SlotVideo): RemoteScreenState =
        if (documents[slot]?.revision == video.revision) {
            copy(
                videos = videos + (slot to video),
            )
        } else {
            this
        }

    /** Forgets [video] once it stopped; a newer one the add-on sent for the slot stays. */
    fun withoutVideo(slot: Slot, video: SlotVideo): RemoteScreenState =
        if (videos[slot] == video) copy(videos = videos - slot) else this

    /** A map for a document that is no longer shown is dropped. */
    fun withMap(slot: Slot, map: SlotMap): RemoteScreenState =
        if (documents[slot]?.revision == map.revision) copy(maps = maps + (slot to map)) else this

    fun withSearch(slot: Slot, search: SlotSearch): RemoteScreenState =
        if (documents[slot]?.revision == search.revision) {
            copy(searches = searches + (slot to search))
        } else {
            this
        }

    fun withSearchResults(tileId: String, rows: List<MusicSearchRow>): RemoteScreenState {
        val entry = searches.entries.firstOrNull { it.value.tileId == tileId } ?: return this

        return copy(
            searches = searches + (entry.key to entry.value.copy(rows = rows)),
        )
    }

    fun withEnergyDashboard(slot: Slot, dashboard: SlotEnergyDashboard): RemoteScreenState {
        val documentRevision = documents[slot]?.revision
        val existing = energyDashboards[slot].orEmpty()
        val previous = existing.firstOrNull { it.page == dashboard.page }
        // Wrong rev, or same payload re-sent on every same-content refresh — keep what is showing.
        val shouldKeep = documentRevision != dashboard.revision || previous?.message == dashboard.message
        val forSlot = existing.filterNot { it.page == dashboard.page } + dashboard

        return if (shouldKeep) this else copy(energyDashboards = energyDashboards + (slot to forSlot))
    }

    fun withAssistPage(slot: Slot, assist: SlotAssistPage): RemoteScreenState {
        val documentRevision = documents[slot]?.revision
        val existing = assistPages[slot].orEmpty()
        val previous = existing.firstOrNull { it.page == assist.page }
        val shouldKeep = documentRevision != assist.revision || previous?.message == assist.message
        val forSlot = existing.filterNot { it.page == assist.page } + assist

        return if (shouldKeep) this else copy(assistPages = assistPages + (slot to forSlot))
    }

    fun withPage(index: Int): RemoteScreenState = copy(page = index.coerceIn(0, pageCount - 1))

    fun withLocalInt(name: String, value: Int): RemoteScreenState = copy(
        localInts = localInts + (name to value),
    )

    /** Header mic icons. Unchanged values keep the current document from being treated as new. */
    fun withAssistMic(isMuted: Boolean): RemoteScreenState {
        val mic = if (isMuted) AssistLayout.GONE else AssistLayout.VISIBLE
        val muted = if (isMuted) AssistLayout.VISIBLE else AssistLayout.GONE

        val unchanged = localInts[AssistLayout.MIC_VARIABLE] == mic &&
            localInts[AssistLayout.MUTED_VARIABLE] == muted

        return if (unchanged) {
            this
        } else {
            copy(
                localInts = localInts +
                    (AssistLayout.MIC_VARIABLE to mic) +
                    (AssistLayout.MUTED_VARIABLE to muted),
            )
        }
    }

    val isDrawerOpen: Boolean get() = localInts[DRAWER_VARIABLE] == 1

    /** The modal navigation drawer shut, as after choosing a page from it. */
    fun withDrawerClosed(): RemoteScreenState = if (isDrawerOpen) withLocalInt(DRAWER_VARIABLE, 0) else this

    /** The main document cannot be closed, only replaced or cleared. */
    fun closed(slot: Slot): RemoteScreenState =
        if (slot == Slot.MAIN) {
            this
        } else {
            copy(
                documents = documents - slot,
                videos = videos - slot,
                maps = maps - slot,
                searches = searches - slot,
                energyDashboards = energyDashboards - slot,
                assistPages = assistPages - slot,
            )
        }

    /** Hides every document and forgets the values, as when the screen must be paired again. */
    fun cleared(): RemoteScreenState =
        copy(
            documents = emptyMap(),
            values = emptyMap(),
            pendingOptimistic = emptyMap(),
            bitmaps = emptyMap(),
            videos = emptyMap(),
            maps = emptyMap(),
            searches = emptyMap(),
            energyDashboards = emptyMap(),
            assistPages = emptyMap(),
            localInts = emptyMap(),
            calendarDialog = null,
            navigationDrawer = null,
        )
}

/** A predicted value waiting for Home Assistant, with the pre-tap value used to detect stale echoes. */
data class PendingOptimistic(
    val expected: VarValue,
    val previous: VarValue?,
    val sinceMs: Long,
)

/** How long to ignore only the pre-tap value before accepting a corrective or failed resync. */
private const val STALE_GUARD_MS = 1_500L

/**
 * Merges [incoming] into [current]. The pre-tap value is ignored briefly so a stale push cannot snap
 * back; any other value (confirm, rounded setpoint, or failed-call resync after the guard) applies.
 */
private fun mergeIncoming(
    current: Map<String, VarValue>,
    pending: Map<String, PendingOptimistic>,
    incoming: Map<String, VarValue>,
    nowMs: Long = System.currentTimeMillis(),
): Pair<Map<String, VarValue>, Map<String, PendingOptimistic>> {
    if (pending.isEmpty()) {
        return (current + incoming) to pending
    }

    val nextPending = pending.toMutableMap()
    val merged = current.toMutableMap()

    for ((name, value) in incoming) {
        val held = nextPending[name]

        when {
            held == null -> merged[name] = value
            held.expected == value -> {
                merged[name] = value
                nextPending.remove(name)
            }
            held.previous == value && nowMs - held.sinceMs < STALE_GUARD_MS ->
                merged[name] = held.expected
            else -> {
                merged[name] = value
                nextPending.remove(name)
            }
        }
    }

    return merged to nextPending
}

/**
 * Keeps an Energy dashboard across a main-document rebuild when [message] still has that page.
 * A missing list is an older add-on: keep whatever is already showing.
 */
private fun RemoteScreenState.retainedEnergyDashboards(
    message: ServerMessage.Document,
): Map<Slot, List<SlotEnergyDashboard>> {
    val pages = message.energyPages

    val kept = when {
        message.slot != Slot.MAIN -> emptyList()
        pages == null -> energyDashboards[message.slot].orEmpty()
        else -> energyDashboards[message.slot].orEmpty().filter { it.page in pages }
    }

    return if (message.slot != Slot.MAIN || kept.isEmpty() && pages != null) {
        energyDashboards - message.slot
    } else {
        energyDashboards + (message.slot to kept)
    }
}

private fun RemoteScreenState.retainedAssistPages(
    message: ServerMessage.Document,
): Map<Slot, List<SlotAssistPage>> {
    val pages = message.assistPages

    val kept = when {
        message.slot != Slot.MAIN -> emptyList()
        pages == null -> assistPages[message.slot].orEmpty()
        else -> assistPages[message.slot].orEmpty().filter { it.page in pages }
    }

    return if (message.slot != Slot.MAIN || kept.isEmpty() && pages != null) {
        assistPages - message.slot
    } else {
        assistPages + (message.slot to kept)
    }
}

/** Native Assist page for [page] of document [revision]. The live line is not in [message]. */
data class SlotAssistPage(
    val revision: Int,
    val page: Int,
    val tileId: String,
    val message: ServerMessage.AssistPage,
)

/** Native Energy dashboard for [page] of document [revision]. */
data class SlotEnergyDashboard(
    val revision: Int,
    val page: Int,
    val tileId: String,
    val message: ServerMessage.EnergyDashboard,
)

/** The native calendar dialog the add-on asked the tablet to show. */
data class CalendarDialogState(
    val mode: String,
    val tileId: String,
    val calendars: List<CalendarChoice> = emptyList(),
    val event: CalendarDeleteTarget? = null,
    val error: String? = null,
    val isMutating: Boolean = false,
)

/** The home page at [minute] past midnight: the schedule's, or [RemoteScreenState.homePage] without one. */
fun RemoteScreenState.homePageAt(minute: Int): Int = homeSchedule.homeAt(minute = minute, fallback = homePage)
