"""Each tablet's speaker as a media player."""

from __future__ import annotations

from unittest.mock import AsyncMock

import pytest

from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError

from custom_components.remote_screens.api import RemoteScreensError

from .test_init import setup

SPEAKER = "media_player.pixel_tablet_speaker"
TTS_URL = "http://homeassistant.local:8123/api/tts_proxy/abc.mp3"


@pytest.fixture
def speaker(client: AsyncMock) -> AsyncMock:
    """The tablet's app can play media, and is playing the radio."""
    client.players_data[0]["media"] = {
        "state": "playing", "title": "Radio", "announcing": False, "volume": 0.4, "muted": False,
    }
    return client


async def test_a_tablet_that_can_play_has_a_speaker(hass: HomeAssistant, speaker: AsyncMock, entry) -> None:
    await setup(hass, entry)
    state = hass.states.get(SPEAKER)

    assert state.state == "playing"
    assert state.attributes["media_title"] == "Radio"
    assert state.attributes["volume_level"] == 0.4
    assert state.attributes["device_class"] == "speaker"


async def test_an_older_app_has_no_speaker(hass: HomeAssistant, client: AsyncMock, entry) -> None:
    await setup(hass, entry)

    assert hass.states.get(SPEAKER) is None


async def test_an_announcement_reaches_only_that_tablet(hass: HomeAssistant, speaker: AsyncMock, entry) -> None:
    await setup(hass, entry)

    await hass.services.async_call(
        "media_player",
        "play_media",
        {"entity_id": SPEAKER, "media_content_type": "music", "media_content_id": TTS_URL, "announce": True},
        blocking=True,
    )

    speaker.media.assert_awaited_with(["tablet-1"], {"action": "announce", "url": TTS_URL})


async def test_play_pause_stop_and_volume_reach_the_add_on(hass: HomeAssistant, speaker: AsyncMock, entry) -> None:
    await setup(hass, entry)

    async def call(service: str, **data) -> dict:
        await hass.services.async_call("media_player", service, {"entity_id": SPEAKER, **data}, blocking=True)
        return speaker.media.await_args.args[1]

    assert await call("media_pause") == {"action": "pause"}
    assert await call("media_play") == {"action": "resume"}
    assert await call("media_stop") == {"action": "stop"}
    assert await call("volume_set", volume_level=0.7) == {"action": "volume", "volume": 0.7}
    assert await call("volume_mute", is_volume_muted=True) == {"action": "volume", "muted": True}


async def test_an_announcement_shows_as_playing(hass: HomeAssistant, speaker: AsyncMock, entry) -> None:
    speaker.players_data[0]["media"] = {"state": "idle", "announcing": True, "volume": 0.4}
    await setup(hass, entry)

    assert hass.states.get(SPEAKER).state == "playing"


async def test_a_speaker_the_add_on_cannot_reach_raises(hass: HomeAssistant, speaker: AsyncMock, entry) -> None:
    await setup(hass, entry)
    speaker.media.side_effect = RemoteScreensError("Cannot reach the add-on")

    with pytest.raises(HomeAssistantError):
        await hass.services.async_call("media_player", "media_stop", {"entity_id": SPEAKER}, blocking=True)
