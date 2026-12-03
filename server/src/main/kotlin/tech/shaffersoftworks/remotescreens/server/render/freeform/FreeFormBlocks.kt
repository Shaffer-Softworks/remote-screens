@file:Suppress("RestrictedApi")

package tech.shaffersoftworks.remotescreens.server.render.freeform

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ControlVerb
import tech.shaffersoftworks.remotescreens.server.render.DocContext
import tech.shaffersoftworks.remotescreens.server.render.EntityPresenter
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.bindEntity
import tech.shaffersoftworks.remotescreens.server.render.panels.calendar.calendarEvent
import tech.shaffersoftworks.remotescreens.server.render.panels.calendar.isToday
import tech.shaffersoftworks.remotescreens.server.render.panels.calendar.nextCalendarEvent
import tech.shaffersoftworks.remotescreens.server.render.panels.music.mediaPosition
import tech.shaffersoftworks.remotescreens.server.render.panels.music.mediaProgress
import tech.shaffersoftworks.remotescreens.server.render.panels.thermostat.thermostatPanel
import tech.shaffersoftworks.remotescreens.server.render.theme.Pastel
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.server.render.tiles.person.bindWhere
import tech.shaffersoftworks.remotescreens.server.render.tiles.person.photo
import tech.shaffersoftworks.remotescreens.server.render.tiles.TileBox
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureSource
import tech.shaffersoftworks.remotescreens.server.data.renderdata.PictureSlot
import androidx.compose.remote.creation.dsl.Modifier
import androidx.compose.remote.creation.dsl.RcColumnVerticalPositioning
import androidx.compose.remote.creation.dsl.RcContentScale
import androidx.compose.remote.creation.dsl.RcHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcRowHorizontalPositioning
import androidx.compose.remote.creation.dsl.RcTextAlign
import androidx.compose.remote.creation.dsl.RcVerticalPositioning
import androidx.compose.remote.creation.dsl.background
import androidx.compose.remote.creation.dsl.clip
import androidx.compose.remote.creation.dsl.fillMaxWidth
import androidx.compose.remote.creation.dsl.height
import androidx.compose.remote.creation.dsl.horizontalWeight
import androidx.compose.remote.creation.dsl.padding
import androidx.compose.remote.creation.dsl.size
import androidx.compose.remote.creation.dsl.width
import tech.shaffersoftworks.remotescreens.server.render.widgets.Type
import tech.shaffersoftworks.remotescreens.server.render.widgets.Weight
import tech.shaffersoftworks.remotescreens.server.render.widgets.spacer
import tech.shaffersoftworks.remotescreens.server.render.widgets.icon
import tech.shaffersoftworks.remotescreens.server.render.widgets.key
import tech.shaffersoftworks.remotescreens.server.render.widgets.label
import tech.shaffersoftworks.remotescreens.server.render.widgets.levelBar
import tech.shaffersoftworks.remotescreens.server.render.widgets.rounded
import tech.shaffersoftworks.remotescreens.server.render.widgets.withTapAction
import tech.shaffersoftworks.remotescreens.server.render.widgets.weatherStateIcon
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Node
import tech.shaffersoftworks.remotescreens.shared.Tile
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.time.ZoneId
import kotlin.math.roundToInt
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.shared.Verb

private object BlockMetrics {
    const val TIMER_KEY_H_DP = 52f
    const val TIMER_GAP_DP = 10f
    const val TIMER_KEY_CORNER_DIVISOR = 4f
    const val TIMER_ICON_SHARE = 0.4f
    const val TIMER_NATURAL_W = 320f
    const val TIMER_NATURAL_H = 56f
    const val TODO_ROW_H_DP = 44f
    const val TODO_GAP_DP = 6f
    const val TODO_DEFAULT_MAX = 8
    const val TODO_MAX = 20
    const val TODO_NATURAL_W = 280f
    const val TODO_ROW_NATURAL_H = 50f
    const val TODO_REFRESH_S = 60
    const val EVENT_ROW_H_DP = 56f
    const val EVENT_GAP_DP = 8f
    const val EVENT_DEFAULT_MAX = 3
    const val EVENT_MAX = 8
    const val EVENT_NATURAL_W = 280f
    const val MEDIA_H_DP = 112f
    const val MEDIA_ART_DP = 56f
    const val MEDIA_ART_CORNER_DP = 8f
    const val MEDIA_KEY_DP = 44f
    const val MEDIA_KEY_ICON_SHARE = 0.45f
    const val MEDIA_NATURAL_W = 420f
    const val MEDIA_BAR_H_DP = 10f
    const val MEDIA_PROGRESS_STEPS = 20
    const val MEDIA_VOLUME_STEPS = 10
    const val MEDIA_VOLUME_W_DP = 88f
    const val MEDIA_VOLUME_ICON_EXTRA_DP = 8f
    const val MEDIA_TIME_GAP_DP = 8f
    /** Spacers between pos, progress, dur, volume icon and volume bar. */
    const val MEDIA_BOTTOM_GAP_COUNT = 4
    const val MEDIA_ROW_GAP_DP = 6f
    const val MEDIA_PROGRESS_MIN_W_DP = 80f
    /** Reserved width beside the progress bar for elapsed/duration captions. */
    const val MEDIA_TIME_LABELS_W_DP = 80f
    const val MEDIA_VOLUME_PERCENT = 100
    const val MEDIA_SECONDS_PER_MINUTE = 60
    const val MEDIA_TIME_PAD = 2
    const val FORECAST_DAY_W_DP = 56f
    const val FORECAST_ICON_DP = 28f
    const val FORECAST_DEFAULT_DAYS = 5
    const val FORECAST_MAX_DAYS = 7
    const val FORECAST_NATURAL_H = 72f
    const val FORECAST_REFRESH_S = 1800
    const val PRESENCE_PHOTO_DP = 48f
    const val PRESENCE_GAP_DP = 12f
    const val PRESENCE_PAD_DP = 4f
    const val PRESENCE_NATURAL_H = 72f
    const val PRESENCE_NATURAL_W = 320f
    const val WEATHER_NATURAL_W = 360f
    const val WEATHER_NATURAL_H = 100f
    const val WEATHER_ICON_DP = 48f
    const val WEATHER_TEMP_SP = 48f
    const val WEATHER_TEMP_WEIGHT = 100f
    const val WEATHER_TUNE_DP = 28f
    const val WEATHER_GAP_DP = 12f
    const val WEATHER_PAD_DP = 12f
    const val WEATHER_CAPTION_SP = 13f
    const val WEATHER_CAPTION_GAP_DP = 8f
    const val NEXT_EVENT_NATURAL = 200f
    const val NEXT_EVENT_PAD_DP = 16f
    /** Day / time / title / meta — same hierarchy as the home-panel next-event block. */
    const val NEXT_EVENT_DAY_SP = 18f
    const val NEXT_EVENT_TIME_SP = 40f
    const val NEXT_EVENT_TITLE_SP = 16f
    const val NEXT_EVENT_META_SP = 13f
    const val NEXT_EVENT_TITLE_GAP_DP = 12f
    const val NEXT_EVENT_META_GAP_DP = 4f
    const val NEXT_EVENT_TIME_WEIGHT = 100f
    const val LED_DEFAULT_DP = 16f
    const val LED_MIN_DP = 8f
    const val LED_MAX_DP = 64f
    const val LED_CORNER_DIVISOR = 2f
    /** The size the RPI thermostat page was drawn for (ThermostatPanel BASE_W / BASE_H). */
    const val THERMOSTAT_NATURAL_W = 1280f
    const val THERMOSTAT_NATURAL_H = 650f
}

/** Natural size of a composite free-form block, for layout measurement. */
@Suppress("CyclomaticComplexMethod")
internal fun blockNatural(node: Node): Dims? = when (node.type) {
    "timerkeys" -> Dims(BlockMetrics.TIMER_NATURAL_W, BlockMetrics.TIMER_NATURAL_H)
    "todolist" -> {
        val max = node.props["max"]?.toIntOrNull()?.coerceIn(1, BlockMetrics.TODO_MAX)
            ?: BlockMetrics.TODO_DEFAULT_MAX

        Dims(BlockMetrics.TODO_NATURAL_W, max * BlockMetrics.TODO_ROW_NATURAL_H)
    }
    "events" -> {
        val max = node.props["max"]?.toIntOrNull()?.coerceIn(1, BlockMetrics.EVENT_MAX)
            ?: BlockMetrics.EVENT_DEFAULT_MAX

        Dims(
            BlockMetrics.EVENT_NATURAL_W,
            max * (BlockMetrics.EVENT_ROW_H_DP + BlockMetrics.EVENT_GAP_DP),
        )
    }
    "mediabar" -> Dims(BlockMetrics.MEDIA_NATURAL_W, BlockMetrics.MEDIA_H_DP)
    "forecast" -> {
        val days = node.props["days"]?.toIntOrNull()?.coerceIn(1, BlockMetrics.FORECAST_MAX_DAYS)
            ?: BlockMetrics.FORECAST_DEFAULT_DAYS

        Dims(days * BlockMetrics.FORECAST_DAY_W_DP, BlockMetrics.FORECAST_NATURAL_H)
    }
    "presence" -> Dims(BlockMetrics.PRESENCE_NATURAL_W, BlockMetrics.PRESENCE_NATURAL_H)
    "weather" -> Dims(BlockMetrics.WEATHER_NATURAL_W, BlockMetrics.WEATHER_NATURAL_H)
    "nextevent" -> Dims(BlockMetrics.NEXT_EVENT_NATURAL, BlockMetrics.NEXT_EVENT_NATURAL)
    "led" -> (node.props["size"]?.toFloatOrNull() ?: BlockMetrics.LED_DEFAULT_DP).let { Dims(
        it,
        it,
    ) }
    "thermostat" -> Dims(BlockMetrics.THERMOSTAT_NATURAL_W, BlockMetrics.THERMOSTAT_NATURAL_H)
    else -> null
}

/**
 * Draws one of the larger blocks in [self] dp: `timerkeys`, `todolist`, `events`, `mediabar`, `forecast`,
 * `presence`, `weather`, `nextevent`, `led` or `thermostat`. Any other `type` draws nothing.
 */
internal fun DocContext.blockNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    when (node.type) {
        "timerkeys" -> timerKeysNode(node = node, axis = axis, pages = pages)
        "todolist" -> todoListNode(node = node, self = self, axis = axis, pages = pages)
        "events" -> eventsNode(node = node, self = self, axis = axis, pages = pages)
        "mediabar" -> mediaBarNode(node = node, self = self, axis = axis, pages = pages)
        "forecast" -> forecastNode(node = node, self = self, axis = axis, pages = pages)
        "presence" -> presenceNode(node = node, self = self, axis = axis, pages = pages)
        "weather" -> weatherNowNode(node = node, self = self, axis = axis, pages = pages)
        "nextevent" -> nextEventNode(node = node, self = self, axis = axis, pages = pages)
        "led" -> ledNode(node = node, axis = axis, pages = pages)
        "thermostat" -> thermostatNode(node = node, self = self, axis = axis, pages = pages)
    }
}

/** Start / Pause / Cancel for a bound timer. */
private fun DocContext.timerKeysNode(node: Node, axis: Axis, pages: Pages) {
    val id = node.bind?.entityId

    if (id != null) bindEntity(id)

    val keyH = BlockMetrics.TIMER_KEY_H_DP

    rcScope.Row(styled(node = node, axis = axis, pages = pages), vertical = RcVerticalPositioning.Center) {
        val doc = this@timerKeysNode

        fun key(verb: String, word: String, icon: String) {
            val ref = id?.let { ActionRef(node.id, verb) }

            if (ref != null) {
                doc.key(
                    ref = ref,
                    text = word,
                    icon = icon,
                    heightDp = keyH,
                    modifier = Modifier.horizontalWeight(1f),
                )
            } else {
                Box(
                    modifier = Modifier.horizontalWeight(1f).size(doc.units.px(keyH), doc.units.px(keyH))
                        .clip(doc.rounded(keyH / BlockMetrics.TIMER_KEY_CORNER_DIVISOR))
                        .background(doc.role(Role.KEY)),
                    horizontal = RcHorizontalPositioning.Center,
                    vertical = RcVerticalPositioning.Center,
                ) {
                    doc.icon(name = icon, sizeDp = keyH * BlockMetrics.TIMER_ICON_SHARE, color = doc.role(Role.INK_DIM))
                }
            }
        }

        key(verb = "start", word = doc.i18n.t("ui.start"), icon = "play")
        Spacer(Modifier.width(doc.units.px(BlockMetrics.TIMER_GAP_DP)))
        key(verb = "pause", word = doc.i18n.t("ui.pause"), icon = "pause")
        Spacer(Modifier.width(doc.units.px(BlockMetrics.TIMER_GAP_DP)))
        key(verb = "cancel", word = doc.i18n.t("ui.cancel"), icon = "close")
    }
}

/** Open to-do items; a tap marks one complete. */
private fun DocContext.todoListNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val id = node.bind?.entityId

    val max = node.props["max"]?.toIntOrNull()?.coerceIn(1, BlockMetrics.TODO_MAX)
        ?: BlockMetrics.TODO_DEFAULT_MAX

    if (id != null) {
        bindEntity(id)
        rebuildWhenChanged(id) { data.todos[id].orEmpty().joinToString { item -> item.uid } }
        rebuildEvery(BlockMetrics.TODO_REFRESH_S)
    }

    val items = id?.let { data.todos[it].orEmpty().take(max) }.orEmpty()

    rcScope.Column(
        styled(node = node, axis = axis, pages = pages, base = measured(node = node, axis = axis, self = self))
    ) {
        val doc = this@todoListNode

        if (id == null || items.isEmpty()) {
            doc.label(text = doc.i18n.t("ui.no_todos"), sp = Type.BODY, color = doc.role(Role.INK_SOFT))
        } else {
            items.forEachIndexed { index, item ->
                if (index > 0) doc.spacer(BlockMetrics.TODO_GAP_DP)

                doc.key(
                    ref = ActionRef(tile = node.id, verb = "complete", arg = item.uid),
                    text = item.summary,
                    icon = "checkbox-blank-outline",
                    heightDp = BlockMetrics.TODO_ROW_H_DP,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Upcoming events from the bound calendar and/or a comma-separated `calendars` prop. */
private fun DocContext.eventsNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val max = node.props["max"]?.toIntOrNull()?.coerceIn(1, BlockMetrics.EVENT_MAX)
        ?: BlockMetrics.EVENT_DEFAULT_MAX

    val calendars = listedEntities(node = node, prop = "calendars", domain = Domain.CALENDAR)

    val zone = runCatching { ZoneId.of(
        homeAssistantConfig.timeZone,
    ) }.getOrDefault(ZoneId.of("UTC"))

    for (calendarId in calendars) {
        bindEntity(calendarId)

        rebuildWhenChanged(calendarId) { s ->
            listOf(s?.calendar?.message, s?.calendar?.startTime, s?.calendar?.allDay).joinToString("|")
        }
    }

    val events = calendars.mapNotNull { calendarId ->
        states[calendarId]?.let { entityState -> calendarEvent(
            entityState,
            zone,
        )?.let { calendarId to it } }
    }.sortedBy { it.second.start }.take(max)

    rcScope.Column(
        styled(node = node, axis = axis, pages = pages, base = measured(node = node, axis = axis, self = self))
    ) {
        val doc = this@eventsNode

        if (events.isEmpty()) {
            doc.label(text = doc.i18n.t("ui.no_events"), sp = Type.BODY, color = doc.role(Role.INK_SOFT))
        } else {
            events.forEachIndexed { index, (calendarId, event) ->
                if (index > 0) doc.spacer(BlockMetrics.EVENT_GAP_DP)

                val whenText = when {
                    event.allDay && isToday(event, zone) ->
                        doc.i18n.t("ui.today") + " · " + doc.i18n.t("ui.all_day")
                    event.allDay -> doc.i18n.fullWeekday(
                        event.start,
                    ) + " · " + doc.i18n.t("ui.all_day")
                    isToday(
                        event,
                        zone,
                    ) -> doc.i18n.t("ui.today") + " · " + doc.i18n.time(event.start)
                    else -> doc.i18n.fullWeekday(event.start) + " · " + doc.i18n.time(event.start)
                }

                Column(doc.withTapAction(Modifier.fillMaxWidth(), ActionRef("e:$calendarId", Verb.CARD))) {
                    doc.label(
                        text = event.title,
                        sp = Type.BODY,
                        color = doc.role(Role.INK),
                        weight = Weight.SEMI_BOLD,
                        lines = 1,
                    )

                    doc.label(text = whenText, sp = Type.CAPTION, color = doc.role(Role.INK_SOFT))
                }
            }
        }
    }
}

/** Album art, title/artist, transport, track progress/time, and volume for a media player. */
@Suppress("LongMethod")
private fun DocContext.mediaBarNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val id = node.bind?.entityId

    if (id != null) bindMediaBar(node, id)

    val art = BlockMetrics.MEDIA_ART_DP
    val key = BlockMetrics.MEDIA_KEY_DP
    val openCard = node.props["openCard"] != Tile.OPTION_FALSE
    val ink = role(Role.INK)
    val soft = role(Role.INK_SOFT)

    rcScope.Column(
        styled(node = node, axis = axis, pages = pages, base = measured(node = node, axis = axis, self = self)),
        vertical = RcColumnVerticalPositioning.Center,
    ) {
        val doc = this@mediaBarNode

        if (id == null) {
            doc.label(text = "—", sp = Type.BODY, color = soft)

            return@Column
        }

        Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
            val infoTap = if (openCard) ActionRef("e:$id", Verb.CARD) else null

            Row(
                doc.withTapAction(Modifier.horizontalWeight(1f), infoTap),
                vertical = RcVerticalPositioning.Center,
            ) {
                val px = doc.units.px(art).toInt()

                doc.requestPicture(
                    PictureSlot(
                        name = "art.$id.${node.id}",
                        source = PictureSource.Attribute.entityPicture(id),
                        widthPx = px,
                        heightPx = px,
                        refreshSeconds = 0,
                    ),
                )

                Image(
                    image = doc.image(name = "art.$id.${node.id}", width = px, height = px),
                    modifier = Modifier.size(doc.units.px(art), doc.units.px(art))
                        .clip(doc.rounded(BlockMetrics.MEDIA_ART_CORNER_DP)),
                    contentScale = RcContentScale.Crop,
                )

                Spacer(Modifier.width(doc.units.px(BlockMetrics.PRESENCE_GAP_DP)))

                Column(Modifier.horizontalWeight(1f)) {
                    doc.label(
                        text = doc.text(Vars.entity(id, "title")),
                        sp = Type.BODY,
                        color = ink,
                        weight = Weight.SEMI_BOLD,
                        lines = 1,
                    )

                    doc.label(
                        text = doc.text(Vars.entity(id, "artist")),
                        sp = Type.CAPTION,
                        color = soft,
                        lines = 1,
                    )
                }
            }

            doc.key(
                ref = ActionRef(node.id, "previous"),
                icon = "skip-previous",
                heightDp = key,
                widthDp = key,
                round = true,
            )

            Box(
                modifier = doc.withTapAction(
                    Modifier.size(doc.units.px(key), doc.units.px(key))
                        .clip(doc.rounded(key / 2f)).background(doc.role(Role.KEY_ON)),
                    ActionRef(node.id, "play_pause"),
                ),
                horizontal = RcHorizontalPositioning.Center,
                vertical = RcVerticalPositioning.Center,
            ) {
                val iconDp = key * BlockMetrics.MEDIA_KEY_ICON_SHARE

                doc.icon(
                    name = "pause",
                    sizeDp = iconDp,
                    color = doc.role(Role.KEY_ON_INK),
                    visible = doc.int(Vars.entity(id, "playing")),
                )

                doc.icon(
                    name = "play",
                    sizeDp = iconDp,
                    color = doc.role(Role.KEY_ON_INK),
                    visible = doc.int(Vars.entity(id, "notplaying")),
                )
            }

            doc.key(
                ref = ActionRef(node.id, "next"),
                icon = "skip-next",
                heightDp = key,
                widthDp = key,
                round = true,
            )
        }

        Spacer(Modifier.height(doc.units.px(BlockMetrics.MEDIA_ROW_GAP_DP)))

        Row(Modifier.fillMaxWidth(), vertical = RcVerticalPositioning.Center) {
            doc.label(text = doc.text(Vars.entity(id, "pos")), sp = Type.CAPTION, color = soft)
            Spacer(Modifier.width(doc.units.px(BlockMetrics.MEDIA_TIME_GAP_DP)))

            val progressW = (
                self.w - node.style.padX - BlockMetrics.MEDIA_VOLUME_W_DP -
                    BlockMetrics.MEDIA_TIME_GAP_DP * BlockMetrics.MEDIA_BOTTOM_GAP_COUNT -
                    BlockMetrics.MEDIA_TIME_LABELS_W_DP
                ).coerceAtLeast(BlockMetrics.MEDIA_PROGRESS_MIN_W_DP)

            doc.levelBar(
                level = doc.float(Vars.entity(id, "progress")),
                widthDp = progressW,
                heightDp = BlockMetrics.MEDIA_BAR_H_DP,
                fill = doc.role(Role.ACCENT),
                track = doc.role(Role.TRACK),
                steps = BlockMetrics.MEDIA_PROGRESS_STEPS,
            ) { step ->
                ActionRef(
                    tile = node.id,
                    verb = "seek",
                    arg = (
                        (doc.states[id]?.mediaPlayer?.mediaDuration ?: 0.0) *
                            step / BlockMetrics.MEDIA_PROGRESS_STEPS
                        ).roundToInt().toString(),
                )
            }

            Spacer(Modifier.width(doc.units.px(BlockMetrics.MEDIA_TIME_GAP_DP)))
            doc.label(text = doc.text(Vars.entity(id, "dur")), sp = Type.CAPTION, color = soft)
            Spacer(Modifier.width(doc.units.px(BlockMetrics.MEDIA_TIME_GAP_DP)))

            doc.icon(
                name = "volume-high",
                sizeDp = BlockMetrics.MEDIA_BAR_H_DP + BlockMetrics.MEDIA_VOLUME_ICON_EXTRA_DP,
                color = ink,
            )

            Spacer(Modifier.width(doc.units.px(BlockMetrics.MEDIA_TIME_GAP_DP)))

            doc.levelBar(
                level = doc.float(Vars.entity(id, Vars.KEY_LEVEL)),
                widthDp = BlockMetrics.MEDIA_VOLUME_W_DP,
                heightDp = BlockMetrics.MEDIA_BAR_H_DP,
                fill = doc.role(Role.ACCENT),
                track = doc.role(Role.TRACK),
                steps = BlockMetrics.MEDIA_VOLUME_STEPS,
            ) { step ->
                ActionRef(
                    tile = node.id,
                    verb = ControlVerb.VOLUME,
                    arg = (step * BlockMetrics.MEDIA_VOLUME_PERCENT / BlockMetrics.MEDIA_VOLUME_STEPS)
                        .toString(),
                )
            }
        }
    }
}

private fun DocContext.bindMediaBar(node: Node, id: String) {
    bindEntity(id)

    bindValues(id) { states ->
        val entityState = states[id]

        val artist = listOfNotNull(
            entityState?.mediaPlayer?.mediaArtist,
            entityState?.mediaPlayer?.mediaAlbumName,
        ).joinToString(
            " · ",
        ).ifEmpty { i18n.state(Domain.MEDIA_PLAYER.value, entityState?.state ?: MediaPlayerState.OFF.wire) }

        val playing = entityState?.mediaPlayerState == MediaPlayerState.PLAYING
        val duration = entityState?.mediaPlayer?.mediaDuration
        val position = entityState.mediaPosition()
        val progress = mediaProgress(position, duration)

        listOf(
            VarValue.string(
                Vars.entity(id, "title"),
                entityState?.mediaPlayer?.mediaTitle ?: entityState?.name.orEmpty(),
            ),
            VarValue.string(Vars.entity(id, "artist"), artist),
            VarValue.int(Vars.entity(id, "playing"), if (playing) Vars.VISIBLE else Vars.GONE),
            VarValue.int(Vars.entity(id, "notplaying"), if (playing) Vars.GONE else Vars.VISIBLE),
            VarValue.string(Vars.entity(id, "pos"), position?.let(::formatMediaTime) ?: "—"),
            VarValue.string(Vars.entity(id, "dur"), duration?.let(::formatMediaTime) ?: "—"),
            VarValue.float(Vars.entity(id, "progress"), progress),
            VarValue.float(
                Vars.entity(id, Vars.KEY_LEVEL),
                EntityPresenter.entityView(entityState, i18n).level ?: 0f,
            ),
        )
    }

    registerPrediction(ActionRef(node.id, "play_pause"), id)
    registerPrediction(ActionRef(node.id, ControlVerb.VOLUME), id)
    registerPrediction(ActionRef(node.id, "seek"), id)
    // Progress and metadata are variables from entity state; a timed full rebuild only flashed the home page.
}

private fun formatMediaTime(seconds: Double): String {
    val total = seconds.roundToInt().coerceAtLeast(0)
    val minutes = total / BlockMetrics.MEDIA_SECONDS_PER_MINUTE
    val remainder = total % BlockMetrics.MEDIA_SECONDS_PER_MINUTE

    return "$minutes:${remainder.toString().padStart(BlockMetrics.MEDIA_TIME_PAD, '0')}"
}

/** Daily forecast chips for a weather entity. */
private fun DocContext.forecastNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val id = node.bind?.entityId

    val days = node.props["days"]?.toIntOrNull()?.coerceIn(1, BlockMetrics.FORECAST_MAX_DAYS)
        ?: BlockMetrics.FORECAST_DEFAULT_DAYS

    if (id != null) {
        bindEntity(id)
        rebuildWhenChanged(id) { it?.state.orEmpty() }
        rebuildEvery(BlockMetrics.FORECAST_REFRESH_S)
    }

    val forecast = id?.let { data.forecasts[it].orEmpty().take(days) }.orEmpty()

    val zone = runCatching { ZoneId.of(
        homeAssistantConfig.timeZone,
    ) }.getOrDefault(ZoneId.of("UTC"))

    val dayInk = node.props["ink"]?.let { colorForKey(it) } ?: role(Role.INK_SOFT)
    val tempInk = node.props["color"]?.let { colorForKey(it) } ?: role(Role.INK)

    rcScope.Row(
        modifier = styled(
            node = node,
            axis = axis,
            pages = pages,
            base = measured(node = node, axis = axis, self = self)
        ),
        horizontal = RcRowHorizontalPositioning.SpaceBetween,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@forecastNode

        if (forecast.isEmpty()) {
            doc.label(text = "—", sp = Type.BODY, color = dayInk)
        } else {
            for (day in forecast) {
                Column(
                    Modifier.width(doc.units.px(BlockMetrics.FORECAST_DAY_W_DP)),
                    horizontal = RcHorizontalPositioning.Center,
                ) {
                    doc.label(
                        text = doc.i18n.weekday(day.time.withZoneSameInstant(zone)),
                        sp = Type.CAPTION,
                        color = dayInk,
                        align = RcTextAlign.Center,
                    )

                    doc.weatherStateIcon(
                        condition = day.condition,
                        sizeDp = BlockMetrics.FORECAST_ICON_DP,
                        fallbackColor = tempInk,
                    )

                    doc.label(
                        text = listOfNotNull(
                            day.high?.let { "${it.roundToInt()}°" },
                            day.low?.let { "${it.roundToInt()}°" },
                        ).joinToString(" "),
                        sp = Type.CAPTION,
                        color = tempInk,
                        align = RcTextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Person chips: photo, name, HOME/AWAY. `people` lists entity ids; otherwise every person. */
private fun DocContext.presenceNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val people = listedEntities(node = node, prop = "people", domain = Domain.PERSON)
    val photo = BlockMetrics.PRESENCE_PHOTO_DP
    val ink = node.props["ink"]?.let { colorForKey(it) } ?: role(Role.INK)
    val where = node.props["color"]?.let { colorForKey(it) } ?: role(Role.ACCENT_SOFT)
    val empty = node.props["ink"]?.let { colorForKey(it) } ?: role(Role.INK_DIM)

    rcScope.Row(
        modifier = styled(
            node = node,
            axis = axis,
            pages = pages,
            base = measured(node = node, axis = axis, self = self)
        ),
        horizontal = RcRowHorizontalPositioning.SpaceEvenly,
        vertical = RcVerticalPositioning.Center,
    ) {
        val doc = this@presenceNode

        if (people.isEmpty()) {
            doc.label(text = "—", sp = Type.BODY, color = empty)
        } else {
            for (personId in people) {
                doc.bindEntity(personId)
                doc.bindWhere(Vars.tile(node.id, "where.$personId"), personId)

                Row(
                    doc.withTapAction(
                        Modifier.padding(doc.units.px(BlockMetrics.PRESENCE_PAD_DP)),
                        ActionRef("e:$personId", Verb.CARD),
                    ),
                    vertical = RcVerticalPositioning.Center,
                ) {
                    doc.photo(
                        entityState = doc.states[personId],
                        entityId = personId,
                        slot = "presence.${node.id}.$personId",
                        sizeDp = photo,
                        ink = ink,
                    )

                    Spacer(Modifier.width(doc.units.px(BlockMetrics.PRESENCE_GAP_DP)))

                    Column {
                        doc.label(
                            text = doc.text(Vars.entity(personId, Vars.KEY_NAME)),
                            sp = Type.BODY,
                            color = ink,
                            weight = Weight.SEMI_BOLD,
                            lines = 1,
                        )

                        doc.label(
                            text = doc.text(Vars.tile(node.id, "where.$personId")),
                            sp = Type.CAPTION,
                            color = where,
                        )
                    }
                }
            }
        }
    }
}

/** Current weather: left-stacked caption, then icon + large temp + tune (RPI home style). */
private fun DocContext.weatherNowNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val id = node.bind?.entityId
    val ink = node.props["ink"]?.let { colorForKey(it) } ?: role(Role.INK)

    val caption = node.props["text"]?.takeIf { it.isNotBlank() }
        ?: i18n.t("ui.temperature_outside_now")

    if (id != null) bindWeatherNow(node, id)

    val cardRef = id?.let { ActionRef("e:$it", Verb.CARD) }

    rcScope.Column(
        withTapAction(
            styled(node = node, axis = axis, pages = pages, base = measured(node = node, axis = axis, self = self))
                .padding(units.px(BlockMetrics.WEATHER_PAD_DP)),
            cardRef,
        ),
    ) {
        val doc = this@weatherNowNode

        doc.label(
            text = caption.uppercase(doc.i18n.locale),
            sp = BlockMetrics.WEATHER_CAPTION_SP,
            color = ink,
        )

        Spacer(Modifier.height(doc.units.px(BlockMetrics.WEATHER_CAPTION_GAP_DP)))

        Row(vertical = RcVerticalPositioning.Center) {
            val condition = id?.let { doc.states[it]?.state }.orEmpty()

            doc.weatherStateIcon(
                condition = condition,
                sizeDp = BlockMetrics.WEATHER_ICON_DP,
                fallbackColor = ink,
            )

            Spacer(Modifier.width(doc.units.px(BlockMetrics.WEATHER_GAP_DP)))

            if (id != null) {
                doc.label(
                    text = doc.text(Vars.tile(node.id, "temp")),
                    sp = BlockMetrics.WEATHER_TEMP_SP,
                    color = ink,
                    weight = BlockMetrics.WEATHER_TEMP_WEIGHT,
                )
            } else {
                doc.label(
                    text = "—",
                    sp = BlockMetrics.WEATHER_TEMP_SP,
                    color = ink,
                    weight = BlockMetrics.WEATHER_TEMP_WEIGHT,
                )
            }

            if (id != null) {
                Spacer(Modifier.horizontalWeight(1f))
                doc.icon(name = "tune", sizeDp = BlockMetrics.WEATHER_TUNE_DP, color = ink)
            }
        }
    }
}

private fun DocContext.bindWeatherNow(node: Node, id: String) {
    bindEntity(id)

    // The condition icon is drawn into the document. The temperature is a variable.
    rebuildWhenChanged(id) { s -> s?.state.orEmpty() }

    bindValues(id) { states ->
        val entityState = states[id]
        val temp = entityState?.weather?.temperature
        val unit = entityState?.weather?.temperatureUnit.orEmpty().replace("°", "")

        listOf(
            VarValue.string(
                Vars.tile(node.id, "temp"),
                if (temp != null) "${i18n.number(temp, 0)}$unit" else "—",
            ),
        )
    }
}

/** Next calendar event card: left-stacked day, large time, title, calendar · location (RPI home style). */
private fun DocContext.nextEventNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val calendars = listedEntities(node = node, prop = "calendars", domain = Domain.CALENDAR)

    val zone = runCatching { ZoneId.of(
        homeAssistantConfig.timeZone,
    ) }.getOrDefault(ZoneId.of("UTC"))

    // Day defaults to soft ink so it reads on teal fills; override with `color` for accent-on-page.
    val dayColor = node.props["color"]?.let { colorForKey(it) } ?: role(Role.INK_SOFT)
    val ink = node.props["ink"]?.let { colorForKey(it) } ?: role(Role.INK)
    val metaInk = node.props["ink"]?.let { colorForKey(it) } ?: role(Role.INK_SOFT)
    val calendarId = bindNextEventLeaf(node = node, calendars = calendars, zone = zone)
    val cardRef = calendarId?.let { ActionRef("e:$it", Verb.CARD) }

    rcScope.Column(
        withTapAction(
            styled(node = node, axis = axis, pages = pages, base = measured(node = node, axis = axis, self = self))
                .padding(units.px(BlockMetrics.NEXT_EVENT_PAD_DP)),
            cardRef,
        ),
    ) {
        val doc = this@nextEventNode

        doc.label(
            text = doc.text(Vars.tile(node.id, "ev.day")),
            sp = BlockMetrics.NEXT_EVENT_DAY_SP,
            color = dayColor,
            weight = Weight.LIGHT,
        )

        doc.label(
            text = doc.text(Vars.tile(node.id, "ev.time")),
            sp = BlockMetrics.NEXT_EVENT_TIME_SP,
            color = ink,
            weight = BlockMetrics.NEXT_EVENT_TIME_WEIGHT,
        )

        Spacer(Modifier.height(doc.units.px(BlockMetrics.NEXT_EVENT_TITLE_GAP_DP)))

        doc.label(
            text = doc.text(Vars.tile(node.id, "ev.title")),
            sp = BlockMetrics.NEXT_EVENT_TITLE_SP,
            color = ink,
            lines = 2,
        )

        Spacer(Modifier.height(doc.units.px(BlockMetrics.NEXT_EVENT_META_GAP_DP)))

        doc.label(
            text = doc.text(Vars.tile(node.id, "ev.meta")),
            sp = BlockMetrics.NEXT_EVENT_META_SP,
            color = metaInk,
        )
    }
}

private fun DocContext.bindNextEventLeaf(
    node: Node,
    calendars: List<String>,
    zone: ZoneId,
): String? {
    for (calendarId in calendars) {
        bindEntity(calendarId)

        rebuildWhenChanged(calendarId) { s ->
            listOf(s?.calendar?.message, s?.calendar?.startTime, s?.calendar?.allDay).joinToString("|")
        }
    }

    val event = nextCalendarEvent(calendars = calendars, states = states, zone = zone)

    val calendarId = calendars.firstOrNull { id ->
        states[id]?.let { calendarEvent(it, zone) }
            ?.let { it.start == event?.start && it.title == event.title } == true
    } ?: calendars.firstOrNull()

    bindValues(calendarId) { statesMap ->
        val next = nextCalendarEvent(calendars = calendars, states = statesMap, zone = zone)

        val day = when {
            next == null -> "—"
            isToday(next, zone) -> i18n.t("ui.today")
            else -> i18n.fullWeekday(next.start)
        }

        val time = when {
            next == null -> "—"
            next.allDay -> i18n.t("ui.all_day")
            else -> i18n.time(next.start)
        }

        val meta = listOfNotNull(
            next?.calendar?.takeIf { it.isNotBlank() },
            next?.location?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")

        listOf(
            VarValue.string(Vars.tile(node.id, "ev.day"), day),
            VarValue.string(Vars.tile(node.id, "ev.time"), time),
            VarValue.string(
                Vars.tile(node.id, "ev.title"),
                next?.title ?: i18n.t("ui.no_events"),
            ),
            VarValue.string(Vars.tile(node.id, "ev.meta"), meta),
        )
    }

    return calendarId
}

/**
 * The RPI thermostat page as a free-form leaf: current temp and humidity, the dial with +/−, Heat/Cool modes and
 * Fan mode — the same drawing as a full climate tile ([thermostatPanel]).
 */
private fun DocContext.thermostatNode(node: Node, self: Dims, axis: Axis, pages: Pages) {
    val entityId = node.bind?.entityId
    val contentW = (self.w - node.style.padX).coerceAtLeast(0f)
    val contentH = (self.h - node.style.padY).coerceAtLeast(0f)

    val modifier = styled(
        node = node,
        axis = axis,
        pages = pages,
        base = measured(node = node, axis = axis, self = self)
    )

    if (entityId == null) {
        rcScope.Box(
            modifier = modifier.background(role(Role.PAGE)),
            horizontal = RcHorizontalPositioning.Center,
            vertical = RcVerticalPositioning.Center,
        ) {
            this@thermostatNode.label(text = "—", sp = Type.BODY, color = this@thermostatNode.role(Role.INK_DIM))
        }

        return
    }

    rcScope.Box(modifier) {
        this@thermostatNode.thermostatPanel(
            Tile(id = node.id, entityId = entityId, full = true),
            TileBox(x = 0f, y = 0f, w = contentW, h = contentH, cols = 1, rows = 1, full = true),
        )
    }
}

/** A small on/off LED for a bound entity. */
private fun DocContext.ledNode(node: Node, axis: Axis, pages: Pages) {
    val id = node.bind?.entityId

    val sizeDp = node.props["size"]?.toFloatOrNull()
        ?.coerceIn(BlockMetrics.LED_MIN_DP, BlockMetrics.LED_MAX_DP)
        ?: BlockMetrics.LED_DEFAULT_DP

    val onColor = node.props["color"]?.let { accent(it, Pastel.TEAL) } ?: Pastel.TEAL.argb

    if (id != null) {
        bindEntity(id)

        bindValues(id) { states ->
            val on = EntityPresenter.entityView(states[id], i18n).on

            listOf(
                VarValue.color(
                    Vars.tile(node.id, Vars.KEY_BG),
                    if (on) onColor else Role.INK_DIM.argb,
                ),
            )
        }
    }

    val bg = if (id != null) color(Vars.tile(node.id, Vars.KEY_BG)) else role(Role.INK_DIM)

    rcScope.Box(
        styled(node = node, axis = axis, pages = pages)
            .size(units.px(sizeDp), units.px(sizeDp))
            .clip(rounded(sizeDp / BlockMetrics.LED_CORNER_DIVISOR))
            .background(bg),
    )
}

/** Entity ids from [prop] (comma-separated), else the bound entity, else every entity of [domain]. */
private fun DocContext.listedEntities(node: Node, prop: String, domain: Domain): List<String> {
    val fromProp = node.props[prop]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
    val bound = node.bind?.entityId?.takeIf(domain::owns)?.let { listOf(it) }

    return when {
        !fromProp.isNullOrEmpty() -> fromProp
        bound != null -> bound
        else -> states.keys.filter(domain::owns).sorted()
    }
}
