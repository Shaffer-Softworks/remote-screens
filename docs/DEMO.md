# Demo home

Run Remote Screens on your computer without Home Assistant. With `REMOTE_SCREENS_DEMO=1`, the server makes up a small
home with entities and a screen named **Living room tablet**. The screenshots use it too.

| You want to | Use |
| ----------- | --- |
| Look at the editor, or work on it | [The editor alone](#preview-the-vue-ui-without-a-backend): one command, nothing to build |
| Save changes, or show pages on a tablet | [The demo server](#start-it) |

> [!WARNING]
> Keep `REMOTE_SCREENS_MDNS=0` in the command below. Without it, the demo server announces itself on your network, and
> a tablet may connect to it instead of your add-on. One with an old app can lose its pairing that way.

## Preview the Vue UI without a backend

From `editor/`, run `npm run dev:mock` and open the local URL Vite prints.
No Gradle build, Home Assistant, or device is required. Vue changes update as you save.

This mode serves sample screens, tablets, ADB connection status, entities, and local icons.
The header identifies it as **UI preview · sample data**. Actions that would save changes,
send notifications, or operate devices return a preview-only message. It does not provide
working intercom calls or a full backend simulation. Restart with `npm run dev` to use the
real backend through `REMOTE_SCREENS_URL` (default `http://localhost:18099`).

## Start it

You need a built server (`./gradlew :server:installDist`) and a built editor (`cd editor && npm ci && npm run build`).

```sh
REMOTE_SCREENS_DEMO=1 REMOTE_SCREENS_MDNS=0 REMOTE_SCREENS_DATA=/tmp/rs-demo \
REMOTE_SCREENS_STATIC=editor/dist \
REMOTE_SCREENS_INGRESS_PORT=18099 REMOTE_SCREENS_PLAYER_PORT=18100 \
server/build/install/server/bin/server
```

| Variable | Purpose |
| -------- | ------- |
| `REMOTE_SCREENS_DEMO=1` | Use the made-up home instead of a Home Assistant token |
| `REMOTE_SCREENS_MDNS=0` | Do not announce the server to tablets. You give a tablet its address instead |
| `REMOTE_SCREENS_DATA` | Where `layouts.json` is stored (wipe the dir to reset) |
| `REMOTE_SCREENS_STATIC` | Editor UI files (`editor/dist`) |
| `REMOTE_SCREENS_INGRESS_PORT` | Editor HTTP port (default in Supervisor is chosen for you) |
| `REMOTE_SCREENS_PLAYER_PORT` | WebSocket port for tablets (Supervisor uses **8100**) |
| `REMOTE_SCREENS_APK` | Optional folder with `remote-screens.apk` + `version.json` so the editor can download / enroll |

Open the editor at <http://localhost:18099>. Only your computer can open it. The port for tablets, 18100, is open to your
network.

Tablets connect to `host:18100` (Android emulator usually `10.0.2.2:18100`; if that route is missing after a wipe, use
`adb reverse tcp:18100 tcp:18100` and point the player at `127.0.0.1:18100`).

In `version.json`, `{"versionCode": 100, "versionName": "0.1.0"}` is enough. `tools/package_addon.sh` writes both files.
Instead of building the editor, you can run `npm run dev` in `editor/`, which passes API calls on to the server.

## What the demo screen has

The fixture is [`DemoLayout`](../server/src/main/kotlin/tech/shaffersoftworks/remotescreens/server/data/homeassistant/demo/DemoLayout.kt)
(`id` = `demo`):

| Page | Kind |
| ---- | ---- |
| Home | Full home page (weather, next event, presence) |
| Living room | Grid of lights, climate, media, lock, scenes |
| Rooms | Covers, fan, graphs, … |
| More | Extra grid tiles (hidden; reached from Living room nav) |
| Extras | Newer domains (calendar, todo, timer, humidifier, …) |
| Compose | Free-form page (dial, countdown, QR, tabs, media bar, …) |
| Weather | Weather-focused page |
| Thermostat | Full climate / RPI-style thermostat page |
| Music | Music Assistant page |

Themes and the entity library come from the same demo home. Helper builders
(`lightsPage()`, `camerasPage()`, `blindsPage()`, `securityPage()`, `vacuumPage()`,
`energyDashboardPage()`, `assistPage()`, `alarmPage()`, `energyPage()`, …) stay available for tests, previews,
and documentation capture without sitting on the default demo screen.

## Pair a tablet or emulator

1. Install the debug player: `./gradlew :player:installDebug` (or `adb install` the APK).
2. Start it with the demo address, e.g.  
   `adb shell am start -n tech.shaffersoftworks.remotescreens.player/.MainActivity --es server 10.0.2.2:18100`
3. In the editor under **Tablets**, match the six-digit code and **Pair** to **Living room tablet**.

See [SCREENSHOTS.md](SCREENSHOTS.md) to retake documentation images from this setup.
