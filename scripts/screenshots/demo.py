"""A server with example data, for the pictures in README.md.

The chat, tools and data are the real ones, in a throw-away folder. Two parts are made up:
the AI, which gives prepared answers, and the answers of Ultron's engine (`/v1/...`), which
is not started. Nothing here touches your own data, and nothing is ever sent.

    python scripts/screenshots/demo.py --port 8766
    python scripts/screenshots/demo.py --port 8767 --empty
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import tempfile
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path[:0] = [str(ROOT / "src"), str(ROOT / "tests" / "jarvis")]
os.environ["OPENJARVIS_HOME"] = tempfile.mkdtemp(prefix="demo-")

import httpx  # noqa: E402
import uvicorn  # noqa: E402
from conftest import call, stream  # noqa: E402
from fastapi import FastAPI, Request  # noqa: E402
from fastapi.responses import JSONResponse, StreamingResponse  # noqa: E402

from jarvis.app import create_app  # noqa: E402

DAY = """Here is your day, sir. Two things need you before lunch.

| When | What |
|---|---|
| 10:00 | Design review |
| 13:00 | Lunch with Sam |
| 18:00 | Evening run |

**Still open**

1. Send the slides to the team
2. Renew the library books
3. Book the dentist

Shall I set a reminder for the slides at 09:30?"""

CODE = """A cache keeps answers that were expensive to get. The least recently used one leaves first:

```python
from functools import lru_cache

@lru_cache(maxsize=256)
def price(symbol: str) -> float:
    return fetch(symbol)   # slow, runs once per symbol
```

- **Hit**: the answer comes from memory
- **Miss**: the function runs, and its answer is kept

Use it only for functions that always give the same answer for the same input."""

REPORT = """## Sharing code with Kotlin Multiplatform

**In short:** one code base holds the logic, and can hold the interface too.

1. **Common code** is compiled for every target, so rules and data models are written once.
2. **Platform code** fills the gaps, through `expect` and `actual` declarations.
3. **Compose Multiplatform** draws the same screens on Android, iOS, desktop and the web.

The pages I read are listed below."""

QUIZ = {
    "title": "The Solar System",
    "questions": [
        {
            "question": "Which planet is closest to the Sun?",
            "options": ["Mars", "Mercury", "Venus", "Earth"],
            "answerIndex": 1,
            "explanation": "Mercury goes round the Sun in 88 days.",
        },
        {
            "question": "Which planet has the shortest day?",
            "options": ["Jupiter", "Earth", "Neptune", "Mars"],
            "answerIndex": 0,
            "explanation": "Jupiter turns once in about ten hours.",
        },
    ],
}


MORE = {
    "solar system": "Make it harder\nTen questions about Mars\nExplain the answers",
    "lighthouse": "Make it a watercolour\nThe same place in a storm\nDraw the keeper",
    "design review": "Set a reminder for 09:30\nMove the design review\nWhat is on tomorrow?",
}


def think(prompt: str) -> str:
    """A prepared answer for the requests that are not a chat."""
    p = prompt.lower()
    if "answerindex" in p or "multiple-choice" in p:
        return json.dumps(QUIZ)
    if "material to rewrite" in p:
        return "Our new release is faster, simpler and easier to set up. Please try it and tell us what you think."
    if "follow-up" in p or "follow up" in p:
        for word, more in MORE.items():
            if word in p:
                return more
        return "Tell me more\nGive me an example\nSave this as a note"
    return "All quiet, sir. Three to-dos are open, and your next event is the design review at ten."


def reply(messages: list) -> object:
    asked = [m for m in messages if m["role"] == "user"][-1]["content"]
    asked = str(asked).lower()
    done = sum(1 for m in messages[-6:] if m["role"] == "tool")
    if "day look" in asked:
        return [{"reasoning_content": "I need the to-dos and the events of today. "}, *call("list_todos", {})] if not done else DAY
    if "multiplatform" in asked:
        return call("web_search", {"query": "Kotlin Multiplatform share code"}) if not done else REPORT
    if "quiz" in asked:
        return call("make_quiz", {"topic": "the solar system", "count": 2}) if not done else "Two questions, sir. Good luck."
    if "lighthouse" in asked:
        if not done:
            return call("generate_image", {"prompt": "a lighthouse at dusk"})
        return "Here it is, sir.\n\n![a lighthouse at dusk](/api/images/%d)" % IMAGE["next"]
    if "sam" in asked:
        return call("send_email", {"to": "sam@example.com", "subject": "Lunch today", "body": "Hi Sam,\n\nI am running ten minutes late. See you at 13:10.\n\nAlex"})
    if "cache" in asked:
        return [{"reasoning_content": "A short definition, one example, and when not to use it. "}, {"content": CODE}]
    return "At your service, sir."


IMAGE = {"next": 1}


class AI(BaseHTTPRequestHandler):
    def log_message(self, *_: object) -> None: ...

    def out(self, kind: str, data: bytes) -> None:
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def slowly(self, data: bytes) -> None:
        """At the pace of a real model."""
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        time.sleep(0.3)
        for part in data.split(b"\n\n"):
            if part:
                self.wfile.write(part + b"\n\n")
                time.sleep(0.002)

    def do_GET(self) -> None:
        self.out("application/json", json.dumps({"data": [{"id": n} for n in ("example-large", "example-small", "example-vision")]}).encode())

    def do_POST(self) -> None:
        body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        if body.get("stream"):
            return self.slowly(stream(reply(body["messages"])))
        text = think(json.dumps(body["messages"]))
        data = {"choices": [{"message": {"content": text}}], "usage": {"prompt_tokens": 420, "completion_tokens": 96}}
        self.out("application/json", json.dumps(data).encode())


TOOLS = [
    ("Computer", "open_app", "Opens a program on the PC", True),
    ("Computer", "type_text", "Types into the window in front. Never into a password field", True),
    ("Computer", "click", "Clicks on something it sees on the screen", True),
    ("Computer", "close_app", "Closes a program", False),
    ("Browser", "open_page", "Opens a web page", True),
    ("Browser", "read_page", "Reads the page that is open", True),
    ("Everyday", "weather", "The weather, from Open-Meteo", True),
    ("Everyday", "reminder", "Reminds you at a time you choose", True),
    ("Mail", "read_mail", "Reads your newest mail", True),
    ("Mail", "send_mail", "Sends a mail, after you say yes", False),
]
ENGINE = {
    "ultron/events": {"pilot_on": False, "vision_on": False, "look": "orb"},
    "ultron/accessibility": {"adhd": False},
    "ultron/tools": [{"group": g, "name": n, "description": d, "on": on} for g, n, d, on in TOOLS],
    "approvals/pending": {"actions": [{"id": "a1", "description": "Send the weekly summary to the team", "payload": {"to": "team@example.com", "subject": "Weekly summary"}}]},
    "managed-agents": {"agents": [
        {"id": "1", "name": "Morning brief", "status": "idle"},
        {"id": "2", "name": "Price watcher", "status": "running"},
        {"id": "3", "name": "Paper reader", "status": "paused"},
    ]},
    "templates": {"templates": [{"id": "brief", "name": "Morning brief"}]},
    "connectors": {"connectors": [
        {"connector_id": i, "display_name": n, "connected": on}
        for i, n, on in (("gmail", "Gmail", True), ("telegram", "Telegram", True), ("gcalendar", "Google Calendar", False), ("notion", "Notion", False), ("slack", "Slack", False), ("github", "GitHub", False), ("obsidian", "Obsidian", False))
    ]},
    "ultron/phone": {"paired": False, "address": "my-pc.example.ts.net", "key": "example-only", "link": {"state": "on"}, "port": 8000},
    "ultron/owner": {"locked": True},
    "ultron/voice": {"enrolled": True, "lines": []},
    "ultron/actions": {"actions": [
        {"action": "open_app", "ts": "09:12", "detail": "Calculator"},
        {"action": "weather", "ts": "09:05", "detail": "London, 11 °C, light rain"},
        {"action": "reminder", "ts": "08:58", "detail": "Send the slides at 09:30"},
    ]},
    "ultron/bugbounty": {"disabled": True},
    "ultron/stats": {"cpu": 23, "ram_used": 11.4, "ram_total": 32, "gpu": {"name": "Graphics", "util": 41}, "model": "example-large", "reply_ms": 840},
    "ultron/brain": {"mode": "cloud"},
    "ultron/apps": {"total_minutes": 312, "apps": [{"app": a, "minutes": m} for a, m in (("Editor", 148), ("Browser", 96), ("Terminal", 41), ("Music", 27))]},
    "savings": {"total_calls": 184, "total_tokens": 402_310, "per_provider": [{"label": "A paid provider", "total_cost": 3.12}]},
    "telemetry/energy": {"total_energy_j": 15_120},
    "traces": {"traces": [{"query": "Summarise the new papers", "outcome": "success"}, {"query": "Check the price of the headphones", "outcome": "success"}]},
    "ultron/selfdev": {},
}
SPOKEN = "You have a spreadsheet open, sir: **Budget 2027**. The total in cell **D14** is empty, because the formula above it points to a deleted row."


def engine(app: FastAPI) -> None:
    async def answer(path: str, request: Request):
        if path == "ultron/reply/stream":
            return StreamingResponse(iter([SPOKEN]), media_type="text/plain")
        if path in ENGINE:
            return JSONResponse(ENGINE[path])
        return JSONResponse({"error": "not found"}, 404)

    def hello() -> dict:
        return {"text": "Good evening. Three to-dos are open, and tomorrow starts with the design review at ten."}

    for path, call_, methods in (("/v1/{path:path}", answer, ["GET", "POST"]), ("/api/greeting", hello, ["GET"])):
        app.add_api_route(path, call_, methods=methods)
        app.router.routes.insert(0, app.router.routes.pop())


def seed(base: str) -> None:
    http = httpx.Client(base_url=base, timeout=60)

    def post(path: str, **body: object) -> dict:
        r = http.post(f"/api/{path}", json=body)
        if r.status_code >= 300:
            print("NOT SAVED", path, r.status_code, r.text[:200], flush=True)
            return {}
        return r.json()

    def at(days: int, hour: int, minute: int = 0) -> str:
        t = datetime.now().astimezone().replace(hour=hour, minute=minute, second=0, microsecond=0)
        return (t + timedelta(days=days)).astimezone(timezone.utc).isoformat()

    made = post("providers", kind="other", name="Example AI", baseUrl=AI_URL, apiKey="example", model="example-large", toolCapable=True, reasoningCapable=True, contextWindow=128_000)
    http.put("/api/providers", json={"activeId": made.get("id") or made.get("provider", {}).get("id")})
    post("setup", picks=["news", "voice"], done=True)
    for text in ("Send the slides to the team", "Renew the library books", "Book the dentist"):
        post("data/todos", text=text)
    done = post("data/todos", text="Water the plants")
    http.patch("/api/data/todos", json={"id": done["todo"]["id"], "done": True})
    post("data/notes", title="Trip to Lisbon", body="Tram 28 early in the morning.\nBook the Oceanarium.\nTry the custard tarts in Belém.")
    post("data/notes", title="Ideas for the talk", body="Start with the demo. Three slides at most.")
    for text in ("You prefer short answers.", "Your sister's birthday is on 14 March.", "You run on Tuesdays and Fridays."):
        post("data/memories", content=text)
    post("data/reminders", text="Send the slides", dueAt=at(1, 9, 30))
    post("data/reminders", text="Call the garage", dueAt=at(2, 16))
    for title, hour, note in (("Design review", 10, "Room 4"), ("Lunch with Sam", 13, ""), ("Evening run", 18, "5 km")):
        post("data/events", title=title, startAt=at(1, hour), notes=note)
    post("data/automations", name="Rain tomorrow", whenText="Rain is expected tomorrow in London", thenText="Remind me to take an umbrella")
    post("data/automations", name="New release", whenText="A new version of Kotlin is out", thenText="Save a note with the changes")
    post("inbox", text="https://kotlinlang.org/docs/multiplatform.html")
    post("inbox", text="Wi-Fi at the cabin: ask Maria")
    post("projects", name="Conference talk", systemPrompt="Keep every answer under 100 words.")
    post("projects", name="Garden", systemPrompt="We live in a cold, windy place.")
    post("personas", name="Editor", systemPrompt="You are a strict but kind editor.")
    post("personas", name="Coach", systemPrompt="You are a calm running coach.", memoryScope="own")
    post("tasks", name="Morning digest", kind="digest", cron="0 7 * * *", prompt="The headlines, my events and the weather.")
    post("tasks", name="Price watch", kind="monitor", cron="0 */6 * * *", prompt="Tell me when the headphones cost less than 200.")
    for name, text in (("Garden plan.md", "# Garden plan\n\nPlant the hedge in October. Water twice a week."), ("House rules.txt", "Quiet after ten. Bins go out on Monday evening.")):
        r = http.post("/api/documents", files={"file": (name, text.encode(), "text/plain")})
        if r.status_code >= 300:
            print("NOT SAVED document", r.text[:200], flush=True)
    for prompt in ("northern lights over a frozen lake", "a paper boat in the rain", "a city made of glass", "desert dunes at night", "a quiet forest path"):
        found = post("images", prompt=prompt)
        IMAGE["next"] = found["image"]["id"] + 1
    print("READY", flush=True)


AI_URL = ""


def main() -> None:
    global AI_URL
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8766)
    parser.add_argument("--empty", action="store_true", help="no example data: shows the setup guide")
    args = parser.parse_args()
    ai = ThreadingHTTPServer(("127.0.0.1", args.port + 40), AI)
    AI_URL = f"http://127.0.0.1:{ai.server_port}/v1"
    threading.Thread(target=ai.serve_forever, daemon=True).start()
    app = create_app(clock=False)
    engine(app)
    if not args.empty:

        def later() -> None:
            time.sleep(2)
            seed(f"http://127.0.0.1:{args.port}")

        threading.Thread(target=later, daemon=True).start()
    uvicorn.run(app, host="127.0.0.1", port=args.port, log_level="warning")


if __name__ == "__main__":
    main()
