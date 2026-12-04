"""Each tablet's speaker as a media player: Home Assistant media, text to speech and announcements."""

from __future__ import annotations

from typing import Any

from homeassistant.components import media_source
from homeassistant.components.media_player import (
    ATTR_MEDIA_ANNOUNCE,
    ATTR_MEDIA_EXTRA,
    BrowseMedia,
    MediaPlayerDeviceClass,
    MediaPlayerEntity,
    MediaPlayerEntityFeature,
    MediaPlayerState,
    MediaType,
    async_process_play_media_url,
)
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity_platform import AddConfigEntryEntitiesCallback

from .api import RemoteScreensError
from .coordinator import RemoteScreensConfigEntry
from .entity import RemoteScreensTabletEntity

FEATURES = (
    MediaPlayerEntityFeature.PLAY_MEDIA
    | MediaPlayerEntityFeature.MEDIA_ANNOUNCE
    | MediaPlayerEntityFeature.BROWSE_MEDIA
    | MediaPlayerEntityFeature.PLAY
    | MediaPlayerEntityFeature.PAUSE
    | MediaPlayerEntityFeature.STOP
    | MediaPlayerEntityFeature.VOLUME_SET
    | MediaPlayerEntityFeature.VOLUME_STEP
    | MediaPlayerEntityFeature.VOLUME_MUTE
)

STATES = {"playing": MediaPlayerState.PLAYING, "paused": MediaPlayerState.PAUSED}


async def async_setup_entry(
    hass: HomeAssistant, entry: RemoteScreensConfigEntry, async_add_entities: AddConfigEntryEntitiesCallback
) -> None:
    coordinator = entry.runtime_data
    known: set[str] = set()

    def add_new() -> None:
        # The add-on lists `media` only for a tablet whose app can play it.
        new = [
            d for d, p in coordinator.players.items()
            if p.get("screenId") and p.get("media") is not None and d not in known
        ]
        known.update(new)
        async_add_entities(TabletSpeaker(coordinator, d) for d in new)

    add_new()
    entry.async_on_unload(coordinator.async_add_listener(add_new))


class TabletSpeaker(RemoteScreensTabletEntity, MediaPlayerEntity):
    """Plays on the tablet; an announcement plays over whatever is playing and lowers it meanwhile."""

    _attr_device_class = MediaPlayerDeviceClass.SPEAKER
    _attr_supported_features = FEATURES
    _attr_media_content_type = MediaType.MUSIC

    def __init__(self, coordinator, device_id: str) -> None:
        super().__init__(coordinator, device_id, "speaker")

    @property
    def media(self) -> dict[str, Any]:
        return self.player.get("media") or {}

    @property
    def state(self) -> MediaPlayerState:
        if self.media.get("announcing"):
            return MediaPlayerState.PLAYING
        return STATES.get(self.media.get("state"), MediaPlayerState.IDLE)

    @property
    def volume_level(self) -> float | None:
        return self.media.get("volume")

    @property
    def is_volume_muted(self) -> bool | None:
        return self.media.get("muted")

    @property
    def media_title(self) -> str | None:
        return self.media.get("title")

    async def async_play_media(self, media_type: MediaType | str, media_id: str, **kwargs: Any) -> None:
        if media_source.is_media_source_id(media_id):
            media_id = (await media_source.async_resolve_media(self.hass, media_id, self.entity_id)).url
        # The tablet fetches the audio itself, so a path on Home Assistant becomes a full, signed address.
        url = async_process_play_media_url(self.hass, media_id)
        title = (kwargs.get(ATTR_MEDIA_EXTRA) or {}).get("title")
        action = "announce" if kwargs.get(ATTR_MEDIA_ANNOUNCE) else "play"
        await self._send({"action": action, "url": url, "title": title})

    async def async_browse_media(
        self, media_content_type: MediaType | str | None = None, media_content_id: str | None = None
    ) -> BrowseMedia:
        return await media_source.async_browse_media(
            self.hass,
            media_content_id,
            content_filter=lambda item: item.media_content_type.startswith("audio/"),
        )

    async def async_media_play(self) -> None:
        await self._send({"action": "resume"})

    async def async_media_pause(self) -> None:
        await self._send({"action": "pause"})

    async def async_media_stop(self) -> None:
        await self._send({"action": "stop"})

    async def async_set_volume_level(self, volume: float) -> None:
        await self._send({"action": "volume", "volume": volume})

    async def async_mute_volume(self, mute: bool) -> None:
        await self._send({"action": "volume", "muted": mute})

    async def _send(self, command: dict[str, Any]) -> None:
        try:
            await self.coordinator.client.media([self.device_id], {k: v for k, v in command.items() if v is not None})
        except RemoteScreensError as err:
            raise HomeAssistantError(str(err)) from err
