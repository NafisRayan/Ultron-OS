"""The only door to Ultron.

`Bridge` is what the package can do on its own. `UltronBridge` replaces it when
the package is mounted in Ultron's server; its imports stay inside the methods,
because importing `ultron.server` starts parts of Ultron.
"""

from __future__ import annotations

import logging
from typing import Any

import httpx

log = logging.getLogger(__name__)
GEO = "https://geocoding-api.open-meteo.com/v1/search"
FORECAST = "https://api.open-meteo.com/v1/forecast"


class Unavailable(RuntimeError):
    """The feature needs a part that is not running or not set up."""


class Bridge:
    name = "standalone"
    #: Ultron's own scheduler fires reminders when it runs.
    fires_reminders = False

    def brain(self) -> dict[str, str] | None:
        """The AI provider set up in Ultron: baseUrl, apiKey, model."""
        return None

    def mail_login(self) -> tuple[str, str] | None:
        """Gmail address and app password."""
        return None

    def google_token(self, refresh: bool = False) -> str | None:
        return None

    def calendar(self, days: int) -> list[dict[str, str]] | None:
        """Events from Ultron's read-only calendar address, when it has one."""
        return None

    def can_transcribe(self) -> bool:
        return False

    async def transcribe(self, audio: bytes, ext: str, language: str) -> str:
        raise Unavailable("The speech engine on this PC is not running.")

    def speak(self, text: str) -> bytes:
        raise Unavailable("The voice engine on this PC is not running.")

    def notify(self, kind: str, text: str) -> None:
        log.info("%s: %s", kind, text[:200])

    def redact(self, text: str) -> str:
        return text

    def phone_ok(self, headers: dict[str, str]) -> bool:
        """Whether a request from another host carries a paired phone's key."""
        return False

    def weather(self, city: str) -> dict[str, Any]:
        with httpx.Client(timeout=12) as http:
            found = http.get(GEO, params={"name": city, "count": 1}).json()
            if not found.get("results"):
                raise ValueError(f'Could not find a city called "{city}".')
            place = found["results"][0]
            data = http.get(
                FORECAST,
                params={
                    "latitude": place["latitude"],
                    "longitude": place["longitude"],
                    "current": "temperature_2m,weather_code,wind_speed_10m",
                    "daily": "temperature_2m_max,temperature_2m_min,precipitation_probability_max",
                    "forecast_days": 1,
                    "timezone": "auto",
                },
            ).json()
        now, day = data["current"], data["daily"]
        return {
            "city": place["name"],
            "temp": now["temperature_2m"],
            "code": now["weather_code"],
            "wind": now["wind_speed_10m"],
            "min": day["temperature_2m_min"][0],
            "max": day["temperature_2m_max"][0],
            "precipChance": day["precipitation_probability_max"][0],
        }


class UltronBridge(Bridge):
    name = "ultron"
    fires_reminders = True

    def __init__(self, app: Any) -> None:
        self.app = app

    def brain(self) -> dict[str, str] | None:
        from ultron.server import ultron_brain as brain

        url, headers, model = brain._endpoint(brain.BRAIN_MODEL)
        key = headers.get("Authorization", "").removeprefix("Bearer ").strip()
        # Without a key only a program on this PC (OmniRoute) can answer.
        if not key and "127.0.0.1" not in url and "localhost" not in url:
            return None
        base = url.removesuffix("/chat/completions")
        return {"baseUrl": base, "apiKey": key, "model": model}

    def mail_login(self) -> tuple[str, str] | None:
        from ultron.server import ultron_brain

        try:
            return ultron_brain._creds()
        except RuntimeError:
            return None

    def google_token(self, refresh: bool = False) -> str | None:
        from ultron.connectors import google_auth
        from ultron.core.paths import get_config_dir

        path = str(get_config_dir() / "connectors" / "google.json")
        if refresh:
            return google_auth.refresh_access_token(path)
        return google_auth.current_access_token(path) or None

    def calendar(self, days: int) -> list[dict[str, str]] | None:
        import os

        if not os.environ.get("GOOGLE_CALENDAR_ICS", "").strip():
            return None
        from ultron.server.assistant_tools import calendar_events

        return calendar_events("today", days)

    def can_transcribe(self) -> bool:
        return getattr(self.app.state, "speech_backend", None) is not None

    async def transcribe(self, audio: bytes, ext: str, language: str) -> str:
        """Ultron's own speech route, in process, so its Voice ID check applies."""
        if not self.can_transcribe():
            raise Unavailable("The speech engine on this PC is not running.")
        transport = httpx.ASGITransport(app=self.app)
        async with httpx.AsyncClient(
            transport=transport, base_url="http://127.0.0.1", timeout=120
        ) as http:
            r = await http.post(
                "/v1/speech/transcribe",
                files={"file": (f"audio.{ext}", audio)},
                data={"language": language},
            )
        if r.status_code != 200:
            raise Unavailable("The speech engine could not read this recording.")
        return str(r.json().get("text", ""))

    def speak(self, text: str) -> bytes:
        from ultron import ultron_voice

        try:
            audio, rate = ultron_voice.synth(text)
        except Exception as exc:  # network voice or missing engine
            raise Unavailable("The voice engine is not available.") from exc
        return ultron_voice.wav_bytes(audio, rate)

    def notify(self, kind: str, text: str) -> None:
        from ultron.server import assistant_tools

        assistant_tools.push_event(kind, text)

    def redact(self, text: str) -> str:
        from ultron.server.ultron_safety import redact

        return redact(text)

    def phone_ok(self, headers: dict[str, str]) -> bool:
        from ultron import phone_link

        return phone_link.verify(headers.get(phone_link.HEADER))

    def weather(self, city: str) -> dict[str, Any]:
        from ultron.server import ultron_brain

        return ultron_brain.get_weather(city)


_current: Bridge = Bridge()


def use(bridge: Bridge) -> None:
    global _current
    _current = bridge


def get() -> Bridge:
    return _current
