"""The companion uses push events, clears on disconnect, and routes exact media controls."""

import pytest
from homeassistant.components.media_player import MediaPlayerEntityFeature
from homeassistant.util import dt as dt_util

from custom_components.tivimuse.companion import CompanionStream, companion_state


def event(package="au.net.abc.iview", **changes):
    return {
        "protocol": 1,
        "package": package,
        "title": "Test programme",
        "artist": "Episode 1",
        "state": "playing",
        "position_ms": 125000,
        "duration_ms": 1800000,
        "updated_at_ms": dt_util.utcnow().timestamp() * 1000,
        "media_id": "episode-1",
        "actions": 263,
        "art_uri": "https://example.com/art.jpg",
        **changes,
    }


def test_session_timing_artwork_and_any_player():
    value = companion_state(event(), "media_player.test")
    assert value.attributes["app_id"] == "au.net.abc.iview"
    assert value.attributes["media_position"] == 125
    assert value.attributes["media_duration"] == 1800
    assert value.attributes["media_position_updated_at"].tzinfo is not None
    assert value.attributes["supported_features"] & MediaPlayerEntityFeature.SEEK
    assert value.attributes["entity_picture"] == "https://example.com/art.jpg"
    assert companion_state({"protocol": 1, "state": "idle"}, "media_player.test") is None


@pytest.mark.parametrize(
    "changes",
    [
        {"position_ms": float("nan")},
        {"duration_ms": -1},
        {"position_ms": True},
        {"state": "unknown"},
        {"protocol": 99},
        {"actions": "all"},
    ],
)
def test_rejects_invalid_events(changes):
    with pytest.raises(ValueError):
        companion_state(event(**changes), "media_player.test")


def test_artwork_does_not_accept_file_urls():
    assert (
        companion_state(event(art_uri="file:///secret"), "media_player.test").attributes[
            "entity_picture"
        ]
        is None
    )


async def test_controls_include_session_identity(hass, aioclient_mock):
    stream = CompanionStream(hass, "192.0.2.1", 42992, "private-test-key", lambda: None)
    stream.connected = True
    stream.state = companion_state(event(), "media_player.test")
    aioclient_mock.post("http://192.0.2.1:42992/v1/command", json={"ok": True})
    await stream.command("seek", position_ms=9000)
    request = aioclient_mock.mock_calls[-1]
    assert request[2] == {
        "command": "seek",
        "package": "au.net.abc.iview",
        "media_id": "episode-1",
        "position_ms": 9000,
    }
