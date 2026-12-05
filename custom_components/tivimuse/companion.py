"""Event-driven media-session stream from TiviMuse Companion; no Cast or ADB polling."""

from __future__ import annotations

import asyncio
import json
import math
from datetime import datetime, timezone

import aiohttp
from homeassistant.components.media_player import MediaPlayerEntityFeature
from homeassistant.core import State
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.aiohttp_client import async_get_clientsession

from .api import base_url


def companion_state(data, entity_id):
    """Validate the wire contract before publishing any remote display fields."""
    if not isinstance(data, dict) or data.get("protocol") != 1:
        raise ValueError("Invalid companion protocol")
    if data.get("state") == "idle":
        return None
    if data.get("state") not in ("playing", "paused", "buffering"):
        raise ValueError("Invalid companion playback state")
    package, title = data.get("package"), data.get("title")
    if (
        not isinstance(package, str)
        or not package
        or not isinstance(title, str)
        or len(title) > 2048
    ):
        raise ValueError("Invalid companion metadata")
    numbers = [data.get(name) for name in ("position_ms", "duration_ms", "updated_at_ms")]
    if not all(
        type(value) in (int, float) and math.isfinite(value) and value >= 0 for value in numbers
    ):
        raise ValueError("Invalid companion timing")
    position, duration, updated = numbers
    timestamp = datetime.fromtimestamp(updated / 1000, timezone.utc)
    art = data.get("art_uri")
    revision = data.get("art_revision")
    if isinstance(revision, str) and len(revision) <= 64:
        art = f"tivimuse://companion/{package}/{revision}"
    actions = data.get("actions", 0)
    if type(actions) is not int or actions < 0:
        raise ValueError("Invalid companion actions")
    features = MediaPlayerEntityFeature(0)
    for action, feature in (
        (1, MediaPlayerEntityFeature.STOP),
        (2, MediaPlayerEntityFeature.PAUSE),
        (4, MediaPlayerEntityFeature.PLAY),
        (16, MediaPlayerEntityFeature.PREVIOUS_TRACK),
        (32, MediaPlayerEntityFeature.NEXT_TRACK),
        (256, MediaPlayerEntityFeature.SEEK),
    ):
        if actions & action:
            features |= feature
    return State(
        entity_id,
        data["state"],
        {
            "app_id": package,
            "app_name": data.get("app_name") or package,
            "media_title": title,
            "media_artist": str(data.get("artist") or ""),
            "media_content_id": str(data.get("media_id") or ""),
            "media_content_type": "video",
            "media_duration": duration / 1000,
            "media_position": min(position, duration) / 1000 if duration else position / 1000,
            "media_position_updated_at": timestamp,
            "entity_picture": art
            if isinstance(art, str)
            and art.startswith(("http://", "https://", "tivimuse://companion/"))
            else None,
            "companion_actions": data.get("actions", 0),
            "supported_features": features,
        },
    )


class CompanionStream:
    def __init__(self, hass, host, port, token, changed):
        self.hass, self.changed = hass, changed
        self.url = base_url(host, port)
        self.headers = {"Authorization": f"Bearer {token}"}
        self.state = None
        self.states = {}
        self.connected = False
        self._task = None
        self._closing = False
        self._images = {}

    def start(self):
        self._closing = False
        self._task = self.hass.async_create_background_task(
            self._listen(), "TiviMuse Companion events"
        )

    async def stop(self):
        self.close()
        if self._task:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
        self.connected = False
        self.state = None
        self.states = {}

    def close(self):
        self._closing = True
        if self._task:
            self._task.cancel()

    async def _listen(self):
        session = async_get_clientsession(self.hass)
        while True:
            try:
                async with session.get(
                    self.url + "/v1/events",
                    headers=self.headers,
                    timeout=aiohttp.ClientTimeout(total=None, connect=5, sock_read=35),
                ) as response:
                    if response.status != 200:
                        raise ValueError("Companion connection rejected")
                    async for line in response.content:
                        if len(line) > 65536:
                            raise ValueError("Companion event too large")
                        if not line.startswith(b"data: "):
                            continue
                        payload = json.loads(line[6:])
                        if not isinstance(payload, dict) or payload.get("protocol") != 1:
                            raise ValueError("Invalid companion envelope")
                        items = payload.get("sessions", [payload])
                        if not isinstance(items, list) or len(items) > 32:
                            raise ValueError("Invalid companion session list")
                        values = [
                            companion_state(item, "media_player.tivimuse_companion")
                            for item in items
                        ]
                        self.states = {
                            value.attributes["app_id"]: value
                            for value in values
                            if value is not None
                        }
                        self.connected = True
                        self.state = next(iter(self.states.values()), None)
                        self.changed()
            except (aiohttp.ClientError, asyncio.TimeoutError, ValueError, OverflowError, OSError):
                pass
            finally:
                self.connected = False
                self.state = None
                self.states = {}
                if not self._closing:
                    self.changed()
            await asyncio.sleep(5)

    async def command(self, command, source=None, **extra):
        source = source or self.state
        if not self.connected or source is None:
            raise HomeAssistantError("The companion has no active media session")
        attributes = source.attributes
        payload = {
            "command": command,
            "package": attributes["app_id"],
            "media_id": attributes["media_content_id"] or None,
            **extra,
        }
        try:
            async with async_get_clientsession(self.hass).post(
                self.url + "/v1/command",
                headers=self.headers,
                json=payload,
                timeout=aiohttp.ClientTimeout(total=6),
            ) as response:
                if response.status != 200:
                    raise HomeAssistantError(
                        "Companion rejected the control; the active video may have changed"
                    )
        except (aiohttp.ClientError, asyncio.TimeoutError) as error:
            raise HomeAssistantError("Cannot reach TiviMuse Companion") from error

    async def image(self, package, revision):
        key = (package, revision)
        if key in self._images:
            return self._images[key], "image/png"
        try:
            async with async_get_clientsession(self.hass).get(
                self.url + "/v1/artwork",
                params={"package": package},
                headers=self.headers,
                timeout=aiohttp.ClientTimeout(total=6),
            ) as response:
                if response.status != 200:
                    return None, None
                body = bytearray()
                async for chunk in response.content.iter_chunked(65536):
                    body.extend(chunk)
                    if len(body) > 2 * 1024 * 1024:
                        return None, None
                if not body.startswith(b"\x89PNG\r\n\x1a\n"):
                    return None, None
                if len(self._images) >= 8:
                    self._images.pop(next(iter(self._images)))
                self._images[key] = bytes(body)
                return bytes(body), "image/png"
        except (aiohttp.ClientError, asyncio.TimeoutError):
            return None, None
