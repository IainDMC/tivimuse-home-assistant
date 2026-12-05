"""Local TiviMuse media player integration."""

from __future__ import annotations

from dataclasses import dataclass

from homeassistant.config_entries import ConfigEntry
from homeassistant.const import CONF_HOST, CONF_PORT, Platform
from homeassistant.exceptions import ConfigEntryAuthFailed, ConfigEntryNotReady
from homeassistant.helpers.aiohttp_client import async_get_clientsession
from homeassistant.helpers.update_coordinator import UpdateFailed

from .api import DeviceUnavailable, InvalidAuth, TiviMuseClient, TiviMuseError
from .const import CONF_TOKEN
from .coordinator import TiviMuseCoordinator
from .web_manager import async_register_web_manager


@dataclass
class RuntimeData:
    coordinator: TiviMuseCoordinator
    native: object = None
    display: object = None
    options: dict = None


DISPLAY_PLATFORMS = [
    Platform.SWITCH,
    Platform.SELECT,
    Platform.NUMBER,
    Platform.BUTTON,
    Platform.SENSOR,
]
PLATFORMS = [Platform.MEDIA_PLAYER, *DISPLAY_PLATFORMS]


async def async_setup_entry(hass, entry: ConfigEntry) -> bool:
    client = TiviMuseClient(
        async_get_clientsession(hass),
        entry.data[CONF_HOST],
        entry.data[CONF_PORT],
        entry.data[CONF_TOKEN],
    )
    disconnected = False
    try:
        info = await client.info()
    except InvalidAuth as error:
        raise ConfigEntryAuthFailed(str(error)) from error
    except DeviceUnavailable as error:
        if not entry.options.get("combined_display"):
            raise ConfigEntryNotReady(str(error)) from error
        # Nuvio and SmartTube must remain usable while the native app is closed.
        info = {"device_id": entry.unique_id, "protocol": 1}
        client.device_id = entry.unique_id
        disconnected = True
    except TiviMuseError as error:
        raise ConfigEntryNotReady(str(error)) from error
    if entry.unique_id != info["device_id"]:
        raise ConfigEntryNotReady("A different TiviMuse installation is at this address")
    coordinator = TiviMuseCoordinator(hass, entry, client, info)
    if disconnected:
        coordinator.async_set_updated_data({"state": "idle"})
        coordinator.async_set_update_error(UpdateFailed("TiviMuse is not reachable"))
    else:
        await coordinator.async_config_entry_first_refresh()
    entry.runtime_data = RuntimeData(coordinator, options=dict(entry.options))
    if info.get("web_manager_sign_in"):
        await async_register_web_manager(hass)
    await hass.config_entries.async_forward_entry_setups(entry, [Platform.MEDIA_PLAYER])
    await hass.config_entries.async_forward_entry_setups(entry, DISPLAY_PLATFORMS)
    coordinator.start()
    entry.async_on_unload(entry.add_update_listener(async_reload_entry))
    return True


async def async_reload_entry(hass, entry):
    runtime = entry.runtime_data
    changed = {
        key
        for key in runtime.options.keys() | entry.options.keys()
        if runtime.options.get(key) != entry.options.get(key)
    }
    if runtime.display and not changed.intersection(
        {"combined_display", "source_entity", "app_entity", "companion_enabled", "companion_port", "companion_token"}
    ):
        runtime.options = dict(entry.options)
        runtime.display.options = entry.options
        runtime.display.refresh_artwork(
            clear_cache=bool(
                changed.intersection(
                    {"tmdb_token", "tmdb_language", "tmdb_enabled", "tmdb_minimum_match"}
                )
            )
        )
        return
    await hass.config_entries.async_reload(entry.entry_id)


async def async_unload_entry(hass, entry: ConfigEntry) -> bool:
    if await hass.config_entries.async_unload_platforms(entry, PLATFORMS):
        await entry.runtime_data.coordinator.stop()
        return True
    return False
