package tech.shaffersoftworks.remotescreens.server.player.action

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.FireEvent
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerPlayMedia
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerVolumeStep
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceRef
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.data.renderdata.AGENDA_FIELD_SEPARATOR
import tech.shaffersoftworks.remotescreens.server.data.renderdata.AgendaCopy
import tech.shaffersoftworks.remotescreens.server.data.renderdata.AgendaSnapshot
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.CardType
import tech.shaffersoftworks.remotescreens.shared.TileKind
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.ALARM_PIN_LENGTH
import tech.shaffersoftworks.remotescreens.server.render.HaRenderFlags
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.alarmDotVar
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.isAlarmPage
import tech.shaffersoftworks.remotescreens.server.render.panels.thermostat.FAN_NEXT
import tech.shaffersoftworks.remotescreens.server.render.panels.thermostat.nextFanMode
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.Verb
import tech.shaffersoftworks.remotescreens.shared.CalendarDialogMode
import tech.shaffersoftworks.remotescreens.shared.ActionSpec
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.PredictSpec
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TapType
import tech.shaffersoftworks.remotescreens.shared.TypeSpec
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.LockState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.SwitchState

private const val MAX_CODE_LENGTH = 12
private const val ENTITY_TILE_PREFIX = "e:"

/**
 * Turns a tap on a document into a Home Assistant service call, and predicts the state it will lead to.
 *
 * The tap flow:
 * 1. The player sends the tapped key's [ActionRef] (tile, verb, arg) with the document's slot and revision.
 *    `PlayerSession.handleAction` drops taps on an old revision, handles `alert` and local verbs (`_`/`close`)
 *    itself, and passes the rest to [dispatch].
 * 2. [dispatch] resolves the target: `e:<entity_id>` for a card, else a tile on the screen. `card` chrome taps and
 *    unknown tiles are ignored. A plain `toggle` becomes `lock`/`unlock` on a lock, or `open_tilt`/`close_tilt` on a
 *    tilt-only blind.
 * 3. The verb is decoded once with [Verb.fromWire]. `dispatchTap` routes a [Verb] with a `when` that lists every
 *    entry:
 *    - `card` opens the entity's card; `run` runs the tile's own action; `favourite` and `event`
 *    - `code_digit`, `code_back`, `code_clear` edit the typed alarm code
 *    - `alarm_*`, `lights_*`, `blinds_room`, `cameras_select`, `security_section`, `vacuum_*` and `energy_dash_*`
 *      change a page's UI state
 *    - `intercom_call`, `intercom_hangup`, `intercom_mute`
 *    - the music verbs `browse_type`, `listen_mode`, `primary_tab`, `load_more`, `clear_queue`, `play_uri`,
 *      `enqueue_uri`, `volume_up`, `volume_down`
 *    - `calendar_create` and `calendar_delete`
 *    - `dismiss` and `button` on the alert, which `PlayerSession` answers first, are ignored here
 *    A string that is not a [Verb] is looked up in the domain's catalogue actions (`toggle`, `brightness`,
 *    `position`, `preset`, ...). It calls that service, asking for a second tap first when the action wants
 *    confirming, and sends a typed code with it. A string that is neither is logged and ignored, with no call.
 * 4. The result is a [TapOutcome]. `PlayerSession.applyTapOutcome` shows feedback (confirm prompt, code, failure
 *    toast), changes documents (open a card, rebuild), or hands it to a feature (calendar, alarm, intercom).
 *
 * A failing call becomes [TapOutcome.Failed] rather than ending the session.
 *
 * See docs/SERVER.md for the tap flow.
 */
class ActionRouter(
    private val homeAssistant: HomeAssistant,
    private val i18n: () -> I18n,
    private val renderData: RenderDataRepository? = null,
) {
    private val logger = LoggerFactory.getLogger(ActionRouter::class.java)
    private val alarmActions = AlarmActions(homeAssistant = homeAssistant, i18n = i18n, renderData = renderData)
    private val lightsActions = LightsActions(homeAssistant, renderData)
    private val panelUiActions = PanelUiActions(homeAssistant, renderData)
    private val energyDashboardActions = EnergyDashboardActions(renderData)

    /** The tile or entity [ref] names, or null for a card chrome tap and for a tile that is not on [screen]. */
    fun resolveTapTarget(
        ref: ActionRef,
        screen: Screen?,
    ): TapTarget? = when {
        ref.tile.startsWith(ENTITY_TILE_PREFIX) -> {
            val entityId = ref.tile.removePrefix(ENTITY_TILE_PREFIX)

            TapTarget(
                tileId = ref.tile,
                entityId = entityId,
                kind = EntityId(entityId).domain.value,
                tile = null,
            )
        }
        ref.tile == CardRenderer.TILE -> null
        else -> screen?.pages
            ?.flatMap { it.allTiles() }
            ?.firstOrNull { it.id == ref.tile }
            ?.let { tile ->
                TapTarget(
                    tileId = tile.id,
                    entityId = tile.entityId,
                    kind = tile.effectiveKind(),
                    tile = tile,
                )
            }
    }

    /**
     * Turns [ref] into a tap outcome. A failure is returned to the tablet instead of ending the session.
     */
    @Suppress("TooGenericExceptionCaught")
    suspend fun dispatch(
        ref: ActionRef,
        screen: Screen?,
        memory: TapMemory,
        nowMs: Long = System.currentTimeMillis(),
    ): TapOutcome {
        memory.clearCaughtUp(states = homeAssistant.states.value, nowMs = nowMs)

        val target = resolveTapTarget(ref, screen) ?: return TapOutcome.Ignored
        val live = target.entityId?.let { homeAssistant.states.value[it] }
        val entity = live?.let(memory::apply)
        val verb = resolveVerb(verb = ref.verb, target = target, entity = entity)

        val tap = TapDispatch(
            verb = verb,
            ref = ref,
            target = target,
            entity = entity,
            memory = memory,
            nowMs = nowMs,
        )

        return try {
            when (val routed = Verb.fromWire(verb)) {
                // Not one of the add-on's own verbs: a catalogue action name, called as that entity's service.
                null -> callService(tap)
                else -> dispatchTap(verb = routed, tap = tap)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (e: Exception) {
            logger.warn("Action {} failed: {}", ref.encode(), e.message)
            TapOutcome.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    private data class TapDispatch(
        val verb: String,
        val ref: ActionRef,
        val target: TapTarget,
        val entity: EntityState?,
        val memory: TapMemory,
        val nowMs: Long,
    )

    private data class MusicVerb(
        val verb: Verb,
        val ref: ActionRef,
        val target: TapTarget,
        val tileId: String,
        val entityId: String,
        val repo: RenderDataRepository,
    )

    /** Routes one of the add-on's own verbs. Every [Verb] is listed, so a new one cannot be left out. */
    private suspend fun dispatchTap(verb: Verb, tap: TapDispatch): TapOutcome {
        val ref = tap.ref
        val target = tap.target
        val memory = tap.memory

        return when (verb) {
            Verb.CARD -> TapOutcome.Card(
                entityId = target.entityId,
                kind = if (ref.arg == CardType.HISTORY.wire) CardType.HISTORY.wire else target.kind,
                accent = target.tile?.color,
            )
            Verb.RUN -> runTileAction(ref, target)
            Verb.FAVOURITE -> playFavourite(target)
            Verb.EVENT -> fireEvent(ref.arg, target)
            Verb.CODE_DIGIT, Verb.CODE_BACK, Verb.CODE_CLEAR -> typeCode(
                verb = verb,
                arg = ref.arg,
                target = target,
                memory = memory,
            )
            Verb.ALARM_ARM, Verb.ALARM_ZONE, Verb.ALARM_DISMISS,
            Verb.LIGHTS_ROOM, Verb.LIGHTS_DETAIL, Verb.LIGHTS_DISMISS, Verb.LIGHTS_MODE, Verb.LIGHTS_PALETTE,
            Verb.LIGHTS_EFFECTS, Verb.LIGHTS_EFFECT,
            Verb.BLINDS_ROOM, Verb.CAMERAS_SELECT, Verb.SECURITY_SECTION,
            Verb.VACUUM_SELECT, Verb.VACUUM_ROOMS, Verb.VACUUM_ROOMS_DISMISS, Verb.VACUUM_ROOMS_TOGGLE,
            Verb.VACUUM_ROOMS_CLEAN,
            Verb.ENERGY_DASH_PREV, Verb.ENERGY_DASH_NEXT, Verb.ENERGY_DASH_NOW, Verb.ENERGY_DASH_PERIOD,
            Verb.INTERCOM_CALL, Verb.INTERCOM_HANGUP, Verb.INTERCOM_MUTE,
            -> dispatchPageVerb(verb = verb, ref = ref, target = target, memory = memory)
            Verb.BROWSE_TYPE, Verb.LISTEN_MODE, Verb.PRIMARY_TAB, Verb.LOAD_MORE,
            Verb.CLEAR_QUEUE, Verb.PLAY_URI, Verb.ENQUEUE_URI,
            Verb.VOLUME_UP, Verb.VOLUME_DOWN,
            -> handleMusic(verb = verb, ref = ref, target = target)
            Verb.CALENDAR_CREATE, Verb.CALENDAR_DELETE -> handleCalendar(verb = verb, ref = ref, target = target)
            // PlayerSession answers taps on the alert before they reach the router.
            Verb.ALERT_DISMISS, Verb.ALERT_BUTTON -> TapOutcome.Ignored
        }
    }

    /** A verb of a full page: alarm, lights, blinds, cameras, security, vacuum, energy dashboard or intercom. */
    private suspend fun dispatchPageVerb(
        verb: Verb,
        ref: ActionRef,
        target: TapTarget,
        memory: TapMemory,
    ): TapOutcome = when (verb) {
        Verb.ALARM_ARM, Verb.ALARM_ZONE, Verb.ALARM_DISMISS -> alarmActions.dispatch(
            verb = verb,
            arg = ref.arg,
            target = target,
            memory = memory,
        )
        Verb.LIGHTS_ROOM, Verb.LIGHTS_DETAIL, Verb.LIGHTS_DISMISS, Verb.LIGHTS_MODE, Verb.LIGHTS_PALETTE,
        Verb.LIGHTS_EFFECTS, Verb.LIGHTS_EFFECT,
        -> lightsActions.dispatch(verb = verb, arg = ref.arg, target = target)
        Verb.ENERGY_DASH_PREV, Verb.ENERGY_DASH_NEXT, Verb.ENERGY_DASH_NOW, Verb.ENERGY_DASH_PERIOD ->
            energyDashboardActions.dispatch(verb, target)
        Verb.INTERCOM_CALL, Verb.INTERCOM_HANGUP, Verb.INTERCOM_MUTE -> IntercomActions.dispatch(verb, ref.arg)
        else -> panelUiActions.dispatch(verb = verb, arg = ref.arg, target = target)
    }

    /** See [ServiceDataBuilder.resolveArg]. */
    fun resolveArg(
        action: ActionSpec,
        arg: String,
        entity: EntityState?,
    ): String = ServiceDataBuilder.resolveArg(action = action, arg = arg, entity = entity)

    /** The state Home Assistant will most likely report once [ref] is done, or null when it cannot be told. */
    fun predictState(
        ref: ActionRef,
        target: TapTarget?,
        entity: EntityState,
    ): EntityState? {
        val spec = target?.spec ?: Catalogue.of(entity.domain.value)

        val verb = resolveVerb(
            verb = ref.verb,
            target = target ?: TapTarget(
                tileId = "",
                entityId = entity.entityId,
                kind = entity.domain.value,
                tile = null
            ),
            entity = entity,
        )

        val prediction = spec?.predict?.get(verb) ?: return null
        val action = spec.actions[verb]
        val tapArg = resolveActionArg(verb = verb, arg = ref.arg, entity = entity)

        val arg = if (action != null) {
            ServiceDataBuilder.resolveArg(
                action = action,
                arg = tapArg,
                entity = entity,
            )
        } else {
            tapArg
        }

        val attributes = prediction.attributes.mapValues { (_, value) ->
            if (ServiceDataBuilder.isArgExpression(value)) {
                ServiceDataBuilder.argValue(value, arg)
            } else {
                JsonPrimitive(value)
            }
        }

        return entity.with(
            predictedState(prediction = prediction, spec = spec, entity = entity, arg = arg),
            attributes,
        )
    }

    private fun predictedState(
        prediction: PredictSpec,
        spec: TypeSpec,
        entity: EntityState,
        arg: String,
    ): String =
        when (val predicted = prediction.state) {
            null -> entity.state
            "!" -> if (entity.state in spec.onStates) {
                SwitchState.OFF.wire
            } else {
                spec.onStates.firstOrNull() ?: SwitchState.ON.wire
            }
            "play_pause" -> if (entity.mediaPlayerState == MediaPlayerState.PLAYING) {
                MediaPlayerState.PAUSED.wire
            } else {
                MediaPlayerState.PLAYING.wire
            }
            else -> if (ServiceDataBuilder.isArgExpression(predicted)) {
                ServiceDataBuilder.argValue(predicted, arg).contentOrNull ?: entity.state
            } else {
                predicted
            }
        }

    private fun resolveVerb(
        verb: String,
        target: TapTarget,
        entity: EntityState?,
    ): String = when (target.kind) {
        "lock" if verb == "toggle" -> if (entity?.lockState == LockState.LOCKED) "unlock" else "lock"
        // cover.toggle needs open and close. A tilt-only blind (slats, no shade travel) rejects it.
        "cover" if verb == "toggle" &&
            entity?.supports(HaRenderFlags.COVER_OPEN_FLAG) != true &&
            entity?.supports(HaRenderFlags.COVER_CLOSE_FLAG) != true &&
            (
                entity?.supports(HaRenderFlags.COVER_OPEN_TILT_FLAG) == true ||
                    entity?.supports(HaRenderFlags.COVER_CLOSE_TILT_FLAG) == true
                ) ->
            if (entity.coverState.isOpenOrOpening) "close_tilt" else "open_tilt"
        else -> verb
    }

    private suspend fun callService(tap: TapDispatch): TapOutcome {
        val verb = tap.verb
        val ref = tap.ref
        val target = tap.target
        val entity = tap.entity
        val memory = tap.memory
        val nowMs = tap.nowMs

        val spec = if (TileKind.fromWire(target.kind) == TileKind.MUSIC) {
            Catalogue.of(TileKind.MEDIA_PLAYER.wire)
        } else {
            target.spec
        }

        val action = spec?.actions?.get(verb)
        val entityId = target.entityId

        if (action == null || entityId == null) {
            if (action == null) logger.warn("Unknown verb {} on {} ({}), ignored", verb, target.tileId, target.kind)

            return TapOutcome.Ignored
        }

        return confirmationNeeded(
            action = action,
            verb = verb,
            target = target,
            memory = memory,
            nowMs = nowMs,
        ) ?: run {
            val code = memory.codes.remove(entityId)
            val tapArg = resolveActionArg(verb = verb, arg = ref.arg, entity = entity)

            val data = ServiceDataBuilder.build(
                action = action,
                verb = verb,
                arg = tapArg,
                entity = entity,
                code = code,
            )

            val outcome = homeAssistant.callNamedService(
                serviceText = action.service,
                target = listOf(EntityId(entityId)),
                data = data,
            )

            if (outcome == TapOutcome.Done && entity != null) {
                // Keep what the service sent (both range sides after pairing) so the next
                // relative tap does not start from a stale Home Assistant attribute.
                val attrs = data.withoutTarget().fields

                if (attrs.isNotEmpty() && (action.relative != null || verb == "fan")) {
                    memory.remember(
                        entityId = entityId,
                        state = null,
                        attributes = attrs,
                        nowMs = nowMs,
                    )
                }
            }

            outcome
        }
    }

    private fun handleCalendar(
        verb: Verb,
        ref: ActionRef,
        target: TapTarget,
    ): TapOutcome {
        val agendas = renderData?.calendarAgenda ?: return TapOutcome.Ignored
        val snapshot = agendas.latest

        return when (verb) {
            Verb.CALENDAR_CREATE -> TapOutcome.OpenCalendar(
                tileId = target.tileId,
                mode = CalendarDialogMode.CREATE,
                calendars = snapshot.calendars.filter { it.canCreate },
            )
            Verb.CALENDAR_DELETE -> deleteDialog(arg = ref.arg, tileId = target.tileId, snapshot = snapshot)
            else -> TapOutcome.Ignored
        }
    }

    private fun deleteDialog(
        arg: String,
        tileId: String,
        snapshot: AgendaSnapshot,
    ): TapOutcome {
        val parts = arg.split(AGENDA_FIELD_SEPARATOR)
        val entityId = parts.getOrNull(0).orEmpty()
        val uid = parts.getOrNull(1).orEmpty()

        if (entityId.isBlank() || uid.isBlank()) return TapOutcome.Ignored

        val recurrenceId = parts.getOrNull(2)?.takeIf { it.isNotEmpty() }

        val event = snapshot.events.firstOrNull { candidate ->
            candidate.entityId == entityId && candidate.uid == uid &&
                (recurrenceId == null || candidate.recurrenceId == recurrenceId)
        }

        return if (event == null || !event.canDelete) {
            TapOutcome.AgendaNotice(tileId, AgendaCopy.CANNOT_DELETE)
        } else {
            TapOutcome.OpenCalendar(tileId = tileId, mode = CalendarDialogMode.DELETE, event = event)
        }
    }

    private suspend fun handleMusic(
        verb: Verb,
        ref: ActionRef,
        target: TapTarget,
    ): TapOutcome {
        val tileId = target.tileId
        val entityId = target.entityId
        val repo = renderData

        return if (entityId == null || repo == null) {
            TapOutcome.Ignored
        } else {
            musicVerb(
                MusicVerb(
                    verb = verb,
                    ref = ref,
                    target = target,
                    tileId = tileId,
                    entityId = entityId,
                    repo = repo,
                ),
            )
        }
    }

    private suspend fun musicVerb(verbCall: MusicVerb): TapOutcome {
        val verb = verbCall.verb
        val ref = verbCall.ref
        val target = verbCall.target
        val tileId = verbCall.tileId
        val entityId = verbCall.entityId
        val repo = verbCall.repo

        return when (verb) {
            Verb.BROWSE_TYPE -> {
                repo.musicUi.setBrowseType(tileId, ref.arg)
                TapOutcome.Rebuild
            }
            Verb.LISTEN_MODE -> {
                repo.musicUi.setListenMode(tileId, ref.arg)
                TapOutcome.Rebuild
            }
            Verb.PRIMARY_TAB -> {
                repo.musicUi.setPrimarySection(tileId, ref.arg)
                TapOutcome.Rebuild
            }
            Verb.LOAD_MORE -> musicLoadMore(repo = repo, target = target, tileId = tileId, entityId = entityId)
            Verb.CLEAR_QUEUE -> {
                repo.music.clearPlaylist(entityId)
                repo.invalidateMusic(playerEntityId = entityId)
                TapOutcome.Rebuild
            }
            Verb.PLAY_URI -> musicPlayUri(repo = repo, entityId = entityId, uri = ref.arg, enqueue = "play")
            Verb.ENQUEUE_URI -> musicPlayUri(repo = repo, entityId = entityId, uri = ref.arg, enqueue = "add")
            Verb.VOLUME_UP -> musicVolume(entityId, isUp = true)
            Verb.VOLUME_DOWN -> musicVolume(entityId, isUp = false)
            else -> TapOutcome.Ignored
        }
    }

    private suspend fun musicLoadMore(
        repo: RenderDataRepository,
        target: TapTarget,
        tileId: String,
        entityId: String,
    ): TapOutcome {
        val configEntryId = target.tile?.options?.get("config_entry_id")
            ?: repo.music.configEntryIdForEntity(entityId)

        if (configEntryId == null) return TapOutcome.Failed("No Music Assistant config entry")

        repo.loadMoreBrowse(tileId, configEntryId)

        return TapOutcome.Rebuild
    }

    private suspend fun musicPlayUri(
        repo: RenderDataRepository,
        entityId: String,
        uri: String,
        enqueue: String,
    ): TapOutcome {
        val ok = repo.music.playMediaUri(playerEntityId = entityId, uri = uri, enqueue = enqueue)

        if (!ok) {
            val message = if (enqueue == "add") "Could not add to queue" else "Could not start playback"

            return TapOutcome.Failed(message)
        }

        repo.invalidateMusic(playerEntityId = entityId)

        return TapOutcome.Rebuild
    }

    private suspend fun musicVolume(entityId: String, isUp: Boolean): TapOutcome {
        homeAssistant.call(MediaPlayerVolumeStep(EntityId(entityId), isUp = isUp))

        return TapOutcome.Done
    }

    /** For an action that asks to be confirmed: the prompt on the first tap, null on a second tap in time. */
    private fun confirmationNeeded(
        action: ActionSpec,
        verb: String,
        target: TapTarget,
        memory: TapMemory,
        nowMs: Long,
    ): TapOutcome.Confirm? {
        if (!action.confirm) return null

        val key = "${target.tileId}|$verb"
        val pending = memory.pendingConfirm
        val isSecondTap = pending != null && pending.key == key && nowMs - pending.sinceMs <= CONFIRM_MS

        memory.pendingConfirm = if (isSecondTap) {
            null
        } else {
            PendingConfirm(key, nowMs)
        }

        return if (isSecondTap) {
            null
        } else {
            val text = i18n().t(if (verb == "open") {
                "ui.tap_again_open"
            } else {
                "ui.tap_again_unlock"
            })

            TapOutcome.Confirm("t.${target.tileId}.confirm", text)
        }
    }

    private suspend fun runTileAction(ref: ActionRef, target: TapTarget): TapOutcome {
        val tap = target.tile?.let { tile ->
            val action = if (ref.arg == ActionRef.ARG_HOLD) tile.hold else tile.tap
            action.takeIf { it.type == TapType.ACTION }
        }

        val serviceText = tap?.service ?: return TapOutcome.Ignored
        val data = ServiceData(tap.data ?: JsonObject(emptyMap()))
        val tileTarget = if (data.entityIds.isEmpty()) listOfNotNull(target.entityId?.let(::EntityId)) else emptyList()

        return homeAssistant.callNamedService(serviceText = serviceText, target = tileTarget, data = data)
    }

    private suspend fun playFavourite(target: TapTarget): TapOutcome {
        val options = target.tile?.options
        val mediaPlayer = target.entityId
        val contentId = options?.get("content_id")

        if (mediaPlayer == null || contentId == null) return TapOutcome.Ignored

        homeAssistant.call(
            MediaPlayerPlayMedia(
                entityId = EntityId(mediaPlayer),
                mediaContentId = contentId,
                mediaContentType = options["content_type"] ?: "music",
            ),
        )

        return TapOutcome.Done
    }

    private suspend fun fireEvent(eventType: String, target: TapTarget): TapOutcome {
        if (eventType.isBlank()) return TapOutcome.Ignored

        val eventData = buildJsonObject {
            target.entityId?.let { put(ServiceData.ENTITY_ID, it) }
            put("source", "remote_screens")
        }

        homeAssistant.send(FireEvent(eventType, eventData))

        return TapOutcome.Done
    }

    companion object {
        const val CONFIRM_MS = 4000L
    }
}

/** Types a digit, deletes one, or clears the alarm code typed on [target], and shows it as dots. */
private fun typeCode(
    verb: Verb,
    arg: String,
    target: TapTarget,
    memory: TapMemory,
): TapOutcome {
    val entityId = target.entityId ?: return TapOutcome.Ignored
    val typed = memory.codes[entityId].orEmpty()

    val next = when (verb) {
        Verb.CODE_DIGIT -> (typed + arg.filter(Char::isDigit)).take(MAX_CODE_LENGTH)
        Verb.CODE_BACK -> typed.dropLast(1)
        else -> ""
    }

    memory.codes[entityId] = next

    val dots = if (target.tile?.isAlarmPage() == true) {
        (0 until ALARM_PIN_LENGTH).map { index ->
            VarValue.int(alarmDotVar(entityId, index), if (index < next.length) Vars.VISIBLE else Vars.GONE)
        }
    } else {
        emptyList()
    }

    return TapOutcome.Code(varName = "t.e:$entityId.code", shown = "•".repeat(next.length), extra = dots)
}

/** `fan|next` becomes the next mode from the entity's current fan list. */
private fun resolveActionArg(verb: String, arg: String, entity: EntityState?): String {
    if (verb != "fan" || arg != FAN_NEXT) return arg

    return nextFanMode(
        current = entity?.climate?.fanMode,
        fans = entity?.climate?.fanModes.orEmpty(),
    ) ?: arg
}

/** Calls a `domain.service` named by the catalogue or a layout; a name without both parts fails the tap. */
internal suspend fun HomeAssistant.callNamedService(
    serviceText: String,
    target: List<EntityId>,
    data: ServiceData,
): TapOutcome {
    val service = ServiceRef.parse(serviceText) ?: return TapOutcome.Failed("Bad service $serviceText")
    callService(service = service, target = target, data = data)

    return TapOutcome.Done
}
