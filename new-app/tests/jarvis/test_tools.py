import time

import httpx
import pytest

from conftest import call
from jarvis import (
    automations,
    bridge,
    calc,
    db,
    google,
    history,
    llm,
    mcp,
    media,
    news,
    providers,
    scheduler,
    search,
    settings,
    skills,
    store,
    tools,
    web,
    writing,
)

SENDS = {
    "send_email",
    "create_calendar_event",
    "add_task",
    "generate_video",
    "make_film",
}


def ctx(**kw):
    return tools.Context(provider=providers.active(), **kw)


def use(name, **args):
    tool = tools.build(ctx())[name]
    return tool.run(tools.prepare(tool, args))


def test_what_asks_first_and_what_runs_alone():
    everything = tools.build(ctx())
    assert {n for n, t in everything.items() if t.ask} == SENDS
    assert not SENDS & tools.build(ctx(headless=True)).keys()
    for t in everything.values():
        assert len(t.name) <= 64 and t.schema["type"] == "object"


def test_arguments_are_made_to_fit():
    schema = tools.build(ctx())["get_news"].schema
    assert tools.check(schema, {"count": "99"}) == {"count": 20}
    assert tools.check(schema, {}) == {"count": 10}
    with pytest.raises(ValueError):
        tools.check(schema, {"count": "many"})
    with pytest.raises(ValueError):
        tools.check(schema, [])


@pytest.mark.parametrize(
    ("text", "value"),
    [
        ("2+3*4", 14),
        ("2^10", 1024),
        ("-2**2", -4),
        ("sqrt(16)+abs(-1)", 5),
        ("7%4", 3),
        ("(1+2)/4", 0.75),
    ],
)
def test_calculator(text, value):
    assert calc.calculate(text) == value


@pytest.mark.parametrize(
    "text",
    [
        "9**9**9",
        "__import__('os')",
        "1/0",
        "'a'*3",
        "(-8)**0.5",
        "x",
        "",
        "(" * 300,
        "abs(1,2)",
    ],
)
def test_calculator_refuses(text):
    start = time.monotonic()
    with pytest.raises(ValueError):
        calc.calculate(text)
    assert time.monotonic() - start < 1


def test_personal_tools():
    todo = use("add_todo", text="milk")["todo"]
    assert use("complete_todo", id=str(todo["id"]))["ok"]
    assert use("list_todos")["done"][0]["text"] == "milk"
    use("add_note", title="Wifi", body="100% good")
    assert use("search_notes", query="100%")["count"] == 1
    assert use("search_notes", query="1_0")["count"] == 0
    use("add_event", title="Trip", startAt="2099-05-01T09:00")
    assert use("list_events")["upcoming"][0]["title"] == "Trip"
    use("remember", content="The user drinks tea")
    assert (
        use("search_memory", query="tea")["memories"][0]["content"]
        == "The user drinks tea"
    )
    with pytest.raises(ValueError, match="past"):
        use("set_reminder", text="x", dueAt="2020-01-01T00:00")
    assert use("get_current_datetime", timezone="Asia/Dhaka")["offset"] == "+0600"
    assert use("get_current_datetime", timezone="Not/AZone")["timezone"] == "UTC"
    assert use("get_weather")["error"].startswith("No location")


# --- search ------------------------------------------------------------------------------------

HIT = {
    "title": "Ada Lovelace",
    "url": "https://a.example/ada",
    "description": "mathematician",
}
OTHER = {"title": "Buy shoes", "url": "https://b.example", "description": "cheap"}


@pytest.fixture
def engines(monkeypatch):
    """What each engine returns, or raises."""
    plan, asked = {}, []

    def answer(name):
        asked.append(name)
        out = plan.get(name, RuntimeError("down"))
        if isinstance(out, Exception):
            raise out
        return out

    monkeypatch.setattr(search, "_free", lambda e, q, n: answer(e))
    monkeypatch.setattr(search, "_wikipedia", lambda q, n: answer("wikipedia"))
    monkeypatch.setattr(search, "_tavily", lambda q, k, n: answer("tavily"))
    return plan, asked


def test_search_moves_on_from_unrelated_results(engines):
    plan, asked = engines
    plan.update(mojeek=[OTHER], brave=[HIT, HIT])
    assert search.search("who is Ada Lovelace?") == [HIT]
    assert asked == ["mojeek", "brave"]
    search.search("Who is  ada lovelace?")
    assert len(asked) == 2  # remembered


def test_search_that_is_down_says_so(engines):
    with pytest.raises(
        search.SearchUnavailable, match="does not mean that nothing exists"
    ):
        search.search("ada lovelace")


def test_nothing_found_is_only_said_when_every_engine_answered(engines):
    engines[0].update({e: [] for e in (*search.ENGINES, "wikipedia")})
    assert search.search("qwzx") == []


def test_blocked_engine_rests(engines):
    plan, asked = engines
    plan.update(mojeek=RuntimeError("HTTP 429"), brave=[HIT])
    search.search("ada lovelace")
    search._cache.clear()
    search.search("ada lovelace")
    assert asked == ["mojeek", "brave", "brave"]


def test_key_is_tried_first_and_free_search_still_helps(engines):
    plan, asked = engines
    settings.save({"searchProvider": "tavily", "searchApiKey": "k"})
    plan["wikipedia"] = [HIT]
    assert search.search("ada lovelace") == [HIT]
    assert asked[0] == "tavily" and asked[-1] == "wikipedia"


# --- pages from outside ---------------------------------------------------------------------------


@pytest.mark.parametrize(
    "url",
    [
        "http://127.0.0.1/",
        "http://localhost:1/",
        "http://10.0.0.1",
        "http://169.254.169.254/",
        "http://[::1]/",
        "http://[::ffff:127.0.0.1]/",
        "http://100.100.1.1/",
        "file:///c:/x",
        "http://x.internal/",
    ],
)
def test_private_addresses_are_refused(url):
    with pytest.raises(web.Blocked):
        web.fetch(url)


def test_redirect_to_this_pc_is_refused(monkeypatch):
    def reply(request):
        return httpx.Response(302, headers={"location": "http://127.0.0.1/secret"})

    real = httpx.Client
    monkeypatch.setattr(
        web.httpx,
        "Client",
        lambda **kw: real(transport=httpx.MockTransport(reply), **kw),
    )
    monkeypatch.setattr(
        web.socket,
        "getaddrinfo",
        lambda h, p: [
            (0, 0, 0, "", ("127.0.0.1" if h[0] == "1" else "93.184.216.34", 0))
        ],
    )
    with pytest.raises(web.Blocked):
        web.fetch("https://example.com/")


def test_page_and_feed_reading(monkeypatch):
    page = "<title>T &amp; U</title><script>bad()</script><nav>menu</nav><p>Hello <b>world</b></p>"
    kind = {"content-type": "text/html"}
    monkeypatch.setattr(
        web,
        "fetch",
        lambda *a, **k: httpx.Response(200, headers=kind, content=page.encode()),
    )
    assert search.read_page("https://x.example") == "# T & U\n\nT & U Hello world"
    rss = b"<rss><channel><item><title>A &amp; B</title><link>https://n</link><description>&lt;p&gt;Hi&lt;/p&gt;</description></item></channel></rss>"
    assert news.parse(rss, "n")[0] | {"date": ""} == {
        "title": "A & B",
        "link": "https://n",
        "summary": "Hi",
        "source": "n",
        "date": "",
    }
    atom = b'<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>C</title><link href="https://c"/></entry></feed>'
    assert news.parse(atom, "a")[0]["link"] == "https://c"
    with pytest.raises(ValueError):
        news.parse(b'<!DOCTYPE x [<!ENTITY a "b">]><x/>', "bad")


# --- mail ------------------------------------------------------------------------------------------


def test_mail_headers_cannot_be_smuggled():
    msg = google.compose("a@b.example", "Hi\r\nBcc: evil@x.example", "text")
    assert msg["Bcc"] is None and "Bcc" in msg["Subject"]
    with pytest.raises(ValueError):
        google.compose("nobody", "s", "b")
    with pytest.raises(google.NotConnected):
        google.recent_mail()


def test_google_mail_through_the_api(monkeypatch):
    class Signed(bridge.Bridge):
        def google_token(self, refresh=False):
            return "fresh" if refresh else "old"

    bridge.use(Signed())
    calls = []

    def reply(method, url, headers, **kw):
        calls.append((method, url.split("/me/")[-1], headers["Authorization"]))
        request = httpx.Request(method, url)
        if headers["Authorization"] == "Bearer old":
            return httpx.Response(401, request=request)
        if url.endswith("/messages"):
            return httpx.Response(
                200, json={"messages": [{"id": "m1"}]}, request=request
            )
        head = [{"name": "From", "value": "Sam"}, {"name": "Subject", "value": "Hey"}]
        return httpx.Response(
            200, json={"payload": {"headers": head}, "snippet": "s"}, request=request
        )

    monkeypatch.setattr(google.httpx, "request", reply)
    assert google.recent_mail(1)[0] == {
        "id": "m1",
        "from": "Sam",
        "subject": "Hey",
        "snippet": "s",
        "date": "",
    }
    assert calls[1][2] == "Bearer fresh"


# --- quiz, media ------------------------------------------------------------------------------------


def test_a_quiz_with_a_wrong_key_is_left_out():
    good = {"question": "q", "options": list("abcd"), "answerIndex": 0}
    raw = f"```json\n{__import__('json').dumps({'questions': [good, {**good, 'answerIndex': 7}, {**good, 'options': ['a']}]})}\n```"
    assert len(writing.parse_quiz(raw, "t")["questions"]) == 1
    with pytest.raises(ValueError):
        writing.parse_quiz("no", "t")


def test_same_words_same_picture():
    assert media.draw("a hill") == media.draw(" A hill".lower().strip())
    assert media.draw("a hill") != media.draw("a sea")
    # The app draws with Skia, which shows hsl() colours as black.
    assert "hsl(" not in media.draw("a hill")


@pytest.fixture
def video(fake, provider, monkeypatch):
    monkeypatch.setattr(media, "POLL_S", 0)
    providers.change(provider["id"], {"videoModel": "v", "imageModel": "i"})
    fake.routes["POST", "/v1/videos"] = {"id": "job1", "status": "queued"}
    fake.routes["GET", "/v1/videos/job1"] = {"status": "completed"}
    fake.routes["GET", "/v1/videos/job1/content"] = b"MP4DATA"
    return fake


def test_video_is_made_and_served_in_parts(api, video):
    made = media.make_video("sea", "8")
    r = api.get(made["videoUrl"], headers={"range": "bytes=0-2"})
    assert r.status_code == 206 and r.content == b"MP4"
    assert db.rows("SELECT * FROM jv_video_jobs") == []


def test_slow_video_is_kept_for_later(video, monkeypatch):
    video.routes["GET", "/v1/videos/job1"] = {"status": "running"}
    monkeypatch.setattr(media, "WAIT_S", 0)
    with pytest.raises(media.StillRunning):
        media.make_video("sea")
    assert media.check_videos()["stillRunning"] == 1
    video.routes["GET", "/v1/videos/job1"] = {"status": "completed"}
    assert media.check_videos()["completed"][0]["prompt"] == "sea"
    assert media.check_videos() == {"completed": [], "failed": [], "stillRunning": 0}


def test_film(api, video):
    video.replies = [
        'Sure: [{"prompt": "one", "durationSec": 8}, {"prompt": "two", "durationSec": 5}]'
    ]
    made = media.make_film("a trip", 2)
    for _ in range(100):
        film = api.get(made["filmUrl"]).json()["film"]
        if film["status"] != "pending":
            break
        time.sleep(0.05)
    assert film["status"] in ("done", "partial") and film["clips"]
    assert [s["durationSec"] for s in film["scenes"]] == [8, 4]


def test_image_model(video):
    settings.save({"imageMode": "model", "imageEnhance": False})
    video.routes["POST", "/v1/images/generations"] = {
        "data": [{"b64_json": "iVBORw=="}]
    }
    assert media.make_image("hill")["mime"] == "image/png"
    video.routes["POST", "/v1/images/generations"] = {
        "data": [{"url": "http://127.0.0.1/x.png"}]
    }
    with pytest.raises(web.Blocked):
        media.make_image("hill")


# --- scheduler and automations ------------------------------------------------------------------------


def test_cron():
    assert scheduler.valid_cron("*/15 9-17 * * 1-5")
    for bad in ("* * * *", "* * * * * *", "61 * * * *", "@daily", "x"):
        assert not scheduler.valid_cron(bad)
    noon = 1_767_268_800  # 1 January 2026, 12:00 UTC
    assert scheduler.is_due("0 12 * * *", noon - 60, noon)
    assert not scheduler.is_due("0 12 * * *", noon, noon + 60)


def test_task_runs_once_and_reports_in_the_chat(api, fake, provider):
    settings.save({"rssFeeds": []})
    assert api.get("/api/tasks").json()["tasks"][0]["enabled"] is False
    task = api.post(
        "/api/tasks", json={"name": "Brief", "kind": "digest", "cron": "* * * * *"}
    ).json()["task"]
    db.run("UPDATE jv_tasks SET created=created-120")
    fake.replies = ["All quiet, sir."]
    assert scheduler.run_due() == 1
    assert scheduler.run_due() == 0
    assert history.load()[-1]["parts"][0]["text"] == "All quiet, sir."
    fake.replies = [(400, "no money")]
    out = api.post(f"/api/tasks/{task['id']}").json()
    assert out["ok"] is False and "no money" in out["task"]["lastResult"]
    assert api.post("/api/tasks", json={"name": "x", "cron": "bad"}).status_code == 400
    assert api.get(f"/api/tasks/{task['id']}/audio").status_code == 404
    assert api.patch("/api/tasks/99", json={"name": "x"}).json() == {
        "error": "task not found"
    }


def test_reminder_is_posted_once():
    store.add_reminder("tea", db.now() - 5)
    store.add_reminder("ancient", db.now() - 200_000)
    store.add_reminder("later", db.now() + 500)
    assert scheduler.post_reminders() == 1
    assert scheduler.post_reminders() == 0
    assert [m["parts"][0]["text"] for m in history.load()] == ["Reminder: tea"]


def test_automation_acts_but_cannot_send(api, fake, provider, monkeypatch):
    monkeypatch.setattr(google, "send", lambda *a: pytest.fail("sent"))
    rule = api.post(
        "/api/data/automations",
        json={"name": "r", "whenText": "w", "thenText": "t", "triggerSource": "GitHub"},
    ).json()["rule"]
    fake.replies = [
        call("send_email", {"to": "a@b.co", "subject": "s", "body": "b"}),
        call("add_todo", {"text": "from rule"}, "c2"),
        "Done, sir.",
    ]
    assert automations.run_due() == 1
    assert automations.run_due() == 0
    assert store.todos()[0]["text"] == "from rule"
    offered = {t["function"]["name"] for t in fake.chats()[0]["tools"]}
    assert not offered & SENDS
    assert (
        api.get("/api/data/automations/runs").json()["runs"][0]["result"]
        == "Done, sir."
    )
    db.run("UPDATE jv_rules SET last_checked=0")
    assert api.post("/api/hooks/github").json()["results"][0]["id"] == rule["id"]
    assert api.post("/api/hooks/other").json() == {"results": []}
    assert api.delete(f"/api/data/automations?id={rule['id']}").status_code == 200


# --- skills and MCP -------------------------------------------------------------------------------------


def test_skills(api, monkeypatch):
    names = {s["name"] for s in api.get("/api/skills").json()["skills"]}
    assert {"web-search", "daily-briefing"} <= names
    raw = b"---\nname: Web Search\ndescription: mine\n---\nDo it"
    monkeypatch.setattr(web, "fetch", lambda url, **k: httpx.Response(200, content=raw))
    assert api.post("/api/skills", json={"repo": "a/b"}).json() == {
        "installed": "Web Search"
    }
    tool = tools.build(ctx())["skill_web_search"]
    assert "Do it" in tool.run({})["instructions"]
    for bad in ({"repo": "../x"}, {"repo": "a/b", "path": "../../x"}):
        assert api.post("/api/skills", json=bad).status_code == 400
    api.put("/api/settings", json={"disabledSkills": '["daily-briefing"]'})
    assert "skill_daily_briefing" not in tools.build(ctx())
    for name in ("Web Search", "email-triage"):
        assert (
            api.request("DELETE", "/api/skills", json={"name": name}).status_code == 200
        )
    left = {s["name"] for s in skills.listing()}
    assert "web-search" in left and "email-triage" not in left
    assert (skills.config.BUNDLED_SKILLS / "email-triage").is_dir()


def rpc(body, headers):
    if headers.get("authorization") != "Bearer t":
        return 401, {}
    if "id" not in body:
        return 202, {}
    results = {
        "initialize": {"protocolVersion": mcp.VERSION},
        "tools/list": {
            "tools": [
                {"name": "read", "inputSchema": {"type": "object", "properties": {}}},
                {"name": "write it"},
            ]
        },
        "tools/call": {
            "content": [
                {
                    "type": "text",
                    "text": f"ran {(body.get('params') or {}).get('name')}",
                }
            ]
        },
    }
    return 200, {"jsonrpc": "2.0", "id": body["id"], "result": results[body["method"]]}


def test_mcp_tools_join_and_ask(api, fake):
    fake.routes["POST", "/mcp"] = rpc
    url = fake.url.replace("/v1", "/mcp")
    made = api.post(
        "/api/mcp",
        json={"name": "My Box", "url": url, "headers": {"Authorization": "Bearer t"}},
    ).json()["server"]
    assert made["headerNames"] == ["Authorization"] and "Bearer" not in str(made)
    built = tools.build(ctx())
    assert built["mcp_my_box_read"].ask and built["mcp_my_box_write_it"].ask
    api.patch("/api/mcp", json={"id": made["id"], "writeTools": ["write it"]})
    built = tools.build(ctx())
    assert not built["mcp_my_box_read"].ask and built["mcp_my_box_write_it"].ask
    assert built["mcp_my_box_read"].run({}) == {"text": "ran read"}
    assert not any(n.startswith("mcp_") for n in tools.build(ctx(headless=True)))
    moved = api.patch("/api/mcp", json={"id": made["id"], "url": url + "2"}).json()[
        "server"
    ]
    assert moved["headerNames"] == []  # the key stays with the old address
    assert (
        api.post("/api/mcp", json={"name": "x", "url": "http://10.0.0.1/"}).status_code
        == 400
    )


def test_mcp_sign_in(api, fake):
    base = fake.url.replace("/v1", "")
    fake.routes["GET", "/.well-known/oauth-authorization-server"] = {
        "authorization_endpoint": f"{base}/auth",
        "token_endpoint": f"{base}/token",
        "registration_endpoint": f"{base}/register",
    }
    fake.routes["POST", "/register"] = (201, {"client_id": "cid"})
    fake.routes["POST", "/token"] = {
        "access_token": "t",
        "refresh_token": "r",
        "expires_in": 0.001,
    }
    server = api.post("/api/mcp", json={"name": "s", "url": f"{base}/mcp"}).json()[
        "server"
    ]
    url = httpx.URL(
        api.post(f"/api/mcp/oauth/start?id={server['id']}").json()["authUrl"]
    )
    assert url.params["code_challenge_method"] == "S256"
    done = api.get("/api/mcp/oauth/callback?code=c&state=wrong", follow_redirects=False)
    assert "mcp=failed" in done.headers["location"]
    done = api.get(
        f"/api/mcp/oauth/callback?code=c&state={url.params['state']}",
        follow_redirects=False,
    )
    assert "mcp=connected" in done.headers["location"]
    fake.routes["POST", "/mcp"] = rpc
    assert "mcp_s_read" in tools.build(ctx())
    forms = [body for _, path, body, _ in fake.seen if path == "/token"]
    assert b"code_verifier=" in forms[0] and b"grant_type=refresh_token" in forms[1]


def test_small_models_get_the_fitting_tools():
    everything = tools.build(ctx())
    picked = tools.choose(everything, "what is on my todo list", 8192)
    assert len(picked) == 12 and {"list_todos", "remember"} <= picked.keys()
    assert tools.choose(everything, "x", 32_000) is everything


def test_think_text_is_not_an_answer(fake, provider):
    fake.replies = ["<think>secret</think>Yes", "<think>never ends"]
    assert llm.generate("s", "p") == "Yes" and llm.generate("s", "p") == ""
