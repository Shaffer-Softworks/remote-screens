"""Buttons on each tablet: flash its name on screen, or send it its screen again."""

from __future__ import annotations

from collections.abc import Awaitable, Callable
from dataclasses import dataclass

from homeassistant.components.button import ButtonDeviceClass, ButtonEntity, ButtonEntityDescription
from homeassistant.const import EntityCategory
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity_platform import AddConfigEntryEntitiesCallback

from .api import RemoteScreensClient, RemoteScreensError
from .coordinator import RemoteScreensConfigEntry
from .entity import RemoteScreensTabletEntity


@dataclass(frozen=True, kw_only=True)
class TabletButtonDescription(ButtonEntityDescription):
    press_fn: Callable[[RemoteScreensClient, list[str]], Awaitable[None]]


TABLET_BUTTONS: tuple[TabletButtonDescription, ...] = (
    TabletButtonDescription(
        key="identify", device_class=ButtonDeviceClass.IDENTIFY, entity_category=EntityCategory.CONFIG,
        press_fn=lambda client, targets: client.identify(targets),
    ),
    TabletButtonDescription(
        key="reload", entity_category=EntityCategory.CONFIG,
        press_fn=lambda client, targets: client.reload(targets),
    ),
)


async def async_setup_entry(
    hass: HomeAssistant, entry: RemoteScreensConfigEntry, async_add_entities: AddConfigEntryEntitiesCallback
) -> None:
    coordinator = entry.runtime_data
    known: set[str] = set()

    def add_new() -> None:
        # Only a tablet with a screen gets buttons: the add-on ignores the rest.
        new = [d for d, p in coordinator.players.items() if p.get("screenId") and d not in known]
        known.update(new)
        async_add_entities(TabletButton(coordinator, d, description) for d in new for description in TABLET_BUTTONS)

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
