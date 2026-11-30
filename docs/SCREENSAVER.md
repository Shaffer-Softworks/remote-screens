# Photo screensaver

After `standbyMinutes`, a screen with the screensaver on shows photos at day or night brightness. It does not
dim. `screensaver.minutes` above 0 then uses the existing screen-off path. `0` leaves the photos up. The
user-facing steps are in [addon/DOCS.md](../addon/DOCS.md#screensaver).

Off by default. A player that omits capability `screensaver` keeps dimming and screen-off. The add-on fetches
the pictures. A slide is `ServerMessage.ScreensaverPhoto` and does not rebuild the Remote Compose document.

## Where it lives

| Piece | Role |
| --- | --- |
| `ScreensaverSettings` in `shared/.../Layout.kt` | `enabled`, `minutes` (default 30, max 240), `source` (`ha` or `immich`), `mediaId`, `immichUrl`, `immichApiKey`, `immichAlbum`, `seconds` (5–120, default 20), `weatherEntity` |
| `ScreenPanel.vue` | Standby section. With the screensaver on, the standby label is the delay before the photos |
| `ScreensaverPhotos` | Lists slides and encodes one JPEG |
| `ScreensaverFeed` | One feed per capable session: polls weather about every 5 s and sends it when it changes, refreshes the playlist about every hour, and prefetches the next slide while the photos are up |
| `ScreensaverOverlay` | Full-bleed photo, clock, weather chip. The first touch is consumed |

`ScreenSettings.forPlayer()` clears `immichApiKey` on the way to the tablet. `keepingSecrets` puts the stored
key back when the tablet saves settings without one. The integration switch `screensaver` patches
`{"screensaver":{"enabled": bool}}`. `ScreenService.patchSettings` deep-merges that object, so the rest of the
screensaver, including the key, stays. `ScreenServiceTest.patchKeepsTheImmichKeyWhenTheScreensaverSwitchChanges`
locks that.

`ScreenSettings.wantsScreenOff()` is true when standby screen-off is on, and also when the screensaver is on
with `minutes` above 0. The tablet then offers **Allow turning the screen off in standby**. Face wake still
skips `lockNow` and uses the software blackout, because the camera often dies with the panel off. Face
listening runs while the photos are up, since the panel is still on.

## When the player shows it

`PlayerViewModel` starts the photos when `screensaver.enabled` and `standbyMinutes` is above 0, and does not
call `setAwake(false)` for that. After `screensaver.minutes` above 0 it does call `setAwake(false)`.

A touch, `Wake`, a card, Assist entering a turn, proximity, and face call `onUserInteraction`, which hides
the photos and restarts both clocks. An alert hides the photos; one with `wakeOnShow` also restarts the
clocks. `onServerSettings` restarts the clocks when `standbyMinutes`, `backToHomeSeconds`, or the screensaver
enable or timeout changes. A settings push is not a touch. Disabling the screensaver, or setting
`standbyMinutes` to 0, hides photos that are already up.

The player reports `PlayerMessage.Screensaver(showing)` so the feed can prefetch the next slide. It keeps the
current JPEG until the next one has decoded.

## Photos

Home Assistant: `media_source/browse_media` and `media_source/resolve_media`. Image files only, in the named
folder and one level of subfolders. A blank `mediaId` is an empty list.

Immich: the add-on calls the server with `x-api-key`.

- A blank album is `POST /api/search/metadata` and omits `albumIds` (`ScreensaverCatalog.metadataSearch`).
- A named album is `GET /api/albums`, then the same search with that album id. The name matches
  `albumName` without regard to case. Immich 3.4 no longer includes the photos on `GET /api/albums/{id}`.
- The search asks for type `IMAGE` and `isArchived: false`, up to 500 assets. Videos are skipped.
- Each slide is `GET /api/assets/{id}/thumbnail?size=preview`, which is JPEG. `size=thumbnail` is WebP, and
  `ImageIO.read` drops it.

A non-success Immich response returns null and is not logged, so a bad key, a refused search, or an album
name that matches nothing looks like an empty library. `Screensaver list failed` is only an exception. An
empty list retries about every 30 seconds. The overlay still shows the clock and weather on a dark background.

`ImageEncoder` resizes (long edge capped near 1920, otherwise the tablet size) and center-crops. The list is
shuffled once per refresh. The add-on prefetches the next slide while one is showing, and one slide while the
dashboard is idle.

## Overlay

`ScreensaverOverlay` fades the photo in, then crossfades after the next JPEG has decoded. The clock and the
weather chip use the photo's drift (`chromeDrift`), so the type moves with the picture: the clock down, the
chip up. The clock is `formatScreensaverTime` (`FormatStyle.SHORT`, `Locale.getDefault()`), so 12-hour and
24-hour follow the tablet. The date is `formatScreensaverDate` (`EEEE, MMM d`) in that locale.

The weather icon is a PNG rendered on the server from the coloured Home Assistant weather art, sent on
`ServerMessage.ScreensaverWeather` when the condition or temperature changes. A blank `weatherEntity` sends
no chip.

## Check

```sh
./gradlew :shared:test --tests '*Screensaver*' \
  :server:test --tests '*ScreensaverCatalogTest' \
  :player:testDebugUnitTest --tests '*ScreensaverClockTest'
```
