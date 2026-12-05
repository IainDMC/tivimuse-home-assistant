"""Exercise event delivery and clearing with a persistent stream, without media polling."""

import asyncio
import json
from unittest.mock import patch

from homeassistant.util import dt as dt_util

from custom_components.tivimuse.companion import CompanionStream


async def test_push_then_disconnect_clears_all_sessions(hass):
    release = asyncio.Event()
    received = asyncio.Event()
    cleared = asyncio.Event()
    packet = {
        "protocol": 1,
        "sessions": [
            {
                "protocol": 1,
                "package": "au.net.abc.iview",
                "title": "iview programme",
                "state": "playing",
                "position_ms": 12000,
                "duration_ms": 180000,
                "updated_at_ms": dt_util.utcnow().timestamp() * 1000,
            }
        ],
    }

    class Content:
        async def __aiter__(self):
            yield b"data: " + json.dumps(packet).encode() + b"\n"
            yield b": heartbeat\n\n"
            await release.wait()

    class Response:
        status = 200
        content = Content()

        async def __aenter__(self):
            return self

        async def __aexit__(self, *_):
            return False

    class Session:
        calls = 0

        def get(self, url, **kwargs):
            self.calls += 1
            assert url.endswith("/v1/events")
            assert kwargs["headers"]["Authorization"] == "Bearer private-test-key"
            return Response()

    session = Session()

    def changed():
        if stream.connected:
            received.set()
        elif received.is_set():
            cleared.set()

    stream = CompanionStream(hass, "192.0.2.1", 42992, "private-test-key", changed)
    with patch(
        "custom_components.tivimuse.companion.async_get_clientsession", return_value=session
    ):
        stream.start()
        await asyncio.wait_for(received.wait(), 2)
        assert stream.states["au.net.abc.iview"].attributes["media_title"] == "iview programme"
        assert session.calls == 1
        release.set()
        await asyncio.wait_for(cleared.wait(), 2)
        assert stream.states == {}
        await stream.stop()
