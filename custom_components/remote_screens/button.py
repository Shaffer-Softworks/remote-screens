"""Buttons on each tablet: wake its screen, flash its name on screen, send it its screen again, or restart its app."""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from homeassistant.components.button import ButtonDeviceClass, ButtonEntity, ButtonEntityDescription
from homeassistant.const import EntityCategory
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity_platform import AddConfigEntryEntitiesCallback
from typing import Any

from .api import RemoteScreensClient, RemoteScreensError
from .coordinator import RemoteScreensConfigEntry
from .entity import RemoteScreensTabletEntity


@dataclass(frozen=True, kw_only=True)
class TabletButtonDescription(ButtonEntityDescription):
    press_fn: Callable[[RemoteScreensClient, list[str]], Awaitable[None]]
    # Whether a tablet gets this button, from its player status. A tablet keeps a button once it has one.
    exists_fn: Callable[[dict[str, Any]], bool] = lambda player: True


TABLET_BUTTONS: tuple[TabletButtonDescription, ...] = (
    # The same wake as remote_screens.wake: it brings back a tablet in standby or with its screen off.
    TabletButtonDescription(
        key="wake",
        press_fn=lambda client, targets: client.wake(targets),
    ),
    TabletButtonDescription(
        key="identify", device_class=ButtonDeviceClass.IDENTIFY, entity_category=EntityCategory.CONFIG,
        press_fn=lambda client, targets: client.identify(targets),
    ),
    TabletButtonDescription(
        key="reload", entity_category=EntityCategory.CONFIG,
        press_fn=lambda client, targets: client.reload(targets),
    ),
    TabletButtonDescription(
        key="restart_app", device_class=ButtonDeviceClass.RESTART, entity_category=EntityCategory.CONFIG,
        press_fn=lambda client, targets: client.restart(targets),
        # Only an app that can restart itself says so, and only while it is online.
        exists_fn=lambda player: bool(player.get("canRestart")),
    ),
)


async def async_setup_entry(
    hass: HomeAssistant, entry: RemoteScreensConfigEntry, async_add_entities: AddConfigEntryEntitiesCallback
) -> None:
    coordinator = entry.runtime_data
    known: set[tuple[str, str]] = set()

    def add_new() -> None:
        # Only a tablet with a screen gets buttons: the add-on ignores the rest.
        new = [
            (d, description)
            for d, p in coordinator.players.items()
            if p.get("screenId")
            for description in TABLET_BUTTONS
            if description.exists_fn(p) and (d, description.key) not in known
        ]
        known.update((d, description.key) for d, description in new)
        async_add_entities(TabletButton(coordinator, d, description) for d, description in new)

    add_new()
    entry.async_on_unload(coordinator.async_add_listener(add_new))


class TabletButton(RemoteScreensTabletEntity, ButtonEntity):
    entity_description: TabletButtonDescription

    def __init__(self, coordinator, device_id: str, description: TabletButtonDescription) -> None:
        super().__init__(coordinator, device_id, description.key)
        self.entity_description = description

    async def async_press(self) -> None:
        try:
            await self.entity_description.press_fn(self.coordinator.client, [self.device_id])
        except RemoteScreensError as err:
            raise HomeAssistantError(str(err)) from err
