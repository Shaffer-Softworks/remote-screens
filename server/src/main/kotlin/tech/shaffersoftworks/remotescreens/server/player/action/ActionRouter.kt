package tech.shaffersoftworks.remotescreens.server.player.action

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityId
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.FireEvent
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.LockState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerPlayMedia
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.MediaPlayerState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceRef
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.SwitchState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.call
import tech.shaffersoftworks.remotescreens.server.feature.alarm.ALARM_PIN_LENGTH
import tech.shaffersoftworks.remotescreens.server.feature.alarm.isAlarmPage
import tech.shaffersoftworks.remotescreens.server.i18n.I18n
import tech.shaffersoftworks.remotescreens.server.render.HaRenderFlags
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.CardType
import tech.shaffersoftworks.remotescreens.server.render.panels.alarm.alarmDotVar
import tech.shaffersoftworks.remotescreens.server.render.panels.thermostat.FAN_NEXT
import tech.shaffersoftworks.remotescreens.server.render.panels.thermostat.nextFanMode
import tech.shaffersoftworks.remotescreens.server.render.tiles.asksToConfirm
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.ActionSpec
import tech.shaffersoftworks.remotescreens.shared.Catalogue
import tech.shaffersoftworks.remotescreens.shared.PredictSpec
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.TapType
import tech.shaffersoftworks.remotescreens.shared.TileKind
import tech.shaffersoftworks.remotescreens.shared.TypeSpec
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.Verb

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
 * 3. The verb is decoded once with [Verb.fromWire]. A [Verb] a registered feature owns goes to that feature's
 *    [FeatureActions] (see `ServerFeatures`): music, lights, vacuum, alarm, energy dashboard, calendar, blinds,
 *    cameras, security and intercom each own their page's verbs. The router routes the rest itself, by [routeOf]:
 *    - `card` opens the entity's card; `run` runs the tile's own action; `favourite` and `event`
 *    - `code_digit`, `code_back`, `code_clear` edit the typed code in [TapMemory.codes], and light an alarm page's
 *      pin dots; `AlarmActions` reads and clears that code when it arms
 *    - `dismiss` and `button` on the alert, and the `shade_*` verbs, which `PlayerSession` answers first, are
 *      ignored here
 *    `FeatureVerbTest` fails when a [Verb] has neither a route here nor a registered feature, or has both.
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
    /** The features that own their verbs; see [FeatureActions]. `ServerFeatures.actions` lists the add-on's. */
    features: List<FeatureActions> = emptyList(),
) {
    private val featureRegistry = FeatureRegistry(features)

    private val logger = LoggerFactory.getLogger(ActionRouter::class.java)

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
        val isTileConfirmed = target.tile?.asksToConfirm(ref = ref, spec = target.spec) == true

        // A first tap on a tile set to confirm only shows the prompt.
        val prompt = if (isTileConfirmed) {
            secondTapNeeded(
                key = "${target.tileId}|${ref.verb}",
                text = i18n().t("ui.tap_again"),
                target = target,
                memory = memory,
                nowMs = nowMs,
            )
        } else {
            null
        }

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
            isConfirmed = isTileConfirmed,
        )

        return prompt ?: try {
            val routed = Verb.fromWire(verb)
            val feature = routed?.let(featureRegistry::handlerFor)

            when {
                // Not one of the add-on's own verbs: a catalogue action name, called as that entity's service.
                routed == null -> callService(tap)
                feature != null -> feature.handle(
                    verb = routed,
                    tap = FeatureTap(
                        ref = ref,
                        target = target,
                        entity = entity,
                        memory = memory,
                        nowMs = nowMs,
                        panels = memory.panels(screen?.id),
                    ),
                )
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
        /** The tile's own setting already asked for the second tap, so a catalogue action does not ask again. */
        val isConfirmed: Boolean = false,
    )

    /** True when a feature or the router itself routes [verb]. */
    fun routes(verb: Verb): Boolean = featureRegistry.handlerFor(verb) != null || routeOf(verb) != null

    /** Every verb a registered feature owns. */
    val featureVerbs: Set<Verb> get() = featureRegistry.verbs

    /** Routes one of the add-on's own verbs that no feature owns; one with no [Route] is logged and ignored. */
    private suspend fun dispatchTap(verb: Verb, tap: TapDispatch): TapOutcome {
        val ref = tap.ref
        val target = tap.target
        val memory = tap.memory

        return when (routeOf(verb)) {
            Route.CARD -> TapOutcome.Card(
                entityId = target.entityId,
                kind = if (ref.arg == CardType.HISTORY.wire) CardType.HISTORY.wire else target.kind,
                accent = target.tile?.color,
            )
            Route.RUN -> runTileAction(ref, target)
            Route.FAVOURITE -> playFavourite(target)
            Route.EVENT -> fireEvent(ref.arg, target)
            Route.CODE -> typeCode(verb = verb, arg = ref.arg, target = target, memory = memory)
            // PlayerSession answers taps on the alert and the notification shade before they reach the router.
            Route.ALERT, Route.SHADE -> TapOutcome.Ignored
            null -> {
                logger.warn("No feature registered for verb {} on {}, ignored", verb.wire, target.tileId)
                TapOutcome.Ignored
            }
        }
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
            else -> when {
                ServiceDataBuilder.isTextPlaceholder(predicted) -> arg
                ServiceDataBuilder.isArgExpression(predicted) ->
                    ServiceDataBuilder.argValue(predicted, arg).contentOrNull ?: entity.state
                else -> predicted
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

        val prompt = if (tap.isConfirmed) {
            null
        } else {
            confirmationNeeded(
                action = action,
                verb = verb,
                target = target,
                memory = memory,
                nowMs = nowMs,
            )
        }

        return prompt ?: run {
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

    /** For an action that asks to be confirmed: the prompt on the first tap, null on a second tap in time. */
    private fun confirmationNeeded(
        action: ActionSpec,
        verb: String,
        target: TapTarget,
        memory: TapMemory,
        nowMs: Long,
    ): TapOutcome.Confirm? {
        if (!action.confirm) return null

        val text = i18n().t(
            when (verb) {
                "open" -> "ui.tap_again_open"
                "unlock" -> "ui.tap_again_unlock"
                else -> "ui.tap_again"
            },
        )

        return secondTapNeeded(
            key = "${target.tileId}|$verb",
            text = text,
            target = target,
            memory = memory,
            nowMs = nowMs,
        )
    }

    /**
     * The [text] prompt on a first tap of [key], or null on a second tap of the same key within [CONFIRM_MS]. A tap
     * on anything else starts over.
     */
    private fun secondTapNeeded(
        key: String,
        text: String,
        target: TapTarget,
        memory: TapMemory,
        nowMs: Long,
    ): TapOutcome.Confirm? {
        val pending = memory.pendingConfirm
        val isSecondTap = pending != null && pending.key == key && nowMs - pending.sinceMs <= CONFIRM_MS

        memory.pendingConfirm = if (isSecondTap) {
            null
        } else {
            PendingConfirm(key, nowMs)
        }

        return if (isSecondTap) null else TapOutcome.Confirm("t.${target.tileId}.confirm", text)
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

    /** How the router itself handles one of its own verbs. */
    internal enum class Route { CARD, RUN, FAVOURITE, EVENT, CODE, ALERT, SHADE }

    companion object {
        const val CONFIRM_MS = 4000L

        /** The router's own route for [verb], or null for a verb only a feature can answer. */
        internal fun routeOf(verb: Verb): Route? = when (verb) {
            Verb.CARD -> Route.CARD
            Verb.RUN -> Route.RUN
            Verb.FAVOURITE -> Route.FAVOURITE
            Verb.EVENT -> Route.EVENT
            Verb.CODE_DIGIT, Verb.CODE_BACK, Verb.CODE_CLEAR -> Route.CODE
            Verb.ALERT_DISMISS, Verb.ALERT_BUTTON -> Route.ALERT
            Verb.SHADE_EXPAND,
            Verb.SHADE_DISMISS,
            Verb.SHADE_BUTTON,
            Verb.SHADE_CLEAR_ALL,
            Verb.SHADE_MARK_READ,
            Verb.SHADE_OLDER,
            Verb.SHADE_OPEN,
            -> Route.SHADE
            else -> null
        }
    }
}

/**
 * Types a digit, deletes one, or clears the alarm code typed on [target], and shows it as dots. An alarm page takes
 * RPI's four-digit pin, so it stops at the four dots it draws; a card keypad takes up to [MAX_CODE_LENGTH] digits.
 */
private fun typeCode(
    verb: Verb,
    arg: String,
    target: TapTarget,
    memory: TapMemory,
): TapOutcome {
    val entityId = target.entityId ?: return TapOutcome.Ignored
    val typed = memory.codes[entityId].orEmpty()
    val isAlarmPage = target.tile?.isAlarmPage() == true
    val maxLength = if (isAlarmPage) ALARM_PIN_LENGTH else MAX_CODE_LENGTH

    val next = when (verb) {
        Verb.CODE_DIGIT -> (typed + arg.filter(Char::isDigit)).take(maxLength)
        Verb.CODE_BACK -> typed.dropLast(1)
        else -> ""
    }

    memory.codes[entityId] = next

    val dots = if (isAlarmPage) {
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
