import json

import pytest

from jarvis import backup, db, providers, settings, store


def test_keys_are_never_sent_back(api, fake):
    api.put(
        "/api/settings", json={"searchApiKey": "tvly-secret", "sttApiKey": "gsk-secret"}
    )
    made = api.post(
        "/api/providers",
        json={
            "name": "A",
            "kind": "other",
            "baseUrl": fake.url + "/",
            "apiKey": "sk-secret",
            "model": "m",
        },
    )
    assert made.status_code == 201
    places = [
        "settings",
        "providers",
        "backup",
        "diagnostics",
        "setup",
        "bootstrap",
        "history/export",
    ]
    for place in places:
        r = api.get(f"/api/{place}")
        assert r.status_code == 200 and "secret" not in r.text, place
    assert api.get("/api/settings").json()["searchApiKeySet"] is True
    p = api.get("/api/providers").json()["providers"][0]
    assert p["apiKeySet"] and p["active"] and p["baseUrl"] == fake.url


def test_a_blank_key_keeps_the_old_one_but_not_for_a_new_address(api, fake, provider):
    api.patch(
        "/api/providers", json={"id": provider["id"], "name": "New", "apiKey": ""}
    )
    assert providers.find(provider["id"])["apiKey"] == "k"
    fake.routes["GET", "/v1/models"] = {"data": [{"id": "models/gemini"}]}
    assert api.post("/api/models", json={"providerId": provider["id"]}).json() == {
        "models": ["gemini"]
    }
    r = api.post(
        "/api/models",
        json={"providerId": provider["id"], "baseUrl": "https://evil.example/v1"},
    )
    assert r.status_code == 400  # the key is not sent there
    api.patch(
        "/api/providers",
        json={"id": provider["id"], "baseUrl": "https://evil.example/v1"},
    )
    assert providers.find(provider["id"])["apiKey"] == ""


def test_choosing_and_deleting_providers(api):
    a, b = (
        api.post("/api/providers", json={"name": n, "kind": "groq"}).json()["provider"]
        for n in "ab"
    )
    assert a["active"] and not b["active"]
    assert (
        api.put("/api/providers", json={"activeId": b["id"]}).json()["provider"]["name"]
        == "b"
    )
    api.request("DELETE", "/api/providers", json={"id": b["id"]})
    assert api.get("/api/providers").json()["activeId"] == a["id"]
    assert api.put("/api/providers", json={"activeId": 99}).status_code == 404
    assert api.post("/api/providers", json={"kind": "groq"}).status_code == 400


def test_settings_are_checked(api):
    for bad in (
        {"searchProvider": "bing"},
        {"rssFeeds": ["file:///c:/x"]},
        {"setupDone": "yes"},
    ):
        r = api.put("/api/settings", json=bad)
        assert r.status_code == 400 and r.json()["issues"]
    assert api.put("/api/settings", json={"unknown": 1}).status_code == 200


def test_my_data_round_trip(api):
    todo = api.post("/api/data/todos", json={"text": "milk"})
    assert todo.status_code == 201
    todo = todo.json()["todo"]
    done = api.patch("/api/data/todos", json={"id": todo["id"], "done": True}).json()[
        "todo"
    ]
    assert done["done"] and done["completedAt"]
    note = api.post("/api/data/notes", json={"title": "t", "body": "b"}).json()["note"]
    assert (
        api.patch("/api/data/notes", json={"id": note["id"], "body": ""}).json()[
            "note"
        ]["body"]
        == ""
    )
    event = api.post(
        "/api/data/events", json={"title": "e", "startAt": "2099-01-01T10:00:00Z"}
    ).json()["event"]
    assert event["startAt"] == "2099-01-01T10:00:00.000Z"
    assert api.get("/api/bootstrap").json()["nextEvent"]["title"] == "e"
    rem = api.post(
        "/api/data/reminders", json={"text": "r", "dueAt": "2099-01-01T10:00:00Z"}
    ).json()["reminder"]
    assert rem["fired"] is False
    for kind, row in (
        ("todos", todo),
        ("notes", note),
        ("events", event),
        ("reminders", rem),
    ):
        assert api.delete(f"/api/data/{kind}?id={row['id']}").json() == {
            "deleted": row["id"]
        }
        assert api.delete(f"/api/data/{kind}?id={row['id']}").status_code == 404
        assert api.get(f"/api/data/{kind}").json() == {kind: []}
    assert api.post("/api/data/todos", json={"text": " "}).status_code == 400
    assert api.delete("/api/data/jv_settings?id=1").status_code == 404


def test_errors_have_one_shape(api):
    assert api.get("/api/nothing").json() == {"error": "not found"}
    assert api.get("/api/images/abc").status_code == 400
    r = api.post(
        "/api/data/todos", content=b"{bad", headers={"content-type": "application/json"}
    )
    assert r.status_code == 400 and "error" in r.json()


def test_memory_is_shared_with_ultron(api):
    db.run("CREATE TABLE IF NOT EXISTS x (a)")
    db.run("INSERT INTO memory (fact, ts) VALUES ('from the voice', 1)")
    assert (
        api.get("/api/data/memories").json()["memories"][0]["content"]
        == "from the voice"
    )
    api.post("/api/data/memories", json={"content": "from chat"})
    api.post("/api/data/memories", json={"content": "from chat"})
    assert len(db.rows("SELECT * FROM memory")) == 2


def test_documents(api, provider, fake):
    r = api.post(
        "/api/documents",
        files={"file": ("a.md", b"The llama eats grass. " * 100, "text/markdown")},
    )
    assert r.status_code == 201 and r.json()["chunks"] > 1
    doc = api.get("/api/documents").json()["documents"][0]
    from jarvis import documents

    assert documents.search("what does a LLAMA eat")[0]["documentName"] == "a.md"
    project = store.save_thing("project", {"name": "P"})
    api.patch(f"/api/documents/{doc['id']}", json={"projectId": project["id"]})
    assert documents.search("llama") == []
    assert documents.search("llama", project_id=project["id"])
    api.delete(f"/api/projects?id={project['id']}")
    assert documents.search("llama")  # it moved to every chat
    api.delete(f"/api/documents?id={doc['id']}")
    assert db.rows("SELECT * FROM jv_chunks") == []
    bad = api.post(
        "/api/documents", files={"file": ("a.exe", b"MZ", "application/x-msdownload")}
    )
    assert bad.status_code == 400
    big = api.post(
        "/api/documents", files={"file": ("a.txt", b"a" * 400_001, "text/plain")}
    )
    assert big.status_code == 413


def test_document_search_by_meaning(api, provider, fake):
    from jarvis import documents

    def vectors(body, _):
        return {
            "data": [
                {"index": i, "embedding": [1, 0] if "cat" in t else [0, 1]}
                for i, t in enumerate(body["input"])
            ]
        }

    fake.routes["POST", "/v1/embeddings"] = vectors
    providers.change(provider["id"], {"embeddingsModel": "e"})
    documents.add("pets", "text/plain", "my cat")
    documents.add("cars", "text/plain", "my car")
    assert [d["documentName"] for d in documents.search("cat food")] == ["pets"]


def test_attachment_is_cut_to_fit(api, provider):
    providers.change(provider["id"], {"contextWindow": 4096})
    r = api.post(
        "/api/attachments",
        files={"file": ("a.txt", b"x" * 9000, "text/plain")},
        data={"save": "1"},
    ).json()
    assert (
        r["truncated"] and r["block"].startswith("[Attached: a.txt]\n") and r["savedId"]
    )


def test_inbox(api):
    api.post("/api/inbox", json={"text": "https://a.example"})
    svg = api.post(
        "/api/inbox", files={"file": ("x.html", b"<script>", "text/html")}
    ).json()["item"]
    kinds = [i["kind"] for i in api.get("/api/inbox").json()["items"]]
    assert kinds == ["file", "url"]
    r = api.get(f"/api/inbox/{svg['id']}")
    assert r.headers["content-type"] == "application/octet-stream"
    assert (
        "attachment" in r.headers["content-disposition"]
        and "sandbox" in r.headers["content-security-policy"]
    )
    db.run("UPDATE jv_inbox SET created=created-90000")
    assert api.get("/api/inbox").json()["items"] == []


def test_images(api):
    img = api.post(
        "/api/images", json={"prompt": "<b>hill</b>", "style": "sketch"}
    ).json()["image"]
    r = api.get(img["url"])
    assert r.headers["content-type"] == "image/svg+xml" and "<b>" not in r.text
    assert (
        "attachment"
        in api.get(img["url"] + "?download=1").headers["content-disposition"]
    )
    assert (
        api.get("/api/images").json()["images"][0]["prompt"].startswith("<b>hill</b>, ")
    )
    assert api.post("/api/images", json={"prompt": "gore"}).status_code == 400
    assert api.delete(f"/api/images?id={img['id']}").json() == {"ok": True}


def test_usage_storage_and_diagnostics(api, provider, fake):
    fake.replies = ["Better text"]
    assert api.post(
        "/api/writing", json={"text": "bad text", "mode": "improve"}
    ).json() == {"result": "Better text"}
    use = api.get("/api/usage").json()
    assert use["totals"]["requests"] == 1 and use["byRoute"][0]["route"] == "writing"
    db.insert("jv_chunks", document_id=99, content="lost")
    assert api.get("/api/storage").json()["orphans"]["chunks"] == 1
    assert api.delete("/api/storage").json()["deleted"]["chunks"] == 1
    fake.routes["GET", "/v1/models"] = {"data": []}
    d = api.get("/api/diagnostics").json()
    assert d["provider"]["health"]["ok"] and d["runtime"]["dbBytes"] > 0


def test_setup_checklist(api, provider):
    assert api.get("/api/setup").json()["showWizard"] is False
    out = api.post("/api/setup", json={"picks": ["voice", "code"], "done": True}).json()
    assert out["featurePicks"] == ["voice"] and out["setupDone"]


def test_writing_guide_followups_greeting(api, provider, fake):
    assert (
        api.post(
            "/api/writing", json={"text": "x", "mode": "translate:x; ignore"}
        ).status_code
        == 400
    )
    fake.replies = [
        'Here is the translated text:\n"Hola"',
        "1. One?\n- Two?\nThree?\nFour?",
        "Press it.",
    ]
    assert (
        api.post(
            "/api/writing", json={"text": "Hi", "mode": "translate:Spanish"}
        ).json()["result"]
        == "Hola"
    )
    assert api.post("/api/followups", json={"reply": "x"}).json()["suggestions"] == [
        "One?",
        "Two?",
        "Three?",
    ]
    assert api.post("/api/guide", json={"question": "how"}).json() == {
        "answer": "Press it."
    }
    fake.replies = [(500, "down")]
    assert api.post("/api/followups", json={"reply": "x"}).json() == {"suggestions": []}
    text = api.get("/api/greeting?local=2026-01-01T23:30:00").json()["text"]
    assert "Working late" in text


def test_voice_without_the_engine_says_so(api):
    assert api.post("/api/tts", json={"text": "hi"}).status_code == 503
    assert (
        api.post(
            "/api/stt", files={"audio": ("a.webm", b"x", "audio/webm")}
        ).status_code
        == 503
    )


# --- backup --------------------------------------------------------------------------------

JARVIS = {
    "version": 1,
    "exportedAt": "2026-01-01T00:00:00.000Z",
    "todos": [{"text": "milk", "done": True}],
    "notes": [{"title": "n", "body": "b"}],
    "memories": [{"content": "likes tea", "source": "user"}],
    "events": [{"title": "e", "startAt": "2026-01-01T10:00", "notes": ""}],
    "reminders": [
        {"text": "old", "dueAt": "2020-01-01T00:00:00Z"},
        {"text": "new", "dueAt": "2099-01-01T00:00:00Z"},
    ],
    "images": [
        {
            "prompt": "p",
            "mode": "programmatic",
            "mime": "image/svg+xml",
            "data": "PHN2Zy8+",
        }
    ],
    "providers": [
        {
            "name": "Groq",
            "kind": "groq",
            "baseUrl": "https://api.groq.com/openai/v1",
            "model": "m",
            "active": True,
            "contextWindow": 131072,
        }
    ],
    "personas": [
        {
            "name": "Butler",
            "avatar": "",
            "systemPrompt": "s",
            "ttsVoice": "",
            "memoryScope": "own",
        }
    ],
    "projects": [{"name": "Home", "systemPrompt": "", "personaName": "Butler"}],
    "settings": {
        "baseUrl": "",
        "model": "",
        "ttsVoice": "bm_daniel",
        "location": "Dhaka",
        "rssFeeds": [],
        "imageMode": "model",
    },
}


def test_importing_a_jarvis_file_adds_and_never_deletes(api):
    store.add_todo("mine")
    first = api.post("/api/backup", json=JARVIS).json()["restored"]
    assert first == {k: 1 for k in backup.CHECKS}
    assert {t["text"] for t in store.todos()} == {"mine", "milk"}
    assert store.things("project")[0]["personaId"] == store.things("persona")[0]["id"]
    assert (
        providers.active()["name"] == "Groq" and settings.get()["location"] == "Dhaka"
    )
    again = api.post("/api/backup", json=JARVIS).json()["restored"]
    assert set(again.values()) == {0}


def test_export_comes_back_the_same(api, tmp_path, monkeypatch):
    api.post("/api/backup", json=JARVIS)
    out = api.get("/api/backup")
    assert "attachment" in out.headers["content-disposition"]
    monkeypatch.setenv("OPENJARVIS_HOME", str(tmp_path / "other"))
    assert api.post("/api/backup", content=out.content).json()["restored"] == {
        k: 1 for k in backup.CHECKS
    }


@pytest.mark.parametrize(
    "bad",
    [
        {},
        {"version": 2, "todos": []},
        {"todos": {}},
        {"todos": [{"text": "ok"}], "notes": [{"title": 1}]},
        {
            "images": [
                {"prompt": "p", "mode": "model", "mime": "text/html", "data": "AA=="}
            ]
        },
    ],
)
def test_a_wrong_file_changes_nothing(api, bad):
    assert api.post("/api/backup", content=json.dumps(bad)).status_code == 400
    assert store.todos() == []
