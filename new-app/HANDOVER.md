# Handover

For whoever continues this work, human or AI. Read `PROGRESS.md` next: it says what is done, tested and open.

## Rules that still apply

- `../OpenUltron` and `../Project V` are read-only. Change files only in `new-app`.
- Never open `Project V/.env.local`. Never connect to its database.
- No commits, pushes or branches unless the owner asks. **Nothing here is in git yet, so an overwritten file is gone.** Look before you create a file.
- **Do not install or run Ultron, or its copy here (`src/ultron`, `/ultron`, Ultron's tests), until the owner approves `docs/security-review.md`.** It can control the mouse and keyboard. `src/jarvis` and `app/` are new code and may be run.
- Tell the owner before Pilot takes the mouse. Test it only on harmless apps such as Calculator.
- Never use real sends, posts, purchases or deletions as tests.
- Installing the Android SDK means accepting Google's licence. Only the owner can do that.

## Where things are

| Path | What |
|---|---|
| `docs/plan.md`, `docs/feature-map.md` | Architecture, open questions, every feature and its state |
| `CHANGES.md` | Differences from OpenUltron, with the modified files that Apache-2.0 asks to mark |
| `product.json` | The product name, ULTRON OS. "JARVIS" in the code and documents means the project the interface came from |
| `app/` | The Kotlin Multiplatform app. `app/README.md` has the commands |
| `src/jarvis/` | Python side of the JARVIS features. Only `bridge.py` may import `ultron` |
| `src/jarvis/web.py`, `pages.py`, `webapp/` | Safe page fetching; serving the web app; the built web app (generated, not kept in git) |
| `src/ultron/` | OpenUltron's engine, modified as listed in `CHANGES.md` |
| `frontend/` | The React interface, now at `/classic`, and Ultron's own window at `/ultron` |

## Running the parts that may be run

From `new-app`, with Python 3.13 and the packages listed in `pyproject.toml` (not `ultron` itself):

```powershell
$env:PYTHONPATH = "src"; $env:OPENJARVIS_HOME = "C:\some\test\folder"; python -m jarvis --port 8765
```

`OPENJARVIS_HOME` keeps test data away from the real settings folder. This server has chat, tools, data and settings, but no Pilot, voice or agents. The desktop app connects to it when `ASSISTANT_URL` is `http://127.0.0.1:8765`.

The Kotlin page has its own load policy, `POLICY` in `src/jarvis/pages.py`. A new outside host must be added there, or the browser blocks it when the full engine serves the page.

Tests: `python -m pytest -c tests/jarvis/pytest.ini tests/jarvis`, `gradlew :shared:jvmTest` in `app`, `npx vitest run --project jarvis` in `frontend`.

## Good to know

- The chat stream is the Vercel AI SDK message format over plain HTTP. `app/shared/.../Transcript.kt` reads it.
- In JARVIS, each time the app opens a new conversation starts, inside one long history. This is by design.
- The server refuses requests that other websites start, and addresses other than this PC or the paired phone. See `src/jarvis/guard.py`.
- The interface copies the current source of `Project V/src/components`. Do not start Project V to compare: it would open its real database. `Words.kt` holds the translated words, `Kit.kt` the building blocks, `TileGrid.kt` the wall of tools.
- Text may only be drawn on the thread of the screen. Drawing tiles on several threads crashed the program.
- `selection.js` (web only) works around a fault in Compose 1.13.0: a text selection past the end of a field stopped the whole page. It was seen once in about eight tries, when text was replaced quickly in a browser tab that drew slowly. What starts it was not found. In such a slow tab, text typed right before a click elsewhere can also get lost.
- Web builds take several minutes, because the WebAssembly file is optimised. Do not run two at once.
- `gradlew --stop` also stops Gradle for other projects on the PC.
- Disk C: had about 7 GB free. Gradle and Kotlin keep their files in `~/.gradle` and `~/.konan`.

## After the security review is approved

1. Install the project in a virtual environment and run Ultron's own tests. These may need changes after the security fixes: `test_approval_routes`, `test_browser_control_isolation`, `test_desktop_open_skydive_ideas`, `test_desktop_text_scroll_drag`, `test_pilot_esc`, `test_proactive_tools`, `test_tool_registration`, `test_data_boundary_audit`.
2. Start the server and check the Voice and Control screens against it. They were written from the source code and never met the real routes.
3. Warn the owner, then try Pilot on Calculator, including Esc twice and moving the mouse.
4. Link a phone through Tailscale.

## The logo

A U that holds a dot, which stands for the voice orb. `scripts/logo/make.py` draws every icon. Two places hold the same shape by hand: `app/shared/src/commonMain/composeResources/drawable/logo.xml` and the Android icon (`icon_front.xml`). `docs/logo-ideas/` keeps the ideas that were compared.

## The pictures in the README

They show the real app with example data and a made-up AI. To make them again, start both demo servers from this folder, each in its own window. They need the same Python packages as the tests, and keep their data in a temporary folder.

```powershell
python scripts/screenshots/demo.py --port 8766
```

```powershell
python scripts/screenshots/demo.py --port 8767 --empty
```

Then make the pictures and shrink them. `README_ONLY` can name a few pictures, separated by commas. The demo server keeps the chats of earlier runs, so restart it first.

```powershell
$env:README_PICTURES = "C:\some\folder"; .\app\gradlew.bat -p app :shared:jvmTest --tests "app.ReadmePictures" --rerun
```

```powershell
python scripts/screenshots/shrink.py "C:\some\folder" docs/screenshots
```

`ReadmePictures.kt` clicks at fixed places, so check the pictures after a layout change. Without `README_PICTURES`, these tests do nothing.
