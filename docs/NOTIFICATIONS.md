# Device notifications

| A banner | An alert |
| --- | --- |
| ![A banner over the page](screenshots/player-banner.png) | ![An alert with a camera and buttons](screenshots/player-alert.png) |
| Small, and the page stays usable | Covers the page, with an optional camera and buttons |

**The shortest way to send one** from an automation or **Developer tools → Actions**:

```yaml
action: remote_screens.send_notification
data:
  all: true
  title: Laundry is ready
  presentation: banner
```

**Jump to:** [what you need](#update-all-three-components) · [how they look](#appearance) ·
[the list of past notifications](#notification-center) · [more examples](#home-assistant) ·
[API](#api-and-compatibility)

Send a silent banner or modal alert from **Tablets → Send notification**, a tablet's menu,
or Home Assistant's `remote_screens.send_notification` action. Delivery uses the existing local
player connection; no cloud account or Android notification permission is needed.

Choose individual tablets, all tablets showing selected screens, or explicitly **All paired tablets**.
Selecting one tablet reaches only that tablet, even when others show the same screen. Overlapping
recipients are deduplicated. Offline paired tablets are **queued** in the add-on and flushed when
they reconnect, for as long as the notification's duration (or up to one hour for until-acknowledged
alerts). The queue is in memory only, so an add-on restart drops pending items. The notification log
marks a copy that never reached its tablet **Expired** (it ran out of time, or the add-on restarted) or
**Replaced** (a newer notification with the same tag or presentation took its place).

## Update all three components

This feature changes three separately installed components:

1. Update the Remote Screens add-on (server and editor).
2. Update the Remote Screens integration through HACS, then restart Home Assistant. For a manual
   development install, copy `custom_components/remote_screens/` from
   [remote-screens-ha](https://github.com/Shaffer-Softworks/remote-screens-ha) into HA's
   `/config/custom_components/remote_screens/` before restarting.
3. Install the updated player APK on tablets for banners and alerts with wake disabled.

`tools/deploy_ha_dev.sh` deploys the server/editor/APK bundle only; it does not update the HA custom integration.
An app rebuild or integration reload alone does not load newly changed Python modules.
After restarting HA, verify `remote_screens.send_notification` appears in Developer tools → Actions.
If HA reports “Action not found,” check that the updated custom integration has been installed and HA restarted.

## Appearance

- **Banner:** dashboard stays interactive outside the banner. Default duration: 10 seconds.
- **Alert:** modal above the dashboard, with optional camera and up to two buttons. Default duration: 30 seconds.
- **Until acknowledged:** alert timeout 0. Without custom buttons, an Acknowledge button is added.
  Close, outside tap, and Back dismiss without acknowledging.
- **Wake screen:** off by default. Enable to wake a connected tablet from standby. Notifications are silent.

**ESP32 panels** show banners and alerts too, drawn for their small glass: an alert fills it, and a banner is a card at
the top. The add-on draws both, so the panel needs no new firmware. A panel leaves out the camera, and it has no
notification shade. The time of an alert stands still while the panel is not connected.

One banner and one alert can exist on a tablet. New messages replace the previous message of the
same presentation. An alert hides a banner; the banner's expiry continues while hidden.
Reconnection clears any banner that was already on the tablet, then delivers queued offline
notifications (at most one pending banner and one pending alert per tablet; the same `tag`
replaces an earlier queued item). Wake is kept only for items queued within the last five minutes.

## Notification center

| On the tablet | In the editor |
| --- | --- |
| ![The list of notifications on a tablet](screenshots/player-shade.png) | ![The Notifications tab in the editor](screenshots/notifications.png) |

Every banner, alert and spoken announcement is logged with what each tablet did with it: sent,
queued, offline, pressed a button, acknowledged, closed or played. The log is kept in the add-on's
data folder for 7 days by default (1–90 in its settings).

- **Editor:** the **Notifications** tab lists the log with one column per tablet, filters, and
  per-notification detail (buttons pressed, each tablet's timeline, Clear everywhere, Send again,
  Copy as service call). Its badge counts what is new since your last visit. **Settings** there
  sets retention, whether spoken announcements are logged, the pull tab, and which tablets get the shade.
- **Tablet:** a shade lists that tablet's notifications (Needs you, Today, Earlier) with their buttons,
  Acknowledge, a × per row, Mark read and Clear all. Swipe down from the top edge to open it, or tap
  the notification bell in the top bar (with the unread count, red while an alert still needs
  someone). On a screen without a top bar, a pull tab at the top right takes the bell's place. Turn
  off **Notifications** in a screen's top bar settings to show neither, with or without the top bar;
  the swipe still works. Tablets need a player app with the shade; older
  apps keep banners and alerts only, and an app with the shade but without the top bar bell keeps the pull tab
  (turning the tab off there turns the swipe off too).

## Home Assistant

Choose screen/tablet devices in the action editor. For example:

```yaml
action: remote_screens.send_notification
data:
  screens:
    - YOUR_TABLET_DEVICE_REGISTRY_ID
  title: Laundry is ready
  message: The washing machine has finished.
  presentation: banner
  timeout: 10
  wake: true
response_variable: notification_result
```

To broadcast, omit `screens` and set `all: true`. An empty selection alone never broadcasts
with this new action. A screen selection reaches all its paired tablets.

A persistent alert with an action:

```yaml
action: remote_screens.send_notification
data:
  all: true
  title: Garage door is open
  message: Please check the garage before leaving.
  presentation: alert
  level: warning
  timeout: 0
  wake: true
  tag: garage
  buttons:
    - title: Acknowledge
      action: acknowledge
```

Buttons fire the existing `remote_screens_alert_action` event with `action`, optional `tag`,
`screen`, and `device`. An optional `service: domain.service` and `data` object use the
existing server-side Home Assistant action handling. Camera entities are supported on alerts only.

The response contains `devices`, with `deviceId`, `name`, and `status` for each recipient:
`sent`, `queued`, `unsupported`, or `failed`. Sent means dispatched to the connection,
not displayed or read. Queued means the tablet was offline and the add-on will flush on
reconnect within the TTL. An empty screen can produce an empty result.

## API and compatibility

The editor uses `POST /api/notifications` through ingress. The integration uses
`POST /integration/notifications` with its existing bearer API key. Both accept:

```json
{
  "title": "Laundry is ready",
  "message": "The washing machine has finished.",
  "targets": ["tablet-device-id"],
  "presentation": "banner",
  "timeout": 10,
  "wake": false
}
```

Targets can be screen ids or player device ids. Use `all: true` instead of targets for broadcast.
Title is required (100 characters maximum); message is limited to 500. Levels are `info`,
`warning`, and `danger`. Duration is 1–3600 seconds for banners and 0–3600 for alerts.
Optional fields: `icon`, `tag`, `camera`, and `buttons` (up to two).

Players advertise the `notifications` capability. Older players report unsupported for banners
and alerts with wake disabled, because they cannot honor silent display without waking.
Wake-enabled modal alerts continue to work on older players.

Existing `remote_screens.show_alert`, `/alert` APIs, and alert events keep their defaults and
wake behavior. Legacy empty recipient lists still broadcast. Selecting a tablet in legacy HA
services now correctly targets that tablet.
