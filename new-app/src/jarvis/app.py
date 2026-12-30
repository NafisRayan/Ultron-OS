"""The `/api` routes, and a small server for running without Ultron."""

from __future__ import annotations

import json
import logging
from collections.abc import Callable
from pathlib import Path
from typing import Any

import httpx
from fastapi import APIRouter, Depends, FastAPI, Request, UploadFile
from fastapi.exceptions import RequestValidationError
from fastapi.responses import (
    FileResponse,
    JSONResponse,
    RedirectResponse,
    Response,
    StreamingResponse,
)
from fastapi.routing import APIRoute
from starlette.concurrency import run_in_threadpool

from jarvis import (
    admin,
    automations,
    backup,
    bridge,
    chat,
    config,
    db,
    documents,
    google,
    guard,
    history,
    inbox,
    llm,
    mcp,
    media,
    news,
    pages,
    providers,
    scheduler,
    settings,
    skills,
    store,
    writing,
)

log = logging.getLogger(__name__)
Body = dict[str, Any]
MAX_BODY = 50_000_000


class Fail(Exception):
    def __init__(self, status: int, error: str, **more: Any) -> None:
        super().__init__(error)
        self.status, self.body = status, {"error": error, **more}


def _as_error(exc: Exception) -> JSONResponse:
    if isinstance(exc, Fail | chat.Refused):
        return JSONResponse(exc.body, exc.status)
    if isinstance(exc, RequestValidationError):
        issues = [f"{e['loc'][-1]}: {e['msg']}" for e in exc.errors()]
        return JSONResponse({"error": "; ".join(issues), "issues": issues}, 400)
    if isinstance(exc, bridge.Unavailable):
        return JSONResponse({"error": str(exc)}, 503)
    if isinstance(exc, ValueError | google.NotConnected):
        return JSONResponse({"error": str(exc)}, 400)
    if isinstance(exc, llm.LLMError):
        return JSONResponse({"error": str(exc)}, 502 if exc.status else 400)
    if isinstance(exc, httpx.HTTPError):
        return JSONResponse({"error": "The service could not be reached."}, 502)
    log.exception("request failed", exc_info=exc)
    return JSONResponse({"error": "Something went wrong on this PC."}, 500)


class Route(APIRoute):
    """Errors as `{"error": …}`, without touching how Ultron's routes answer."""

    def get_route_handler(self) -> Callable[[Request], Any]:
        inner = super().get_route_handler()

        async def handler(request: Request) -> Response:
            try:
                return await inner(request)
            except Exception as exc:
                return _as_error(exc)

        return handler


router = APIRouter(prefix="/api", route_class=Route)


async def _json(request: Request) -> Body:
    raw = bytearray()
    async for piece in request.stream():
        raw += piece
        if len(raw) > MAX_BODY:
            raise Fail(413, "That is too large (50 MB at most).")
    try:
        body = json.loads(raw or b"{}")
    except ValueError:
        raise Fail(400, "The request is not valid JSON.") from None
    if not isinstance(body, dict):
        raise Fail(400, "The request must be a JSON object.")
    return body


JsonBody = Depends(_json)


def _text(body: Body, key: str, limit: int = 20_000, required: bool = True) -> str:
    value = body.get(key)
    if value is None and not required:
        return ""
    if not isinstance(value, str) or (required and not value.strip()):
        raise Fail(400, f"{key} is required")
    if len(value) > limit:
        raise Fail(400, f"{key} is too long ({limit} characters at most)")
    return value


def _id(body: Body) -> int:
    if type(body.get("id")) is not int:
        raise Fail(400, "id is required")
    return body["id"]


def _found(value: Any, what: str = "not found") -> Any:
    if value is None or value is False:
        raise Fail(404, what)
    return value


async def _upload(file: UploadFile, limit: int) -> bytes:
    data = await file.read(limit + 1)
    if len(data) > limit:
        raise Fail(
            413, f"The file is too large ({limit // 1_000_000 or 1} MB at most)."
        )
    return data


# --- chat -----------------------------------------------------------------------------


@router.get("/bootstrap")
def bootstrap() -> Body:
    try:
        messages, broken = history.load(), False
    except Exception:
        log.exception("could not load the chat")
        messages, broken = [], True
    p = providers.active()
    return {
        "messages": messages,
        "model": p["model"],
        "visionCapable": p["visionCapable"],
        "cloudStt": bridge.get().can_transcribe() or bool(settings.get()["sttApiKey"]),
        "storageError": broken,
        "nextEvent": store.next_event(),
    }


@router.post("/chat")
async def post_chat(body: Body = JsonBody) -> StreamingResponse:
    events = await chat.reply(body)
    return StreamingResponse(
        events, media_type="text/event-stream", headers=chat.HEADERS
    )


@router.patch("/chat")
def save_chat(body: Body = JsonBody) -> Body:
    history.save(
        chat.check_messages(body.get("messages")),
        chat.check_known(body.get("knownIds")),
    )
    return {"ok": True}


@router.delete("/chat")
def clear_chat() -> Body:
    history.clear()
    return {"ok": True}


@router.delete("/history")
def delete_history(body: Body = JsonBody) -> Body:
    ids = body.get("ids")
    if not isinstance(ids, list) or not all(isinstance(i, str) for i in ids):
        raise Fail(400, "ids must be a list")
    return {"deleted": history.delete(ids)}


@router.get("/history/search")
def search_history(q: str = "") -> Body:
    if not q.strip():
        raise Fail(400, "q is required")
    return {"results": history.search(q)}


@router.get("/history/export")
def export_history(format: str = "md") -> Response:
    kind = "json" if format == "json" else "md"
    return Response(
        history.export(kind),
        media_type="application/json" if kind == "json" else "text/markdown",
        headers={"Content-Disposition": f'attachment; filename="chat-history.{kind}"'},
    )


@router.post("/followups")
def followups(body: Body = JsonBody) -> Body:
    try:
        return {"suggestions": writing.followups(_text(body, "reply", 200_000))}
    except Fail:
        raise
    except Exception as exc:  # a missing suggestion is no reason for an error
        log.info("no follow-ups: %s", exc)
        return {"suggestions": []}


@router.get("/greeting")
def greeting(local: str = "", headlines: str = "") -> Body:
    items = news.headlines(settings.get()["rssFeeds"], 3) if headlines == "1" else []
    return {"text": writing.greeting(admin.local_time(local), items)}


@router.post("/attachments")
async def attachments(request: Request) -> Body:
    form = await request.form()
    file = form.get("file")
    if not hasattr(file, "read"):
        raise Fail(400, "file is required")
    data = await _upload(file, documents.MAX_ATTACHMENT)
    name, mime = file.filename or "file", file.content_type or ""
    project = str(form.get("projectId") or "")

    def work() -> Body:
        text = documents.extract(name, mime, data)
        if not text:
            raise Fail(400, "The file is empty.")
        block, cut = documents.attachment(
            name, text, providers.active()["contextWindow"]
        )
        saved = None
        if form.get("save") == "1":
            saved = documents.add(
                name,
                mime,
                text[: documents.MAX_CHARS],
                int(project) if project.isdigit() else None,
            )["id"]
        return {"name": name, "block": block, "truncated": cut, "savedId": saved}

    return await run_in_threadpool(work)


@router.post("/tts")
def tts(body: Body = JsonBody) -> Response:
    return Response(
        bridge.get().speak(_text(body, "text", 5000)), media_type="audio/wav"
    )


@router.post("/stt")
async def stt(audio: UploadFile) -> Body:
    data = await _upload(audio, 25_000_000)
    s = settings.get()
    ext = Path(audio.filename or "").suffix.strip(".") or "webm"
    if bridge.get().can_transcribe():
        return {"text": await bridge.get().transcribe(data, ext, s["sttLanguage"])}
    if not s["sttApiKey"]:
        raise bridge.Unavailable(
            "Speech recognition is not available. Start the full app, or add a free Groq key in Settings."
        )
    async with httpx.AsyncClient(timeout=60) as http:
        r = await http.post(
            "https://api.groq.com/openai/v1/audio/transcriptions",
            headers={"Authorization": f"Bearer {s['sttApiKey']}"},
            files={"file": (f"audio.{ext}", data, audio.content_type or "audio/webm")},
            data={"model": "whisper-large-v3-turbo", "language": s["sttLanguage"][:2]},
        )
    if r.status_code != 200:
        raise llm.LLMError(llm._message(r.status_code, r.text), r.status_code)
    return {"text": r.json().get("text", "").strip()}


@router.post("/writing")
def write(body: Body = JsonBody) -> Body:
    text = _text(body, "text", writing.MAX_CHARS)
    return {"result": writing.rewrite(text, _text(body, "mode", 80))}


@router.post("/guide")
def guide(body: Body = JsonBody) -> Body:
    return {"answer": admin.guide_answer(_text(body, "question", 500))}


# --- settings and providers --------------------------------------------------------------


@router.get("/settings")
def get_settings() -> Body:
    return settings.public()


@router.put("/settings")
def put_settings(body: Body = JsonBody) -> Body:
    if bad := settings.problems(body):
        raise Fail(400, "; ".join(bad), issues=bad)
    settings.save(body)
    return settings.public()


@router.get("/setup")
def get_setup() -> Body:
    return admin.setup()


@router.post("/setup")
def post_setup(body: Body = JsonBody) -> Body:
    picks, done = body.get("picks"), body.get("done")
    if picks is not None and not isinstance(picks, list):
        raise Fail(400, "picks must be a list")
    admin.save_setup(picks, done if isinstance(done, bool) else None)
    return admin.setup()


@router.get("/providers")
def get_providers() -> Body:
    now = providers.active()
    keys = ("id", "name", "model", "visionCapable", "toolCapable")
    return {
        "providers": [providers.public(p, now["id"]) for p in providers.listing()],
        "activeId": now["id"],
        "active": {k: now[k] for k in keys},
    }


def _provider(p: Body | None) -> Body:
    return {
        "provider": providers.public(
            _found(p, "provider not found"), providers.active()["id"]
        )
    }


def _provider_body(body: Body, new: bool = False) -> Body:
    if bad := providers.problems(body, new):
        raise Fail(400, "; ".join(bad), issues=bad)
    return body


@router.post("/providers", status_code=201)
def add_provider(body: Body = JsonBody) -> Body:
    return _provider(providers.create(_provider_body(body, new=True)))


@router.patch("/providers")
def change_provider(body: Body = JsonBody) -> Body:
    return _provider(providers.change(_id(body), _provider_body(body)))


@router.put("/providers")
def use_provider(body: Body = JsonBody) -> Body:
    chosen = body.get("activeId")
    if type(chosen) is not int:
        raise Fail(400, "activeId is required")
    _found(providers.set_active(chosen), "provider not found")
    return _provider(providers.find(chosen))


@router.delete("/providers")
def delete_provider(body: Body = JsonBody) -> Body:
    _found(db.delete("jv_providers", _id(body)), "provider not found")
    return {"ok": True}


@router.get("/models")
def get_models() -> Body:
    p = providers.active()
    return {"models": llm.list_models(p["baseUrl"], p["apiKey"], providers.keyless(p))}


@router.post("/models")
def find_models(body: Body = JsonBody) -> Body:
    base = providers.clean_url(_text(body, "baseUrl", 500, required=False))
    key = _text(body, "apiKey", 5000, required=False).strip()
    saved = providers.find(body.get("providerId")) if body.get("providerId") else None
    base = base or (saved or {}).get("baseUrl", "")
    if saved and not key and saved["baseUrl"] == base:
        key = saved["apiKey"]
    free = providers.keyless({"kind": body.get("kind"), "baseUrl": base})
    return {"models": llm.list_models(base, key, free)}


@router.patch("/models")
def set_model(body: Body = JsonBody) -> Body:
    providers.set_model(_text(body, "model", 300).strip())
    return {"ok": True}


# --- projects and personas ----------------------------------------------------------------


def _things(kind: str, path: str) -> None:
    def every() -> Body:
        return {path: store.things(kind)}

    def add(body: Body = JsonBody) -> Body:
        return {kind: store.save_thing(kind, body)}

    def change(body: Body = JsonBody) -> Body:
        return {kind: _found(store.save_thing(kind, body, _id(body)))}

    def remove(id: int) -> Body:
        _found(store.delete_thing(kind, id))
        return {"ok": True}

    for method, call in (
        ("GET", every),
        ("POST", add),
        ("PATCH", change),
        ("DELETE", remove),
    ):
        router.add_api_route(
            f"/{path}", call, methods=[method], name=f"{method} {path}"
        )


_things("project", "projects")
_things("persona", "personas")


# --- documents and inbox -------------------------------------------------------------------


@router.get("/documents")
def get_documents() -> Body:
    return {"documents": documents.listing()}


@router.post("/documents", status_code=201)
async def add_document(request: Request) -> Body:
    form = await request.form()
    file = form.get("file")
    if not hasattr(file, "read"):
        raise Fail(400, "file is required")
    name, mime = (file.filename or "document")[:300], file.content_type or ""
    pdf = documents.is_pdf(name, mime)
    data = await _upload(file, documents.MAX_PDF if pdf else documents.MAX_TEXT)
    project = str(form.get("projectId") or "")

    def work() -> Body:
        text = documents.extract(name, mime, data)
        if not text:
            raise Fail(400, "The file is empty.")
        kept = text[: documents.MAX_CHARS]
        out = documents.add(
            name, mime, kept, int(project) if project.isdigit() else None
        )
        if len(text) > len(kept):
            out["warning"] = "Only the first 200,000 characters were indexed."
        return out

    return await run_in_threadpool(work)


@router.delete("/documents")
def delete_document(id: int) -> Body:
    _found(documents.remove(id))
    return {"ok": True}


@router.get("/documents/{doc_id}")
def get_document(doc_id: int) -> Body:
    doc = _found(next((d for d in documents.listing() if d["id"] == doc_id), None))
    return {"document": doc, "content": documents.text_of(doc_id)}


@router.patch("/documents/{doc_id}")
def move_document(doc_id: int, body: Body = JsonBody) -> Body:
    project = body.get("projectId")
    if project is not None and not store.thing("project", project):
        raise Fail(404, "project not found")
    _found(db.update("jv_documents", doc_id, project_id=project))
    return {"ok": True}


@router.get("/inbox")
def get_inbox() -> Body:
    return {"items": inbox.listing()}


@router.post("/inbox")
async def add_inbox(request: Request) -> Body:
    if request.headers.get("content-type", "").startswith("multipart/"):
        file = (await request.form()).get("file")
        if not hasattr(file, "read"):
            raise Fail(400, "file is required")
        data = await _upload(file, inbox.MAX_FILE)
        return {
            "item": inbox.add(
                name=file.filename or "file", mime=file.content_type or "", data=data
            )
        }
    return {"item": inbox.add(_text(await _json(request), "text").strip())}


@router.get("/inbox/{item_id}")
def get_inbox_item(item_id: int) -> Response:
    r = _found(db.one("SELECT * FROM jv_inbox WHERE id=?", item_id))
    if r["data"] is None:
        return Response(r["content"], media_type="text/plain")
    return _file(
        r["data"], r["mime"], r["name"], download=not r["mime"].startswith("image/")
    )


@router.delete("/inbox/{item_id}")
def delete_inbox_item(item_id: int) -> Body:
    _found(db.delete("jv_inbox", item_id))
    return {"ok": True}


# A stored file must never run as a page of this app.
LOCKED = {
    "Content-Security-Policy": "default-src 'none'; style-src 'unsafe-inline'; sandbox",
    "X-Content-Type-Options": "nosniff",
}


def _file(data: bytes, mime: str, name: str, download: bool) -> Response:
    from urllib.parse import quote

    how = "attachment" if download else "inline"
    headers = {
        **LOCKED,
        "Content-Disposition": f"{how}; filename*=UTF-8''{quote(name)}",
    }
    safe = mime if mime in media.IMAGE_TYPES else "application/octet-stream"
    return Response(data, media_type=safe, headers=headers)


# --- my data --------------------------------------------------------------------------------


@router.get("/data/todos")
def get_todos() -> Body:
    return {"todos": store.todos()}


@router.post("/data/todos", status_code=201)
def add_todo(body: Body = JsonBody) -> Body:
    return {"todo": store.add_todo(_text(body, "text", 2000).strip())}


@router.patch("/data/todos")
def change_todo(body: Body = JsonBody) -> Body:
    text = _text(body, "text", 2000).strip() if "text" in body else None
    done = body.get("done") if isinstance(body.get("done"), bool) else None
    return {"todo": _found(store.change_todo(_id(body), text, done))}


@router.get("/data/notes")
def get_notes() -> Body:
    return {"notes": store.notes()}


@router.post("/data/notes", status_code=201)
def add_note(body: Body = JsonBody) -> Body:
    text = _text(body, "body", 1_000_000, required=False)
    return {"note": store.add_note(_text(body, "title", 300).strip(), text)}


@router.patch("/data/notes")
def change_note(body: Body = JsonBody) -> Body:
    values = {}
    if "title" in body:
        values["title"] = _text(body, "title", 300).strip()
    if "body" in body:
        values["body"] = _text(body, "body", 1_000_000, required=False)
    return {"note": _found(store.change_note(_id(body), **values))}


@router.get("/data/memories")
def get_memories() -> Body:
    found = store.memories(limit=1000)
    return {"memories": [{k: v for k, v in m.items() if k != "_vector"} for m in found]}


@router.post("/data/memories", status_code=201)
def add_memory(body: Body = JsonBody) -> Body:
    return {"memory": store.remember(_text(body, "content", 2000), "user")}


@router.get("/data/events")
def get_events() -> Body:
    return {"events": store.events()}


@router.post("/data/events", status_code=201)
def add_event(body: Body = JsonBody) -> Body:
    note = _text(body, "notes", required=False)
    return {
        "event": store.add_event(
            _text(body, "title", 300), _text(body, "startAt", 64), note
        )
    }


@router.get("/data/reminders")
def get_reminders() -> Body:
    return {"reminders": store.reminders()}


@router.post("/data/reminders", status_code=201)
def add_reminder(body: Body = JsonBody) -> Body:
    due = db.parse_time(body.get("dueAt"))
    if due is None:
        raise Fail(400, "dueAt must be a date and time")
    return {"reminder": store.add_reminder(_text(body, "text", 2000).strip(), due)}


DATA = {
    "todos": "jv_todos",
    "notes": "jv_notes",
    "memories": "memory",
    "events": "jv_events",
    "reminders": "reminders",
    "automations": "jv_rules",
}


@router.delete("/data/{kind}")
def delete_data(kind: str, id: int) -> Body:
    _found(db.delete(_found(DATA.get(kind)), id))
    return {"deleted": id}


@router.get("/data/automations")
def get_rules() -> Body:
    return {"rules": automations.listing()}


@router.post("/data/automations")
def post_rule(body: Body = JsonBody) -> Body:
    if body.get("action") == "run":
        return _found(automations.run(_id(body)))
    source = _text(body, "triggerSource", 64, required=False).strip().lower() or None
    rule = automations.add(
        _text(body, "name", 120),
        _text(body, "whenText", 2000),
        _text(body, "thenText", 2000),
        source,
    )
    return {"rule": rule}


@router.patch("/data/automations")
def change_rule(body: Body = JsonBody) -> Body:
    values: Body = {}
    for key, column in (
        ("name", "name"),
        ("whenText", "when_text"),
        ("thenText", "then_text"),
    ):
        if key in body:
            values[column] = _text(body, key, 2000)
    if "triggerSource" in body:
        source = _text(body, "triggerSource", 64, required=False)
        values["trigger_source"] = source.strip().lower() or None
    if isinstance(body.get("enabled"), bool):
        values["enabled"] = body["enabled"]
    return {"rule": _found(automations.change(_id(body), **values))}


@router.get("/data/automations/runs")
def get_runs() -> Body:
    return {"runs": automations.runs()}


@router.post("/hooks/{source}")
def hook(source: str) -> Body:
    """For your own scripts on this PC: checks the rules tied to *source*."""
    return {"results": automations.trigger(source)}


# --- media -----------------------------------------------------------------------------------


@router.get("/images")
def get_images(page: int = 0) -> Body:
    return media.images(max(0, page))


@router.post("/images")
def make_image(body: Body = JsonBody) -> Body:
    style = _text(body, "style", 40, required=False)
    return {"image": media.make_image(_text(body, "prompt", 4000), style)}


@router.delete("/images")
def delete_image(id: int) -> Body:
    _found(db.delete("jv_images", id))
    return {"ok": True}


@router.get("/images/{image_id}")
def get_image(image_id: int, download: str = "") -> Response:
    r = _found(db.one("SELECT * FROM jv_images WHERE id=?", image_id))
    ext = r["mime"].split("/")[-1].split("+")[0]
    out = _file(r["data"], r["mime"], f"image-{image_id}.{ext}", download == "1")
    out.headers["Cache-Control"] = "private, max-age=31536000, immutable"
    return out


@router.get("/videos/{video_id}")
def get_video(video_id: int) -> Response:
    path, mime = _found(media.video_file(video_id))
    return FileResponse(path, media_type=mime, headers=LOCKED)


@router.get("/films")
def get_films() -> Body:
    return {"films": media.films()}


@router.get("/films/{film_id}")
def get_film(film_id: int) -> Body:
    return {"film": _found(media.film(film_id))}


# --- scheduled agents, skills, MCP, mail -------------------------------------------------------


def _task_values(body: Body, new: bool) -> Body:
    out: Body = {}
    if new or "name" in body:
        out["name"] = _text(body, "name", 120).strip()
    if new or "kind" in body:
        out["kind"] = body.get("kind", "digest")
        if out["kind"] not in ("digest", "monitor"):
            raise Fail(400, "kind must be digest or monitor")
    if new or "cron" in body:
        out["cron"] = _text(body, "cron", 100, required=False).strip() or "0 13 * * *"
        if not scheduler.valid_cron(out["cron"]):
            raise Fail(400, f"Invalid cron expression: {out['cron']}")
    if "prompt" in body:
        out["prompt"] = _text(body, "prompt", 4000, required=False)
    return out


@router.get("/tasks")
def get_tasks() -> Body:
    return {"tasks": scheduler.listing()}


@router.post("/tasks", status_code=201)
def add_task(body: Body = JsonBody) -> Body:
    return {"task": scheduler.add(**_task_values(body, new=True))}


@router.patch("/tasks/{task_id}")
def change_task(task_id: int, body: Body = JsonBody) -> Body:
    values = _task_values(body, new=False)
    if isinstance(body.get("enabled"), bool):
        values["enabled"] = body["enabled"]
        old = scheduler.find(task_id)
        if body["enabled"] and old and not old["enabled"]:
            # Switched on again: wait for the next time, do not catch up.
            values["last_run"] = db.now()
    _found(db.update("jv_tasks", task_id, **values), "task not found")
    return {"task": scheduler.find(task_id)}


@router.post("/tasks/{task_id}")
def run_task(task_id: int) -> Body:
    return _found(scheduler.run(task_id), "task not found")


@router.delete("/tasks/{task_id}")
def delete_task(task_id: int) -> Body:
    _found(db.delete("jv_tasks", task_id), "task not found")
    return {"ok": True}


@router.get("/tasks/{task_id}/audio")
def task_audio(task_id: int) -> Response:
    r = _found(
        db.one("SELECT audio FROM jv_tasks WHERE id=?", task_id), "task not found"
    )
    return Response(_found(r["audio"]), media_type="audio/wav")


@router.get("/skills")
def get_skills() -> Body:
    return {"skills": skills.listing(), "disabled": skills.disabled()}


@router.post("/skills", status_code=201)
def add_skill(body: Body = JsonBody) -> Body:
    ref = _text(body, "ref", 100, required=False) or "main"
    path = _text(body, "path", 300, required=False) or "SKILL.md"
    return {"installed": skills.install(_text(body, "repo", 200).strip(), ref, path)}


@router.delete("/skills")
def delete_skill(body: Body = JsonBody) -> Body:
    _found(skills.remove(_text(body, "name", 200)))
    return {"ok": True}


@router.get("/mcp")
def get_mcp() -> Body:
    return {"servers": [mcp.public(s) for s in mcp.servers()]}


@router.post("/mcp")
def add_mcp(body: Body = JsonBody) -> Body:
    return {"server": mcp.public(_found(mcp.save(body)))}


@router.patch("/mcp")
def change_mcp(body: Body = JsonBody) -> Body:
    return {"server": mcp.public(_found(mcp.save(body, _id(body))))}


@router.delete("/mcp")
def delete_mcp(id: int) -> Body:
    _found(db.delete("jv_mcp", id))
    return {"ok": True}


@router.post("/mcp/oauth/start")
def start_oauth(request: Request, id: int) -> Body:
    port = request.url.port or 80
    try:
        # Always this PC's own address: the answer must come back here.
        url = mcp.start_sign_in(id, f"http://127.0.0.1:{port}/api/mcp/oauth/callback")
    except LookupError:
        raise Fail(404, "not found") from None
    except RuntimeError as exc:
        raise Fail(400, str(exc)) from exc
    return {"authUrl": url}


@router.get("/mcp/oauth/callback")
def finish_oauth(code: str = "", state: str = "") -> RedirectResponse:
    try:
        ok = bool(code) and mcp.finish_sign_in(code, state)
    except Exception as exc:
        log.warning("MCP sign-in failed: %s", type(exc).__name__)
        ok = False
    return RedirectResponse(f"/?mcp={'connected' if ok else 'failed'}#/settings", 303)


@router.get("/gmail/auth")
def gmail() -> Body:
    if not google.mail_connected():
        raise Fail(400, "not configured")
    return {"connected": True}


# --- usage, storage, backup ---------------------------------------------------------------------


@router.get("/usage")
def get_usage() -> Body:
    return admin.usage()


@router.get("/storage")
def get_storage() -> Body:
    return admin.storage()


@router.delete("/storage")
def clean_storage() -> Body:
    return admin.clean()


@router.get("/diagnostics")
def get_diagnostics() -> Body:
    return admin.diagnostics()


@router.get("/backup")
def get_backup() -> JSONResponse:
    day = (db.iso(db.now()) or "")[:10]
    name = f"{config.name().lower().replace(' ', '-')}-backup-{day}.json"
    return JSONResponse(
        backup.export(),
        headers={"Content-Disposition": f'attachment; filename="{name}"'},
    )


@router.post("/backup")
def post_backup(body: Body = JsonBody) -> Body:
    return {"restored": backup.restore(body)}


@router.api_route("/{path:path}", methods=["GET", "POST", "PUT", "PATCH", "DELETE"])
def unknown(path: str) -> Body:
    """Without this, a wrong address would get the web page as its answer."""
    raise Fail(404, "not found")


# --- running ---------------------------------------------------------------------------------------


def _start() -> None:
    package = logging.getLogger("jarvis")
    if admin.logs not in package.handlers:
        package.addHandler(admin.logs)
        package.setLevel(logging.INFO)
    scheduler.start()


def mount(app: FastAPI) -> None:
    """Join Ultron's server. Called once from its `create_app`."""
    bridge.use(bridge.UltronBridge(app))
    app.include_router(router)
    _start()


def create_app(dist: Path | None = None, clock: bool = True) -> FastAPI:
    """This package alone: chat, tools and data, without voice and PC control."""
    app = FastAPI(title=config.name(), docs_url=None, redoc_url=None, openapi_url=None)
    app.add_middleware(guard.Guard)
    app.include_router(router)
    if clock:
        _start()
    dist = dist or config.ROOT / "src" / "ultron" / "server" / "static"

    @app.get("/{path:path}", include_in_schema=False)
    def page(path: str) -> Response:
        if path.startswith("v1/"):  # Ultron's engine, which is not running here
            return JSONResponse({"error": "not found"}, 404)
        if found := pages.page(path, dist):
            return found
        file = (dist / path).resolve()
        if path and file.is_relative_to(dist.resolve()) and file.is_file():
            return FileResponse(file)
        if not (dist / "index.html").is_file():
            return Response(
                "Build the interface first: npm run build in frontend/", 503
            )
        return FileResponse(dist / "index.html", headers={"Cache-Control": "no-cache"})

    return app


__all__ = ["create_app", "mount", "router"]
