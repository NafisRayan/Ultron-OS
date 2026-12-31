"""Mail, calendar and tasks.

Two ways to connect, both set up in Ultron's Connections screen:
- a Gmail address with an app password: read, draft and send mail;
- Google sign-in: mail, calendar and tasks.
"""

from __future__ import annotations

import base64
import email
import email.header
import email.message
import imaplib
import re
import smtplib
import ssl
import time
from datetime import datetime, timedelta, timezone
from email.message import EmailMessage
from typing import Any
from urllib.parse import quote

import httpx

from jarvis import bridge, db, documents

GMAIL = "https://gmail.googleapis.com/gmail/v1/users/me"
CALENDAR = "https://www.googleapis.com/calendar/v3/calendars/primary/events"
TASKS = "https://tasks.googleapis.com/tasks/v1/lists/@default/tasks"
MAIL_HELP = "Gmail is not configured. Add it in Control → Connections."
GOOGLE_HELP = "This needs Google sign-in. Connect Google in Control → Connections."


class NotConnected(RuntimeError):
    pass


def _api(method: str, url: str, **kw: Any) -> dict[str, Any]:
    token = bridge.get().google_token()
    if not token:
        raise NotConnected(GOOGLE_HELP)
    r = httpx.request(
        method, url, headers={"Authorization": f"Bearer {token}"}, timeout=30, **kw
    )
    if r.status_code == 401:
        token = bridge.get().google_token(refresh=True)
        r = httpx.request(
            method, url, headers={"Authorization": f"Bearer {token}"}, timeout=30, **kw
        )
    if r.status_code == 403:
        raise NotConnected(
            "Google refused this. Reconnect Google in Control → Connections to allow it."
        )
    r.raise_for_status()
    return r.json() if r.content else {}


def mail_connected() -> bool:
    return bool(bridge.get().mail_login() or bridge.get().google_token())


# --- mail -----------------------------------------------------------------------


def _decode(value: str | None) -> str:
    return str(
        email.header.make_header(email.header.decode_header(value or ""))
    ).strip()


def _body(msg: email.message.Message, limit: int = 8000) -> str:
    html = ""
    for part in msg.walk():
        kind = part.get_content_type()
        if part.get_filename() or kind not in ("text/plain", "text/html"):
            continue
        raw = part.get_payload(decode=True)
        if not isinstance(raw, bytes):
            continue
        try:
            text = raw.decode(part.get_content_charset() or "utf-8", "replace")
        except LookupError:  # a character set Python does not know
            text = raw.decode("utf-8", "replace")
        if kind == "text/plain" and text.strip():
            return text.strip()[:limit]
        html = html or text
    from jarvis.search import strip_tags

    html = re.sub(r"<(style|script)\b.*?</\1\s*>", " ", html, flags=re.I | re.S)
    return strip_tags(html)[:limit]


class _Imap:
    def __init__(self, folder: str = "INBOX", readonly: bool = True) -> None:
        self.folder, self.readonly = folder, readonly

    def __enter__(self) -> imaplib.IMAP4_SSL:
        login = bridge.get().mail_login()
        if not login:
            raise NotConnected(MAIL_HELP)
        self.imap = imaplib.IMAP4_SSL(
            "imap.gmail.com", timeout=20, ssl_context=ssl.create_default_context()
        )
        self.imap.login(*login)
        self.imap.select(self.folder, readonly=self.readonly)
        return self.imap

    def __exit__(self, *_: object) -> None:
        self.imap.logout()


def _imap_fetch(
    imap: imaplib.IMAP4_SSL, uid: str, what: str
) -> email.message.Message | None:
    _, data = imap.uid("fetch", uid, what)
    for part in data or []:
        if isinstance(part, tuple):
            return email.message_from_bytes(part[1])
    return None


def _summary(mail_id: str, msg: email.message.Message, snippet: str) -> dict[str, str]:
    return {
        "id": mail_id,
        "from": _decode(msg.get("From")),
        "subject": _decode(msg.get("Subject")) or "(no subject)",
        "snippet": snippet,
        "date": msg.get("Date", ""),
    }


def recent_mail(count: int = 10) -> list[dict[str, str]]:
    if bridge.get().mail_login():
        with _Imap() as imap:
            _, data = imap.uid("search", None, "ALL")  # type: ignore[arg-type]
            uids = data[0].split()[-count:][::-1]
            out = []
            for raw in uids:
                msg = _imap_fetch(imap, raw.decode(), "(BODY.PEEK[]<0.20000>)")
                if msg:
                    snippet = " ".join(_body(msg, 300).split())[:200]
                    out.append(_summary(raw.decode(), msg, snippet))
            return out
    found = _api(
        "GET", f"{GMAIL}/messages", params={"labelIds": "INBOX", "maxResults": count}
    )
    out = []
    for item in found.get("messages", []):
        m = _api("GET", f"{GMAIL}/messages/{item['id']}", params={"format": "metadata"})
        msg = EmailMessage()
        for h in m["payload"].get("headers", []):
            if (
                h["name"].lower() in ("from", "subject", "date")
                and h["name"] not in msg
            ):
                msg[h["name"]] = " ".join(h["value"].split())
        out.append(_summary(item["id"], msg, m.get("snippet", "")))
    return out


def _full(mail_id: str) -> email.message.Message:
    msg = None
    if bridge.get().mail_login():
        if not mail_id.isdigit():
            raise ValueError("Unknown email id.")
        with _Imap() as imap:
            msg = _imap_fetch(imap, mail_id, "(BODY.PEEK[])")
    else:
        found = _api(
            "GET",
            f"{GMAIL}/messages/{quote(mail_id, safe='')}",
            params={"format": "raw"},
        )
        msg = email.message_from_bytes(base64.urlsafe_b64decode(found["raw"] + "=="))
    if msg is None:
        raise ValueError("That email was not found.")
    return msg


def _as_text(msg: email.message.Message) -> str:
    return (
        f"From: {_decode(msg.get('From'))}\nSubject: {_decode(msg.get('Subject'))}\n"
        f"Date: {msg.get('Date', '')}\n\n{_body(msg) or '(empty)'}"
    )


def read_mail(mail_id: str) -> str:
    return _as_text(_full(mail_id))


def sync_mail(count: int = 100) -> dict[str, int]:
    """Puts recent mail into the document search. Known mails are skipped, and it
    stops after a minute with what it has."""
    known = {
        r["name"]
        for r in db.rows("SELECT name FROM jv_documents WHERE mime='message/rfc822'")
    }
    stop = time.monotonic() + 60
    added = skipped = 0

    def store(mail_id: str, msg: email.message.Message | None) -> None:
        nonlocal added
        if msg is not None:
            documents.add(f"gmail-{mail_id}", "message/rfc822", _as_text(msg))
            added += 1

    if bridge.get().mail_login():
        with _Imap() as imap:
            _, data = imap.uid("search", None, "ALL")  # type: ignore[arg-type]
            for raw in data[0].split()[-count:][::-1]:
                uid = raw.decode()
                if f"gmail-{uid}" in known:
                    skipped += 1
                elif time.monotonic() < stop:
                    store(uid, _imap_fetch(imap, uid, "(BODY.PEEK[]<0.200000>)"))
    else:
        found = _api("GET", f"{GMAIL}/messages", params={"maxResults": count})
        for item in found.get("messages", []):
            if f"gmail-{item['id']}" in known:
                skipped += 1
            elif time.monotonic() < stop:
                store(item["id"], _full(item["id"]))
    return {"indexed": added, "skipped": skipped}


ADDRESS = re.compile(r"[^@\s<>,;]+@[^@\s<>,;]+\.[^@\s<>,;]+")


def compose(to: str, subject: str, body: str) -> EmailMessage:
    """One line per header, so text from a page cannot add a hidden recipient."""
    to = " ".join(to.split())
    if not ADDRESS.search(to):
        raise ValueError(f'"{to}" is not an email address.')
    msg = EmailMessage()
    login = bridge.get().mail_login()
    if login:
        msg["From"] = login[0]
    msg["To"] = to
    msg["Subject"] = " ".join(subject.split())
    msg.set_content(body)
    return msg


def _raw(msg: EmailMessage) -> dict[str, str]:
    return {"raw": base64.urlsafe_b64encode(bytes(msg)).decode()}


def _drafts_folder(imap: imaplib.IMAP4_SSL) -> str:
    """Gmail translates the folder's name, but always marks it `\\Drafts`."""
    _, folders = imap.list()
    for line in folders or []:
        text = line.decode() if isinstance(line, bytes) else ""
        if "\\Drafts" in text and (found := re.search(r'"([^"]+)"$', text)):
            return found[1]
    return "[Gmail]/Drafts"


def draft(to: str, subject: str, body: str) -> dict[str, Any]:
    msg = compose(to, subject, body)
    if bridge.get().mail_login():
        with _Imap() as imap:
            folder = _drafts_folder(imap)
            status, _ = imap.append(f'"{folder}"', "\\Draft", "", bytes(msg))
        if status != "OK":
            raise RuntimeError("Gmail did not save the draft.")
    else:
        _api("POST", f"{GMAIL}/drafts", json={"message": _raw(msg)})
    return {"ok": True, "note": "Draft saved in your Gmail Drafts folder."}


def send(to: str, subject: str, body: str) -> dict[str, Any]:
    """Only ever called with input the owner approved (see approvals.py)."""
    msg = compose(to, subject, body)
    login = bridge.get().mail_login()
    if login:
        with smtplib.SMTP_SSL(
            "smtp.gmail.com", 465, timeout=30, context=ssl.create_default_context()
        ) as smtp:
            smtp.login(*login)
            smtp.send_message(msg)
    else:
        _api("POST", f"{GMAIL}/messages/send", json=_raw(msg))
    return {"ok": True, "note": f"Email sent to {msg['To']}."}


# --- calendar and tasks -----------------------------------------------------------


def _event(e: dict[str, Any]) -> dict[str, str]:
    start, end = e.get("start") or {}, e.get("end") or {}
    return {
        "id": e.get("id", ""),
        "title": e.get("summary") or "(no title)",
        "start": start.get("dateTime") or start.get("date") or "",
        "end": end.get("dateTime") or end.get("date") or "",
        "location": e.get("location", ""),
        "notes": e.get("description", ""),
    }


def calendar(days: int = 7, query: str = "") -> list[dict[str, str]]:
    if not bridge.get().google_token():
        found = bridge.get().calendar(days)
        if found is None:
            raise NotConnected(
                "Calendar is not connected. Add it in Control → Connections."
            )
        return [e for e in found if query.lower() in str(e).lower()]
    now = datetime.now(timezone.utc)
    params: dict[str, Any] = {
        "timeMin": now.isoformat(),
        "timeMax": (now + timedelta(days=days)).isoformat(),
        "singleEvents": "true",
        "orderBy": "startTime",
        "maxResults": 25,
    }
    if query:
        params["q"] = query
    return [_event(e) for e in _api("GET", CALENDAR, params=params).get("items", [])]


def create_event(
    title: str, start_at: str, minutes: int = 30, notes: str = ""
) -> dict[str, str]:
    start = db.parse_time(start_at)
    if start is None:
        raise ValueError(f"Invalid start time: {start_at}")
    body = {
        "summary": title,
        "description": notes,
        "start": {"dateTime": db.iso(start)},
        "end": {"dateTime": db.iso(start + minutes * 60)},
    }
    return _event(_api("POST", CALENDAR, json=body))


def _task(t: dict[str, Any]) -> dict[str, str]:
    return {k: t.get(k, "") for k in ("id", "title", "due", "notes")}


def tasks(limit: int = 20) -> list[dict[str, str]]:
    params = {"showCompleted": "false", "maxResults": limit}
    return [_task(t) for t in _api("GET", TASKS, params=params).get("items", [])]


def add_task(title: str, due_at: str = "", notes: str = "") -> dict[str, str]:
    body = {"title": title, "notes": notes}
    if due_at:
        due = db.parse_time(due_at)
        if due is None:
            raise ValueError(f"Invalid due time: {due_at}")
        body["due"] = db.iso(due) or ""
    return _task(_api("POST", TASKS, json=body))
