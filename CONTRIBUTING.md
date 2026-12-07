# Contributing

## Prerequisites

- JDK **21**
- Android SDK (player app)
- Android CLI (`android`), dev channel. `./scripts/install-android-cli.sh` installs it to `~/.local/bin`.
  Agents in this repo follow `.cursor/skills/android-cli` (same text as `.agents/skills/android-cli`).
- Node **24** (editor)
- Python **3.13** (integration tests, catalogue tools)

Player work can use the Android skills in `.cursor/skills/` (the same copies are in `.agents/skills/`): `android-permissions-security`, `android-intent-security`, `anr-audit-and-fix`, `jetpack-compose-performance`, and `android-profiler`.

## Day-to-day

```sh
./gradlew :shared:test :server:test
./gradlew :server:installDist
./gradlew :player:assembleDebug
cd editor && npm ci && npm test && npm run build
python -m pip install -r requirements_test.txt && python -m pytest
```

Run without Home Assistant using the [demo home](docs/DEMO.md). Retake docs images with
[docs/SCREENSHOTS.md](docs/SCREENSHOTS.md).

## Server UI previews

Build `:preview:assembleDebug`, then open a preview file under `preview/src/main/kotlin` in Android Studio
and select **Split** or **Design**. The previews use server-generated documents and local demo data;
no running server or Home Assistant connection is needed.

```sh
./gradlew :preview:assembleDebug
./gradlew :preview:assembleDebug -PpreviewFilter=climate
```

Rebuild after editing server renderers or fixtures, then refresh the preview. Build without `previewFilter`
to restore the full gallery. See [the preview guide](preview/README.md) for gallery files, fixture locations,
coverage checks and limitations.

Before submitting rendering changes, run the checks in [Testing](docs/TESTING.md), inspect relevant light/dark
previews, and verify interactive behavior on a device. The server's standard Detekt task includes the
`src/preview` source set.

## Catalogue

Domain tiles and cards are YAML under `catalogue/`. Regenerate Kotlin/TS with
`tools/generate_catalogue.py` after edits.

## Releases

### Add-on and player app

1. Run [the release workflow](.github/workflows/addon.yml) from **Actions → Release → Run workflow** on
   `main` and enter the new version (e.g. `0.1.14`). You do not need to bump version files first.
2. The workflow tags `v<version>` on the current `main` tip, builds the signed player app (stamping that
   version into the build), packages the add-on, pushes
   `ghcr.io/<owner>/remote-screens-{amd64,aarch64}`, and attaches the APK and `remote_screens.zip` to the
   GitHub release.
3. When `main` still has an older `addon/VERSION` / `config.yaml`, it opens a sync PR so those files (and a
   changelog stub, if missing) match the tag. Merge that PR so the repo stays aligned with the published
   add-on. Optionally edit the changelog in that PR for curated notes next time.

You can still push tag `v<version>` yourself; the same build runs, and a sync PR is opened if needed.

For curated GitHub release notes, add a `## <version>` section to `addon/CHANGELOG.md` on `main` before
step 1; otherwise the release uses GitHub’s generated notes.

### HACS integration

The integration versions on its own, with the same kind of release used in the other HACS repositories.

1. Run [Create HACS release](.github/workflows/hacs-release.yml) from **Actions → Create HACS release → Run
   workflow**. Enter the integration semver (a leading `v` is ignored).
2. The workflow bumps `custom_components/remote_screens/manifest.json` on branch `release/hacs-<version>`
   when that file is not already at that version, publishes tag `<version>` (not `v<version>`) with
   `remote_screens.zip`, and opens a pull request when the manifest changed. Add-on tags stay `v*`, so
   `0.1.51` does not collide with `v0.1.51`. It does not build the player app or the add-on image, and it
   does not take the GitHub **Latest** badge (that stays on the player-app release).
3. Merge the manifest pull request after checks pass.

HACS installs `remote_screens.zip` from the newest published release. Add-on releases attach that zip too,
so a later add-on publish still has the asset. Merge the integration manifest pull request before the next
add-on release if you want that zip to include the bump.

Optional repository secret `WORKFLOW_TRIGGER_TOKEN` (a PAT with contents and pull requests) lets the
manifest pull request start checks the way a normal PR does. Without it, the workflow still opens the PR
when Actions is allowed to, and it dispatches CI on the tag.

Tablets only accept an update signed with the key the app was first installed with, so every release must use
the same key. The workflow reads it from these repository secrets:

| Secret | What |
| ------ | ---- |
| `PLAYER_KEYSTORE_BASE64` | The keystore, base64 encoded |
| `PLAYER_KEYSTORE_PASSWORD` | Its password |
| `PLAYER_KEY_ALIAS` | The key's alias |
| `PLAYER_KEY_PASSWORD` | The key's password |

## A dev add-on beside the store one

`tools/deploy_ha_dev.sh` packages this checkout and uploads it to the Samba share `local_apps/remote_screens` as
**Remote Screens dev** (slug `local_remote_screens`). It is meant to run while the store add-on is still running.
Both use the host network, so the dev build does not take the store ports.

Set `HA_SAMBA_PASSWORD` (from the Samba add-on's options; do not commit it). Optionally set `HA_SAMBA_HOST`,
`HA_SAMBA_USER`, `HA_SAMBA_WORKGROUP`, and `HA_URL` plus `HA_TOKEN` so the script can ask the Supervisor to rebuild.
`--upload-only` skips packaging. `--no-rebuild` never rebuilds. `--env FILE` sources that file first (the script
also sources `/tmp/ha-samba.env` when it is there). The upload needs `ha_samba.py`, either `HA_SAMBA_CLI` or
`~/.cursor/skills/ha-samba-files/scripts/ha_samba.py`.

The uploaded `config.yaml` drops the container `image:` line and sets:

| | Store add-on | Dev add-on |
| --- | --- | --- |
| Player port | 8100 | 8200 (`DEV_PLAYER_PORT`) |
| Intercom port | 8766 | 8866 (`DEV_INTERCOM_PORT`) |
| mDNS name | Remote Screens | Remote Screens dev |
| Discovery | on | `REMOTE_SCREENS_DISCOVERY=0` |

Discovery stays off because the integration keeps a single config entry. A second add-on that announced itself
would take that entry over (`ServerConfig.isDiscoveryEnabled`).

Point a test tablet at the dev add-on:

```sh
adb shell am start -n tech.shaffersoftworks.remotescreens.player/.MainActivity \
  --es server <home-assistant-ip>:8200
```

A current player reads the intercom port from `ServerMessage.IntercomConfig`, so signaling on this build is 8866.
An older player ignores that field and still opens 8766.

The script deploys the server, the editor and the APK. It does not update `custom_components/remote_screens/`.
Copy that tree into Home Assistant's `custom_components` and restart for an integration change. The same
`addon/VERSION` is a rebuild; bump `addon/VERSION` and `addon/config.yaml` when you want a store-style update.
With no APK path, the script reuses `player/build/outputs/apk/release/player-release.apk` or an APK already in
`addon/dist`. After a player change, assemble the release first and pass that APK, or the add-on will keep serving
the previous one.

## Docs

- User guide in-repo: [`addon/DOCS.md`](addon/DOCS.md) (also shown in the Supervisor add-on panel)
- Deep guide: [GitHub Wiki](https://github.com/Shaffer-Softworks/remote-screens/wiki)
- Server flows, document model, tile rules, templates, page rules and glossary: [`docs/SERVER.md`](docs/SERVER.md)
- Remote Compose notes: [`docs/REMOTE_COMPOSE.md`](docs/REMOTE_COMPOSE.md)
- Notifications: [`docs/NOTIFICATIONS.md`](docs/NOTIFICATIONS.md)
- Intercom: [`docs/INTERCOM.md`](docs/INTERCOM.md)
- ADB tasks and editor tablet management: [`docs/ADB.md`](docs/ADB.md)
- Screen orientation and large-tablet wake: [`docs/ORIENTATION.md`](docs/ORIENTATION.md)
- Verification: [`docs/TESTING.md`](docs/TESTING.md)
- Server UI previews: [`preview/README.md`](preview/README.md)

The wiki is a separate Git repository (`https://github.com/Shaffer-Softworks/remote-screens.wiki.git`).
When changing user-facing behavior, update the relevant repository guide and wiki page together, including
Home and sidebar links for new pages. Keep notification and intercom wiki guides aligned with their `docs/`
counterparts. Validate relative links in the repository and page links in the wiki before publishing.
