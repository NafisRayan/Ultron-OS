"""The tools the chat model may call."""

from __future__ import annotations

import os
import platform
import re
from collections.abc import Callable
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any
from zoneinfo import ZoneInfo

from jarvis import (
    automations,
    bridge,
    calc,
    db,
    documents,
    google,
    history,
    inbox,
    mcp,
    media,
    news,
    scheduler,
    search,
    settings,
    skills,
    store,
    writing,
)

Args = dict[str, Any]


@dataclass
class Context:
    """Where a request comes from: project, persona memory, provider, device."""

    project_id: int | None = None
    memory_persona: int | None = None
    provider: Args = field(default_factory=dict)
    device: Args | None = None
    #: Nobody is there to approve (scheduled agents, automations).
    headless: bool = False


@dataclass
class Tool:
    name: str
    description: str
    schema: Args
    run: Callable[[Args], Any]
    ask: bool = False


def text(about: str = "", *, limit: int = 20_000, **extra: Any) -> Args:
    return {"type": "string", "maxLength": limit, **_about(about), **extra}


def number(low: int, high: int, default: int | None = None, about: str = "") -> Args:
    out: Args = {"type": "integer", "minimum": low, "maximum": high, **_about(about)}
    return out if default is None else out | {"default": default}


def _about(about: str) -> Args:
    return {"description": about} if about else {}


def shape(required: str = "", **props: Args) -> Args:
    return {"type": "object", "properties": props, "required": required.split()}


def check(schema: Args, args: Any) -> Args:
    """Arguments made to fit the schema. Small models send "5" for 5 and leave
    out optional ones; a missing required one is an error the model can fix."""
    if not isinstance(args, dict):
        raise ValueError("The arguments must be an object.")
    out: Args = {}
    for name, rule in schema["properties"].items():
        value = args.get(name, rule.get("default"))
        if value is None or value == "" and name not in schema["required"]:
            if name in schema["required"]:
                raise ValueError(f"Missing argument: {name}")
            continue
        if rule["type"] == "integer":
            try:
                value = min(max(int(float(value)), rule["minimum"]), rule["maximum"])
            except (TypeError, ValueError, OverflowError):
                raise ValueError(f"{name} must be a number") from None
        elif rule["type"] == "string":
            value = str(value)[: rule.get("maxLength", 20_000)]
            if name in schema["required"] and not value.strip():
                raise ValueError(f"Missing argument: {name}")
            if "enum" in rule and value not in rule["enum"]:
                raise ValueError(f"{name} must be one of {', '.join(rule['enum'])}")
        out[name] = value
    return out


def current_time(zone: str = "") -> Args:
    now = datetime.now(timezone.utc)
    try:
        local = now.astimezone(ZoneInfo(zone)) if zone else now.astimezone()
    except (OSError, ValueError, KeyError):  # an unknown zone name
        local, zone = now, "UTC"
    return {
        "iso": now.isoformat(timespec="seconds"),
        "local": local.strftime("%A %d %B %Y, %H:%M:%S"),
        "timezone": zone or str(local.tzinfo),
        "offset": local.strftime("%z"),
    }


def device_info(ctx: Context) -> Args:
    import psutil

    memory = psutil.virtual_memory()
    return {
        "server": {
            "platform": platform.platform(),
            "cpus": os.cpu_count(),
            "totalMemoryGB": round(memory.total / 1024**3, 1),
            "freeMemoryGB": round(memory.available / 1024**3, 1),
        },
        "client": ctx.device,
        "provider": {k: ctx.provider.get(k, "unknown") for k in ("name", "model")},
    }


def _news(a: Args) -> Args:
    items = news.headlines(settings.get()["rssFeeds"], a["count"])
    return {"items": items} if items else {"error": "No headlines available right now."}


def _weather(a: Args) -> Any:
    city = a.get("city") or settings.get()["location"]
    if not city and bridge.get().name == "standalone":
        return {"error": "No location set. Add a city in Settings, or say which city."}
    return bridge.get().weather(city)


def _search(a: Args) -> Args:
    found = search.search(a["query"])
    return {"results": found} if found else {"error": "No results found."}


def _reminder(a: Args) -> Args:
    due = db.parse_time(a["dueAt"])
    if due is None:
        raise ValueError(f"Invalid time: {a['dueAt']}")
    if due < db.now() - 60:
        raise ValueError("That time is in the past.")
    made = store.add_reminder(a["text"], due)
    return {"set": made["text"], "dueAt": made["dueAt"]}


def _complete(a: Args) -> Args:
    todo = store.change_todo(a["id"], done=True)
    return (
        {"ok": True, "todo": todo} if todo else {"error": f"todo {a['id']} not found"}
    )


def _todos(_: Args) -> Args:
    found = store.todos()[:50]
    return {
        "open": [{"id": t["id"], "text": t["text"]} for t in found if not t["done"]],
        "done": [{"id": t["id"], "text": t["text"]} for t in found if t["done"]],
    }


def _events(_: Args) -> Args:
    now, found = db.now(), store.events()
    return {
        "upcoming": [e for e in found if (db.parse_time(e["startAt"]) or 0) >= now][
            :50
        ],
        "past": [e for e in found if (db.parse_time(e["startAt"]) or 0) < now][-10:],
    }


def _notes(a: Args) -> Args:
    found = store.notes(a.get("query", ""))[:20]
    return {"count": len(found), "notes": found}


def build(ctx: Context) -> dict[str, Tool]:
    """Every tool for this request. Without someone to approve, tools that send,
    create outside this app or cost money are not there at all."""
    when = "ISO 8601 date and time. Without an offset it is the user's local time."
    catalog = [
        Tool(
            "calculator",
            "Evaluate a math expression exactly (+ - * / % ^, brackets, sqrt sin cos tan log ln abs "
            "round floor ceil, pi, e). Use for any arithmetic instead of mental math.",
            shape("expression", expression=text(limit=500)),
            lambda a: {
                "expression": a["expression"],
                "result": calc.calculate(a["expression"]),
            },
        ),
        Tool(
            "get_current_datetime",
            "Get the current date, time and weekday, optionally in an IANA timezone (e.g. Asia/Dhaka).",
            shape(timezone=text(limit=64)),
            lambda a: current_time(a.get("timezone", "")),
        ),
        Tool(
            "get_device_info",
            "Information about this PC, the user's current device and the AI provider in use. No secrets.",
            shape(),
            lambda a: device_info(ctx),
        ),
        Tool(
            "get_news",
            "Fetch the latest news headlines from the user's RSS feeds.",
            shape(count=number(1, 20, 10)),
            _news,
        ),
        Tool(
            "get_weather",
            "Current weather and today's forecast for a city. Uses the saved location when no city is given.",
            shape(city=text("City name. Omit to use the saved location.", limit=100)),
            _weather,
        ),
        Tool(
            "web_search",
            "Search the web. Use for current facts, prices, events, people, news.",
            shape("query", query=text("The search query.", limit=500)),
            _search,
        ),
        Tool(
            "read_web_page",
            "Read the text content of a web page.",
            shape("url", url=text(limit=2048)),
            lambda a: {"content": search.read_page(a["url"])},
        ),
        Tool(
            "read_inbox",
            "Read items the user sent from their other devices (text, links, shared files). "
            "Use for 'what did I send from my phone?'.",
            shape(limit=number(1, 20, 10)),
            lambda a: {"items": inbox.read(a["limit"])},
        ),
        Tool(
            "search_documents",
            "Search the user's uploaded documents and synced email for relevant passages. Use when "
            "the user asks about their documents or something likely covered by them.",
            shape("query", query=text(limit=500), k=number(1, 10, 5)),
            lambda a: {"results": documents.search(a["query"], a["k"], ctx.project_id)},
        ),
        Tool(
            "add_note",
            "Save a note by title and optional body.",
            shape("title", title=text(limit=300), body=text()),
            lambda a: {
                "ok": True,
                "note": store.add_note(a["title"], a.get("body", "")),
            },
        ),
        Tool(
            "search_notes",
            "Search the user's saved notes. Without a query it lists the newest.",
            shape(query=text(limit=300)),
            _notes,
        ),
        Tool(
            "add_todo",
            "Add an item to the user's to-do list.",
            shape("text", text=text(limit=1000)),
            lambda a: {"ok": True, "todo": store.add_todo(a["text"])},
        ),
        Tool(
            "complete_todo",
            "Mark a to-do as done by its numeric id.",
            shape("id", id=number(1, 2**53)),
            _complete,
        ),
        Tool(
            "list_todos", "List the user's open and completed todos.", shape(), _todos
        ),
        Tool(
            "add_event",
            "Add an event to the calendar inside this app (not Google Calendar).",
            shape(
                "title startAt",
                title=text(limit=300),
                startAt=text(when, limit=64),
                notes=text(),
            ),
            lambda a: {
                "ok": True,
                "event": store.add_event(a["title"], a["startAt"], a.get("notes", "")),
            },
        ),
        Tool(
            "list_events",
            "List events from the calendar inside this app.",
            shape(),
            _events,
        ),
        Tool(
            "remember",
            "Save a lasting memory about the user (preferences, facts worth recalling later). Use when "
            "the user shares something durable about themselves or asks you to remember something.",
            shape(
                "content",
                content=text("The fact to remember, one sentence.", limit=1000),
            ),
            lambda a: {
                "saved": store.remember(a["content"], "agent", ctx.memory_persona)[
                    "content"
                ]
            },
        ),
        Tool(
            "search_memory",
            "Search the user's long-term memories.",
            shape(query=text("Blank lists recent memories.", limit=300)),
            lambda a: {
                "memories": store.search_memories(
                    a.get("query", ""), ctx.memory_persona
                )
            },
        ),
        Tool(
            "search_history",
            "Search the user's past conversations. Use when they ask about something discussed before.",
            shape("query", query=text(limit=300), limit=number(1, 20, 10)),
            lambda a: {"results": history.search(a["query"], a["limit"])},
        ),
        Tool(
            "set_reminder",
            "Set a one-time reminder. At that time the user is told, and it appears in the chat. "
            "Use for 'remind me at 5pm to…' requests.",
            shape(
                "text dueAt",
                text=text("What to remind the user about.", limit=1000),
                dueAt=text(when, limit=64),
            ),
            _reminder,
        ),
        Tool(
            "create_schedule",
            "Create a recurring scheduled agent (cron, UTC) that runs on its own and posts reports into "
            "the chat, e.g. 'every morning summarize my emails'. Confirm the schedule first if it is ambiguous.",
            shape(
                "name kind cron",
                name=text("Short name, e.g. 'Morning email summary'.", limit=120),
                kind=text(
                    "digest = full briefing; monitor = only changes.",
                    enum=["digest", "monitor"],
                ),
                cron=text("5-field cron expression, UTC.", limit=100),
                prompt=text("Extra instructions for what to focus on."),
            ),
            lambda a: scheduler.add(
                a["name"], a["kind"], a["cron"], a.get("prompt", "")
            ),
        ),
        Tool(
            "create_automation",
            "Create a rule that is checked every hour: when a condition holds, do something with the "
            "other tools, e.g. when an email from Sam arrives, add a todo. Confirm the rule with the user first. "
            "Rules cannot send mail or do anything else that needs approval.",
            shape(
                "name when then",
                name=text(limit=120),
                when=text("The condition, in plain words.", limit=2000),
                then=text("What to do, in plain words.", limit=2000),
            ),
            lambda a: {
                "ok": True,
                "rule": automations.add(a["name"], a["when"], a["then"]),
            },
        ),
        Tool(
            "list_calendar_events",
            "List the user's upcoming Google Calendar events.",
            shape(days=number(1, 30, 7, "How many days ahead.")),
            lambda a: {"events": google.calendar(a["days"])},
        ),
        Tool(
            "search_calendar_events",
            "Search Google Calendar events by text.",
            shape("query", query=text(limit=300), days=number(1, 90, 30)),
            lambda a: {"events": google.calendar(a["days"], a["query"])},
        ),
        Tool(
            "create_calendar_event",
            "Create a Google Calendar event. The user must approve it in the chat first.",
            shape(
                "title startAt",
                title=text(limit=300),
                startAt=text(when, limit=64),
                durationMinutes=number(5, 480, 30),
                notes=text(),
            ),
            lambda a: google.create_event(
                a["title"], a["startAt"], a["durationMinutes"], a.get("notes", "")
            ),
            ask=True,
        ),
        Tool(
            "list_tasks",
            "List the user's open Google Tasks.",
            shape(maxResults=number(1, 50, 20)),
            lambda a: {"tasks": google.tasks(a["maxResults"])},
        ),
        Tool(
            "add_task",
            "Add a task to Google Tasks. The user must approve it in the chat first.",
            shape(
                "title", title=text(limit=300), dueAt=text(when, limit=64), notes=text()
            ),
            lambda a: google.add_task(
                a["title"], a.get("dueAt", ""), a.get("notes", "")
            ),
            ask=True,
        ),
        Tool(
            "list_recent_emails",
            "List recent inbox emails (sender, subject, snippet).",
            shape(count=number(1, 25, 10)),
            lambda a: {"emails": google.recent_mail(a["count"])},
        ),
        Tool(
            "read_email",
            "Read the full text of one email by its id from list_recent_emails.",
            shape("id", id=text(limit=200)),
            lambda a: {"content": google.read_mail(a["id"])},
        ),
        Tool(
            "create_email_draft",
            "Save an email draft in the user's Gmail Drafts folder. It is not sent.",
            shape(
                "to subject body",
                to=text(limit=500),
                subject=text(limit=500),
                body=text(),
            ),
            lambda a: google.draft(a["to"], a["subject"], a["body"]),
        ),
        Tool(
            "send_email",
            "Send an email from the user's Gmail. The user must approve the exact message in the chat before "
            "it is sent. Prefer create_email_draft unless the user explicitly asks to send.",
            shape(
                "to subject body",
                to=text(limit=500),
                subject=text(limit=500),
                body=text(),
            ),
            lambda a: google.send(a["to"], a["subject"], a["body"]),
            ask=True,
        ),
        Tool(
            "sync_email_history",
            "Index the user's recent Gmail so search_documents can find it. Use once before searching old mail, "
            "or when the user asks to sync their email.",
            shape(count=number(10, 200, 100)),
            lambda a: google.sync_mail(a["count"]),
        ),
        Tool(
            "make_quiz",
            "Generate an interactive multiple-choice quiz the user can play in the app.",
            shape(
                "topic",
                topic=text("What the quiz is about.", limit=2000),
                count=number(1, 10, 5),
                difficulty=text(enum=["easy", "medium", "hard"], default="medium"),
            ),
            lambda a: {"quiz": writing.quiz(a["topic"], a["count"], a["difficulty"])},
        ),
        Tool(
            "generate_image",
            "Generate an image from a description. ALWAYS reply with a markdown image of the returned "
            "imageUrl, e.g. ![description](imageUrl).",
            shape(
                "prompt",
                prompt=text("Description of the image.", limit=4000),
                size=text("Pixels, e.g. 512 or 1024x1024.", limit=20),
                style=text("Optional style.", enum=list(media.STYLES)),
            ),
            lambda a: _image(
                media.make_image(a["prompt"], a.get("style", ""), a.get("size", ""))
            ),
        ),
        Tool(
            "generate_video",
            "Generate a short video clip (needs a video model in Settings; takes 1-5 minutes and may cost "
            "money at the provider). The user must approve it first. ALWAYS reply with a markdown link of the "
            "returned videoUrl, e.g. [video](videoUrl).",
            shape(
                "prompt",
                prompt=text("The scene: subject, motion, camera, light.", limit=4000),
                seconds=text(enum=["4", "8", "12"], default="4"),
                size=text(
                    "WIDTHxHEIGHT, e.g. 1280x720. Omit for the default.", limit=20
                ),
            ),
            lambda a: media.make_video(a["prompt"], a["seconds"], a.get("size", "")),
            ask=True,
        ),
        Tool(
            "check_video",
            "Check on videos that were still running when they were requested.",
            shape(),
            lambda a: media.check_videos(),
        ),
        Tool(
            "make_film",
            "Make a short film of 2-6 scenes from an idea: writes a storyboard and generates one clip per scene. "
            "May cost money at the provider; the user must approve it first. Reply with a markdown link of the "
            "returned filmUrl.",
            shape(
                "idea",
                idea=text("What the film is about.", limit=4000),
                scenes=number(2, 6, 3),
            ),
            lambda a: media.make_film(a["idea"], a["scenes"]),
            ask=True,
        ),
    ]
    for name, skill in skills.tool_names(skills.enabled()).items():
        playbook = skill["instructions"]
        catalog.append(
            Tool(
                name,
                f"Skill: {skill['name']}. {skill['description']}"[:1000],
                shape(request=text("What the user asked for.", limit=4000)),
                lambda a, p=playbook: {
                    "instructions": f"Follow this playbook to handle the user's request:\n\n{p}"
                },
            )
        )
    if not ctx.headless:
        for t in mcp.tools():
            catalog.append(
                Tool(t["name"], t["description"], t["schema"], t["call"], t["ask"])
            )
    out: dict[str, Tool] = {}
    for tool in catalog:  # built-in tools win over a server that copies a name
        if not (ctx.headless and tool.ask):
            out.setdefault(tool.name, tool)
    return out


def _image(img: Args) -> Args:
    return {"imageUrl": img["url"], "mode": img["mode"], "prompt": img["prompt"]}


def prepare(tool: Tool, args: Any) -> Args:
    if tool.name.startswith("mcp_"):  # the server checks its own schema
        if not isinstance(args, dict):
            raise ValueError("The arguments must be an object.")
        return args
    return check(tool.schema, args)


# --- choosing tools for models with a small window -------------------------------------

ALWAYS = ("remember", "search_memory", "web_search", "get_current_datetime")
SMALL_WINDOW, SMALL_BUDGET = 8192, 12


def _words(value: str) -> set[str]:
    found = re.split(r"[^a-z0-9]+", re.sub(r"[_-]", " ", value.lower()))
    return {w for w in found if len(w) > 2}


def _score(asked: set[str], tool: Tool) -> float:
    about = _words(f"{tool.name} {tool.description}")
    score = 0.0
    for w in asked:
        if w in about:
            score += 1
        elif any(x.startswith(w) or w.startswith(x) for x in about):
            score += 0.5
    return score + 2 * len(asked & _words(tool.name))


def choose(tools: dict[str, Tool], asked: str, window: int) -> dict[str, Tool]:
    if window > SMALL_WINDOW or len(tools) <= SMALL_BUDGET:
        return tools
    words = _words(asked)
    keep = [n for n in ALWAYS if n in tools]
    rest = sorted(
        (n for n in tools if n not in keep), key=lambda n: -_score(words, tools[n])
    )
    names = keep + rest[: SMALL_BUDGET - len(keep)]
    return {n: t for n, t in tools.items() if n in names}
