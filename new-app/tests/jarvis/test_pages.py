"""Which page answers: the Kotlin web app, or the earlier interface."""

import pytest
from fastapi.testclient import TestClient

from jarvis import pages
from jarvis.app import create_app


@pytest.fixture
def site(tmp_path, monkeypatch):
    classic, new = tmp_path / "classic", tmp_path / "web"
    classic.mkdir()
    (classic / "index.html").write_text("classic")
    (classic / "old.js").write_text("old")
    monkeypatch.setattr(pages, "WEB", new)
    client = TestClient(create_app(classic, clock=False), base_url="http://127.0.0.1")
    return client, new


def test_classic_answers_until_the_app_is_built(site):
    client, _ = site
    assert client.get("/").text == "classic"
    assert client.get("/classic").text == "classic"


def test_the_kotlin_app_answers_once_built(site):
    client, new = site
    (new / "res").mkdir(parents=True)
    (new / "index.html").write_text("kotlin")
    (new / "app.js").write_text("1")
    (new / "a1.wasm").write_bytes(b"\0asm")
    assert client.get("/").text == "kotlin"
    assert client.get("/classic").text == "classic"
    assert client.get("/old.js").text == "old"
    assert client.get("/app.js").headers["content-type"].startswith("text/javascript")
    wasm = client.get("/a1.wasm")
    assert wasm.headers["content-type"] == "application/wasm"
    assert "immutable" in wasm.headers["cache-control"]
    assert client.get("/").headers["cache-control"] == "no-cache"


def test_files_outside_the_folder_stay_closed(site):
    client, new = site
    new.mkdir()
    (new.parent / "secret.txt").write_text("secret")
    assert "secret" not in client.get("/%2e%2e/secret.txt").text
    assert pages.page("../secret.txt", new) is None


def test_without_ultron_its_addresses_say_so(site):
    client, _ = site
    assert client.get("/v1/ultron/events").status_code == 404


def test_only_the_new_page_may_load_photos_and_letters(site):
    client, new = site
    new.mkdir()
    (new / "index.html").write_text("kotlin")
    policy = client.get("/").headers["content-security-policy"]
    assert "connect-src 'self' https://images.unsplash.com https://fonts.gstatic.com;" in policy
    assert "default-src 'self'" in policy
    # The classic interface gets no policy here, so Ultron's stricter one applies to it.
    assert "content-security-policy" not in client.get("/classic").headers
