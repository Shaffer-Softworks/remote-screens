"""The intercom bridge between a dashboard card and the add-on's port 8766."""

from __future__ import annotations

from aiohttp import ClientResponseError
from homeassistant.core import HomeAssistant
from unittest.mock import AsyncMock, MagicMock, patch

from custom_components.remote_screens.const import INTERCOM_PORT


async def setup(hass: HomeAssistant, entry) -> None:
    entry.add_to_hass(hass)
    assert await hass.config_entries.async_setup(entry.entry_id)
    await hass.async_block_till_done()


def upstream_socket() -> MagicMock:
    socket = MagicMock()
    socket.closed = False
    socket.__aiter__.return_value = iter(())
    socket.close = AsyncMock()
    socket.send_str = AsyncMock()
    return socket


async def test_the_bridge_sends_the_api_key(hass: HomeAssistant, hass_ws_client, client: AsyncMock, entry) -> None:
    await setup(hass, entry)
    session = MagicMock()
    session.ws_connect = AsyncMock(return_value=upstream_socket())
    with patch("custom_components.remote_screens.intercom.async_get_clientsession", return_value=session):
        ws = await hass_ws_client(hass)
        await ws.send_json({"id": 1, "type": "remote_screens/intercom/subscribe", "session": "card-1"})
        result = await ws.receive_json()

    assert result["success"], result
    url = session.ws_connect.call_args.args[0]
    assert url == f"ws://127.0.0.1:{INTERCOM_PORT}/webrtc"
    assert session.ws_connect.call_args.kwargs["headers"] == {"Authorization": "Bearer key"}


async def test_a_refused_key_is_reported_to_the_card(
    hass: HomeAssistant, hass_ws_client, client: AsyncMock, entry
) -> None:
    await setup(hass, entry)
    session = MagicMock()
    session.ws_connect = AsyncMock(side_effect=ClientResponseError(MagicMock(), (), status=401))
    with patch("custom_components.remote_screens.intercom.async_get_clientsession", return_value=session):
        ws = await hass_ws_client(hass)
        await ws.send_json({"id": 1, "type": "remote_screens/intercom/subscribe", "session": "card-1"})
        result = await ws.receive_json()

    assert not result["success"]
    assert result["error"]["code"] == "connect_failed"
