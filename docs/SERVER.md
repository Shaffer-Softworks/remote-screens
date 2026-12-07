# The server

Maintainer notes for `server/`, the Kotlin add-on that turns Home Assistant into Remote Compose documents for the
tablets. For the wire format and what we learned about Remote Compose itself, see
[REMOTE_COMPOSE.md](REMOTE_COMPOSE.md).

## What it does

The server keeps one Home Assistant connection open and follows every entity's state. For each connected tablet it
builds a Remote Compose document of that tablet's screen, sends it once, and then keeps it current by sending only the
values that changed. Taps on the tablet come back as small messages and become Home Assistant service calls.

One process runs three Ktor servers (`Application.kt`), one per port:

| Server | Port | Module | What it serves |
| ------ | ---- | ------ | -------------- |
| Editor | ingress (8099 outside the Supervisor) | `editorModule` | The Vue editor and its REST API (`routes/EditorRoutes.kt`). Only Home Assistant ingress may reach it under the Supervisor (`OnlyIngress`) |
| Player | 8100 | `playerModule` | The tablet WebSocket `/player`, the Assist socket `/assist`, and APK downloads (`routes/PlayerRoutes.kt`) |
| Intercom | 8766 | `intercomModule` | WebRTC signaling `/webrtc` between tablets (`intercom/`). See [INTERCOM.md](INTERCOM.md) |

Each port has its own server because Ktor's `port(...)` routing reads the Host header, and ingress sets that to Home
Assistant's. The ports can be changed with `REMOTE_SCREENS_INGRESS_PORT`, `REMOTE_SCREENS_PLAYER_PORT` and
`REMOTE_SCREENS_INTERCOM_PORT`.

## Package map

Under `server/src/main/kotlin/tech/shaffersoftworks/remotescreens/server/`:

| Package | Holds |
| ------- | ----- |
| `Application.kt` | `main`: the three servers, mDNS, Supervisor discovery |
| `config` | `ServerConfig`, read from the environment |
| `di` | `ServerDependencies`: builds and wires every long-lived object. `ServerFeatures` lists the features that own their tap verbs |
| `data.homeassistant` | The Home Assistant WebSocket client, entity states and requests; `demo` is the made-up home |
| `data.*` | Stores and repositories shared across features (`layout`, `renderdata`, `pictures`, `rooms`, `ui`, `security` for the API key, ...) |
| `data.ui` | `TileUiStore` (one page's UI state by tile id), `PanelUi` (one tablet's page choices on one screen: every feature's store and the calendar notice) and `PanelUiRegistry` (each tablet's `PanelUi` by device and screen id, held by `PlayerSessionContext`) |
| `data.rooms` | `RoomsRepository` and `Room`: Home Assistant areas with their entities, cached 60 s per domain set. The lights and blinds pages read the rooms, the vacuum Rooms dialog the area names |
| `feature.lights` | The lights slice: `LightsActions` (the `lights_*` verbs), `LightsUiStore` (per tablet), `LightsData` (the shared `RoomsRepository`), `LightColor` and `LightCapabilities`. Its renderers stay in `render.panels.lights` |
| `feature.vacuum` | The vacuum slice: `VacuumActions` (the `vacuum_*` verbs), `VacuumUiStore` (per tablet), `VacuumData` (the shared `VacuumRoomsRepository`), `VacuumRooms`. Its renderers stay in `render.panels.vacuum` |
| `feature.alarm` | The alarm slice: `AlarmActions` (the `alarm_*` verbs), `AlarmUiStore` (the chosen zone, per tablet), `AlarmZones` (the `zones` option, the pin length, open sensors). The dialog is in the tablet's `TapMemory`, and the pin keys stay with the router's `TapMemory`. Its renderers and `alarmDotVar` stay in `render.panels.alarm` |
| `feature.energydashboard` | The Energy dashboard slice: `EnergyDashboardActions` (the `energy_dash_*` verbs), `EnergyDashboardUiStore` (the period, per tablet), `EnergyDashboardData` (the shared `EnergyDashboardRepository`), the builder, parser and models. Its renderer stays in `render.panels.energydashboard` |
| `feature.calendar` | The calendar slice: `CalendarActions` (`calendar_create`, `calendar_delete`), `CalendarData` (`CalendarAgendaStore` and `CalendarMutations`, which `PlayerSession` calls for the dialogs' answers). The agenda models stay in `RenderModels`. Its renderer stays in `render.panels.calendar` |
| `feature.blinds`, `feature.cameras`, `feature.security` | One small slice each: `*Actions` (`blinds_room`, `cameras_select`, `security_section`) and a per-tablet `*UiStore`; cameras also has `CameraEntries` (the `cameras` option). Blinds reads its rooms from `data.rooms`. Their renderers stay in `render.panels.*` |
| `feature.intercom` | `IntercomActions` (the `intercom_*` verbs, sent back to the tablet as commands). No data: the call server is `intercom` |
| `feature.music` | The music slice: `MusicActions` (its verbs), `MusicData` (shared queues and config entries, and browse paging into a tablet's store), `MusicUiStore` (per tablet: browse type, listen mode, rows loaded), and the Music Assistant client, models and parsers. Its renderers stay in `render.panels.music` |
| `player` | `PlayerHub` (who is connected, and fanning calls out to them) and `PlayerSession` (one tablet). `PlayerRegistry` is the only writer of the saved players (`layout.players`), `NotificationService` routes notifications and queues them for tablets that are away, `ScreenTicker` runs the minute clock, the night theme and the one-second tick. Also pairing, tokens, status |
| `player.session` | The parts of one session: `SessionDocument`, `SessionMedia`, `SessionLifecycle`, `SessionBanner` (how one tablet shows a notification), and the owners of its state: `SlotDocuments` (the document in each slot, the revision, the build lock), `SessionScreen` (paired or pairing, preview, theme) and `AlertState` (the open alert and the banner). `ShownDocument` is one slot's document. Each helper takes only what it uses: `TabletLink` (the tablet's hello, size, capabilities and send), `LiveValues` (what a document is painted with) and a bundle of shared services (`DocumentServices`, `MediaServices`, `LifecycleServices`) |
| `player.action` | `ActionRouter` (cards, tile actions, favourites, events, the code keys, catalogue actions), `FeatureActions` (a feature's verbs, registered in `FeatureRegistry`), `ServiceDataBuilder`, `TapMemory`, `TapOutcome` |
| `render` | `ScreenRenderer`, `DocContext` (with `DocInputs` and `DocOutputs`), `Binding`, `Vars`, `OverBarsLayer`: building one document |
| `render.chrome` | The top bar, the bottom navigation bar, the menu keys and the native drawer's metadata |
| `render.overlay` | `LiveOverlay` and its kinds: the native views the player draws over a document's boxes |
| `render.panels`, `render.cards`, `render.tiles`, `render.freeform`, `render.widgets`, `render.theme` | What gets drawn. See `render-package-layout-context.mdc` |
| `assist` | The Assist bridge between a tablet's microphone and a Home Assistant pipeline |
| `intercom` | Signaling for tablet-to-tablet calls |
| `routes`, `service` | HTTP routes and the services behind them (screens, enrollment, ADB, camera streams) |
| `i18n` | Translations and date formats |

Where to start reading: `PlayerHub`, then `PlayerSession`, then `SessionDocument.publishDocument`, then
`ScreenRenderer.render` and `DocContext`. For taps, `PlayerSession.handlePlayerMessage` and `ActionRouter.dispatch`.

## The state-change flow

1. `HomeAssistant.states` (a `StateFlow`) changes.
2. `PlayerHub.start` debounces it by 80 ms and calls `PlayerSession.applyStateChange` on every session.
3. `PlayerSession.applyStateChange` merges in pending tap predictions (`TapMemory`) and calls
   `SessionDocument.applyStateChange`.
4. For each shown document, `SessionDocument.applyStateChange` either
   - rebuilds it, when `RenderedDoc.needsRebuild` finds a changed entity that is drawn into it
     (`rebuildWhenChanged`), through `rebuild` → the document's builder → `publishDocument`; or
   - sends only the vars that changed (`ServerMessage.Vars`), then any live attachments (pictures, map, energy
     dashboard, Assist).
5. `publishDocument` compares the new bytes with what is on screen. The same bytes keep the revision and send only
   changed vars and media. Different bytes send a new `ServerMessage.Document`.

Once a second `ScreenTicker` calls `PlayerSession.advanceTimedContent`, which also rebuilds documents that asked for
`rebuildEvery`, sends camera stills that are due, and sends time-driven vars such as the music playhead.

## The tap flow

1. The tablet sends `PlayerMessage.Action` with the slot, the document revision and an `ActionRef`
   (`tile|verb|arg`).
2. `PlayerHub.serve` passes it to `PlayerSession.handlePlayerMessage`, then `handleAction`. A tap on an old revision is
   ignored. A local verb (`page`, `next`, `close`, ...) is handled by the tablet itself.
3. `ActionRouter.dispatch` finds the tile or entity (`resolveTapTarget`), works out the verb, and decodes it once with
   `Verb.fromWire`.
4. A `Verb` a registered feature owns goes to that feature's `FeatureActions` (`ServerFeatures` lists them: music,
   lights, vacuum, alarm, energy dashboard, calendar, blinds, cameras, security, intercom). Any other `Verb` goes to
   `dispatchTap`, which routes it by `ActionRouter.routeOf` (card, run, favourite, event, the code keys, the alert). `FeatureVerbTest`
   fails when a `Verb` has neither a route nor a feature, or has both. Any other string is a catalogue action name
   (`toggle`, `brightness`, ...): `callService` calls that entity's service and records a prediction in `TapMemory`. A
   string that is neither is logged and ignored. The result is a `TapOutcome`; a failure becomes `TapOutcome.Failed`,
   not a dropped session.
5. `PlayerSession.applyTapOutcome` applies it: feedback on the key (`Confirm`, `Code`, `Failed`), a document change
   (`Card` opens the overlay, `Rebuild`, `Done`), or a feature of its own (calendar, alarm notice, intercom).
6. Home Assistant's answer then arrives through the state-change flow.

## The document model

- **One document per slot.** The main slot holds every page of the screen; the overlay slot holds a card; the alert
  slot holds an alert. Page changes happen on the tablet through the `page` var, not by sending a new document.
- **Inputs and outputs.** A renderer extends `DocContext`. It reads `DocInputs` (states, theme, language, the data
  fetched for the screen, capabilities) and writes `DocOutputs` (bindings, pictures, overlays, predictions, drawn
  dependencies, the rebuild interval), both through `DocContext`'s own functions. The session reads the outputs.
- **Two-pass build.** `DocContext.build` runs the renderers twice. Variables, colours, paths and texts declared inside
  a layout component are lost when the player reads the document, so the first pass only records what is declared and
  the second declares all of it at the top before laying anything out.
- **Vars and bindings, not rebuilds.** A live value (a temperature, on/off, a slider) is a named var. The renderer
  registers a `Binding` with `bindValues` that computes var values from states, and a state change sends only the
  values that changed. A rebuild replaces the whole document and can flash, so it is the exception.
- **`rebuildWhenChanged(entityId) { ... }`** rebuilds when a drawn part of an entity changes, such as a weather
  condition icon or a list of modes. **`rebuildEvery(seconds)`** rebuilds on a timer, for drawn content with no vars
  (a forecast list, a to-do list). See `session-document-rebuild-context.mdc` for what must not be rebuilt.
- **Predictions.** `registerPrediction` marks a tap whose result can be shown at once. The predicted vars go out with
  each `Vars` message, so the tablet updates the key before Home Assistant answers. `TapMemory` keeps a pending
  setpoint until Home Assistant catches up.
- **Native overlays.** Some things Remote Compose cannot draw. The document leaves a blank box with a component id,
  and the player draws a native view over it: `LiveVideo` (camera HLS), `LiveMap` (map tiles), `LiveSearch` (music
  search field), `LiveEnergyDashboard` (charts) and `LiveAssist` (the Assist conversation), each a kind of the sealed
  `LiveOverlay` in one `overlays` list. The session sends them after the document (`SessionDocument.sendLiveAttachments`
  and `SessionMedia`), kind by kind, in the session's own scope, so `PlayerSession.stop` cancels a fetch still running.
- **Golden digests.** `GoldenRenderTest` renders the demo screen and one card of each type and checks a digest of the
  bytes, vars, bindings, predictions, pictures, overlays and drawn dependencies against
  `server/src/test/resources/golden/render-digests.txt`. A refactor leaves it unchanged; a meant change updates it with
  `UPDATE_GOLDEN=1`.

## Show when and colour when

A tile or free-form component can carry `showWhen` (every condition must hold) and a tile can carry `colorWhen` (the
first rule that holds wins). Both are ordinary bindings. A state change recomputes them and `SessionDocument` sends
only the vars that differ, so the page is not rebuilt.

`Condition` (`shared/.../Layout.kt`) tests an entity's state, or one attribute. A blank `entityId` uses the tile's
entity, or the component's bound entity. With neither, the condition fails. Operators:

| `op` | Holds when |
| ---- | ---------- |
| `on` / `off` | The entity is available and reads as on or off, the way its tile would light up |
| `unavailable` | No state, or unavailable or unknown |
| `is` / `is_not` | The state or attribute equals `value`, ignoring case |
| `above` / `below` | Both sides are numbers and the reading is greater or less than `value`. Anything else fails |

`render/Rules.kt` `shownWhen` binds `<id>.shown` to visible or gone. A grid tile uses that on its box
(`Tiles.shownTile`), so the cells stay empty. A free-form component uses the same var (`FreeForm.shownNode`); a tile
nested in the tree does too, and a hidden one gives its room back to the row or column around it. An older free-form
`showWhen` prop of `on` or `off` still follows the bound entity's on/off var. `animate` only plays on a free-form
component: empty fades, `left` / `right` / `up` / `down` slide, and `none` shows it at once.

`colorWhen` is applied inside `bindTileColors`. A holding rule tints the tile in its colour (a pastel key or
`#RRGGBB` / `#AARRGGBB`) and, while the entity is available, lights it as if it were on, even when the state is off.
A colour that is neither a pastel nor hex is ignored, and that rule still consumes the "first match".

The binding for `shown` has no entity id, so a tap prediction does not hide or show the tile before Home Assistant
answers. A colour rule on the tile's own entity is part of that tile's colour binding, so a predicted tap on it
includes the new tint. A rule on a different entity updates on the next state push.

```sh
./gradlew :server:test --tests '*Rules*' --tests '*RenderTest'
```

## Free-form text templates

An unbound free-form `text` may set prop `template` to a Home Assistant Jinja template. A bound text ignores it.
`LayoutData.liveTemplates` collects every such template on every screen. `ServerDependencies.start` passes that set
to `HomeAssistant.followTemplates` whenever the layout changes.

`HomeAssistantClient` keeps one `render_template` subscription per template (`report_errors` on), drops the ones
that left the layout with `unsubscribe_events`, and subscribes again on every new socket. Those events have no
`event_type`; the client tells them apart by command id (`templateSubscriptions`).

Each rendering is stored in the normal states map as a made-up `EntityState`. `templateEntityId` is `template.` plus
the first 16 hex characters of the SHA-256 of the template text, so the same text always maps to the same id.
`textNode` binds the component's text to that state's `state`, and a change goes out as vars with no rebuild. A
number is stored as text; a list or mapping is stored as JSON.

Until a rendering exists the text is blank. A later error is logged (`Template … failed`) and the previous text
stays. `HomeAssistantCatalogService` filters `isTemplateEntityId` out of the entity list, by the `template.` prefix
alone. Home Assistant has no `template` domain (template helpers are `sensor.*` and the like), so nothing real is
hidden; keep it that way if a domain is ever added. `loadInitialState` keeps the renderings it already has when it
reloads `get_states`.

Constraints:

- The id is the template text. Editing one character starts a new subscription and drops the old state.
- Home Assistant decides how often a template re-renders. One that calls `now()` typically updates about once a minute.
- `DemoHome` cannot run Jinja, so it shows the template text itself. The editor canvas shows it in angle brackets.

```sh
./gradlew :server:test --tests '*TemplatesTest' --tests '*TemplateTextTest' :server:detekt
```

## Page rules

`Screen.pageRules` is a page to open on wake (`wakePage`) and a home page by time of day (`homeSchedule`: `HH:MM`
plus a page id). `ScreenValidator` drops unknown pages and times that are not `HH:MM`, and keeps at most 24 home
times. `PageRules.scheduleFor` turns that into minute-of-day plus page index, one entry per minute.

`ScreenRenderer` puts both on the main `ServerMessage.Document`. `RenderedDoc.hasSameContent` includes them, so
changing a rule sends a new document. The tablet applies them itself (`PlayerViewModel`), which is why they still
run while the add-on is down, as long as the tablet already has the document:

- Waking from standby or the screensaver opens `wakePage` when it is set and is not the page already showing.
- About once a minute (the same loop as the night theme) the player reads its own clock. Before the day's first
  time, the last entry is home, so a night page continues past midnight. When that home page changes, a tablet that
  is asleep, in the screensaver, or still on the previous home page switches, unless a card or alert is open. A
  tablet someone is using stays put; back-to-home and Back go to the page for the time.

```sh
./gradlew :server:test --tests '*PageRulesTest' \
  :player:testDebugUnitTest --tests '*PlayerViewModelPageRulesTest'
```

## The last main screen

`LastScreenRepository` (`player/.../data/screen/`) writes the last main document under the app's `last-screen`
directory so a restart while the add-on is out of reach shows that screen, with the disconnected notice, instead of
the Connecting panel. Overlay and alert documents are not saved.

- The document is written when a main document arrives. Ten seconds later the current vars and page are written; after
  that, at most every five minutes.
- Pictures are cleared on the first document of a launch, then each name is written once. A picture over about 2 MB,
  or past 64 pictures, is skipped. A camera still that refreshes is not written again until the next launch.
- On startup the player shows the saved screen only when it has no main document yet and it is not on the pairing
  panel. A document from the add-on that arrives first wins, and the next one replaces the saved screen.
- Forgetting the pairing deletes the directory, and so does a Welcome that is still asking the tablet to pair.

```sh
./gradlew :player:testDebugUnitTest --tests '*PlayerViewModelLastScreenTest' :player:detekt
```

## Glossary

| Term | Meaning |
| ---- | ------- |
| RPI | Mike's earlier tablet app, `Shaffer-Softworks/RPI` (private): a hand-written Jetpack Compose Home Assistant wall panel. Several pages are ports of its screens (alarm, lights, cameras, music, intercom), the default theme is `rpi`, and its Kotlin style is the one detekt enforces. "As RPI does" in a comment means that app's behaviour |
| var | A named Remote Compose variable in a document (`Vars`). The tablet repaints when its value changes |
| binding | A `Binding`: how to compute some vars from Home Assistant states, and which entity they follow |
| slot | Where a document is shown on the tablet: `MAIN`, `OVERLAY` or `ALERT` (`Slot` in `Protocol.kt`) |
| shown document | `ShownDocument`: a document in a slot, its revision, its builder, and the vars last sent for it. `SlotDocuments` holds one per slot |
| tablet link | `TabletLink`: one tablet as the session helpers see it, its hello, size and capabilities, and the way to send it a message. It holds no state that changes |
| live values | `LiveValues`: what a document is painted with, read from the session when it is built or its vars are sent: the states with pending taps, predictions, the connection and battery vars, the intercom view and the page |
| overlay | The `OVERLAY` slot (a card over the page), or a native view the player draws over a box in the document (`Live*`) |
| verb | The middle part of an `ActionRef` (`tile|verb|arg`): what a tap does. One of the add-on's own (`Verb`, such as `card` or `alarm_arm`), a catalogue action (`toggle`, `brightness`), or a local verb the tablet handles (`page`, `close`) |
| capabilities | What a tablet's app can do, from the strings in its hello. `PlayerCapabilities` reads them once per session; the session helpers, `RenderInput` and `DocContext` all use that one object. A missing capability hides its feature or shows an update prompt. The other direction is `Welcome.features`, which switches on telemetry and the app log |
| role | A colour by purpose (`Role.PAGE`, `Role.CARD`, ...). The screen's theme gives each role its value |
| pastel | The accent a tile lights up in when it is on (`Pastel`). Stored in layouts by key |
| prediction | The vars a tap is expected to lead to, shown before Home Assistant confirms |
| template entity | A made-up `template.<16 hex>` id in the states map: Home Assistant's rendering of one free-form text template. Not one of Home Assistant's entities. The editor's entity list hides them |
| page rules | `Screen.pageRules`: the page opened on wake, and the home page by time of day. The document carries them and the tablet applies them |

## Run and check

Run against the demo home (no Home Assistant needed); see [DEMO.md](DEMO.md) for the variables:

```sh
./gradlew :server:installDist
REMOTE_SCREENS_DEMO=1 REMOTE_SCREENS_DATA=/tmp/rs-demo REMOTE_SCREENS_STATIC=editor/dist \
REMOTE_SCREENS_INGRESS_PORT=18099 REMOTE_SCREENS_PLAYER_PORT=18100 \
server/build/install/server/bin/server
```

Before committing server changes:

```sh
./gradlew :server:compileTestKotlin :server:test :server:detekt :detekt-rules:test
./gradlew :shared:test --tests '*ProjectRuleIndexTest*'
```

More checks are in [TESTING.md](TESTING.md).

## Cleanup still to come

The server cleanup runs in phases. Phase 0 added this page and Phase 1 renamed the session and render functions.
Phase 2 typed the tap verbs (`Verb`), notification presentation and `DeliveryStatus`. Phase 3 put the player's
capabilities in one `PlayerCapabilities`. Phase 4 split `PlayerRegistry`, `NotificationService` and `ScreenTicker` out
of `PlayerHub`. Phase 5 gave session state its owners (`SlotDocuments`, `SessionScreen`, `AlertState`) and gave each
session helper narrow constructor arguments, so `SessionHost` is gone. `PlayerSessionContext` stays as what `PlayerHub`
hands each `PlayerSession`, which splits it into the helpers' service bundles. Phase 6 slimmed `DocContext`: one
`overlays` list of `LiveOverlay`, `DocInputs` and `DocOutputs`, the bars in `render/chrome/`, and the dialogs drawn over
the bars behind `OverBarsLayer`, all checked by `GoldenRenderTest`. The Phase 2 follow-up made `PictureSlot.source` a
sealed `PictureSource` (attribute, map, QR, wallpaper file, camera, Home Assistant path, URL): `key()` gives the same
`attr:`, `map:`, `qr:` and `file:` strings as before and `parse` reads them back, so `PictureRepository` and
`BackgroundStore` no longer match prefixes. Phase 7 started the feature slices with music: `feature.music` owns its
verbs (`MusicActions`, registered through `ServerFeatures`), its UI store and its browse paging (`MusicData`, out of
`RenderDataRepository`), and the retired `primary_tab` verb is gone. Lights followed: `feature.lights` owns the
`lights_*` verbs (`LightsActions`), its UI store and its rooms (`LightsData`). Vacuum came next: `feature.vacuum` owns
the `vacuum_*` verbs (`VacuumActions`, out of `PanelUiActions`), its UI store and its rooms (`VacuumData`). Then
alarm: `feature.alarm` owns the `alarm_*` verbs (`AlarmActions`) and its UI store (`AlarmData`). The pin keys
(`code_digit`, `code_back`, `code_clear`) stay with the router, since every keypad types through them into the
tablet's `TapMemory`; `AlarmActions` reads and clears that code. RPI's alarm dialog is per tablet too
(`TapMemory.alarmNotices`, added to that tablet's render data by `LiveValues.forThisTablet`). The last slices went in together: `feature.energydashboard` (out of `data.energy` and
`RenderDataRepository`), `feature.calendar` (`handleCalendar` out of the router, with `CalendarAgendaStore` and
`CalendarMutations`), `feature.blinds`, `feature.cameras`, `feature.security` (`PanelUiActions` is gone) and
`feature.intercom`. The router now routes only cards, tile actions, favourites, events, the code keys and the alert;
every page's verbs belong to a feature. No slice imports `render` or another slice (`FeatureLayeringTest`).

Panel UI state is per tablet. Each tablet keeps its own page choices: the blinds and lights room and light dialog,
the camera, the security section, the energy period, the alarm zone, the vacuum, its Rooms dialog and selection, the
music browse type, listen mode and rows, and the calendar page's notice. They live in a `PanelUi`, which the session's
`TapMemory` gets from `PanelUiRegistry` by device id and screen id. A feature changes the one in `FeatureTap.panels`,
and `RenderDataRepository.loadForScreen` and `loadForCard` copy the tablet's own into the `RenderData` they return, so
a tap rebuilds and changes only the tablet that tapped. A screen made with the editor's Duplicate keeps its tiles' ids
but has its own screen id, so it starts from the defaults. Before, every store was one instance for the add-on and
tablets on the same screen (and a duplicated screen) shared these choices. That state lived in memory and survived a
tablet reconnecting, so the registry keeps it by device id: a tablet that reconnects finds its choices as it left
them. An add-on restart still starts every tablet from the defaults. Home Assistant's states, rooms, energy data, Music
Assistant queues and the calendar agenda stay shared. `PanelChoicesPerTabletTest` covers two tablets, a duplicated
screen and a reconnect.
