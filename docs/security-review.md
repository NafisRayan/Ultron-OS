# Security review of the OpenUltron base

Reviewed: OpenUltron at commit `881ddba`. Date: 2026-12-30.

**Status: waiting for your approval.** Until you approve this review, nothing from OpenUltron (or copied from it) has been or will be installed or run.

**Method.** Static reading only. No exploit was tested and no behaviour was observed at runtime. The most serious findings (marked ✔) were read twice: once in the review and once again to confirm the lines. Findings without a mark were read once. "Inferred" means the conclusion follows from the code but was not demonstrated.

Paths are relative to the OpenUltron root. `S/` is `src/ultron/server/`.

## Verdict

I found no malware, hidden data collection, obfuscated code or secret remote control in the files reviewed. The main assistant's approval flow is real and well built.

It is not safe to use as it stands. Two problems matter most:

1. The older API that sits beside the assistant is open to other websites and local programs, and one part of it approves every tool automatically.
2. The approval rules for mouse, keyboard and browser control are English word lists with several ways around them.

**Recommendation:** approve running the copy in `new-app` only with the fixes in the last section applied, and keep Pilot and desktop control off until you have tested them on Calculator with me.

## High findings

| # | Finding | Where | Fix |
|---|---|---|---|
| H1 ✔ | **Managed agents approve every tool themselves.** The confirmation callback always returns yes, so `shell_exec` runs without asking. | `S/agent_manager_routes.py:1034, 1323, 1894, 1977`; also `src/ultron/cli/ask.py:445, 483` | Refuse by default |
| H2 ✔ | **Script injection in the OAuth callback page.** The `error` text from the URL is put into HTML unescaped, and the content policy allows inline scripts. | `S/connectors_router.py:813-825`; `S/middleware.py:55-58` | Escape the text |
| H3 ✔ | **No API key by default.** Authentication is only added when a key exists. | `S/app.py:513-520` | Check the origin of every request |
| H4 | **Websites can trigger actions** on routes outside `/v1/ultron/`. These read a JSON body without checking its type, so a normal cross-site form post is accepted. Examples: send a channel message (✔ `S/routes.py:1488`), change cloud keys (✔ `S/routes.py:1287`), set tool credentials (`S/agent_manager_routes.py:2392`), disconnect a connector and delete its data (`S/connectors_router.py:645`). | See left | Check the origin of every request |
| H5 ✔ | **WebSockets do not check where the connection comes from.** One of them streams agent tool arguments and results. | `S/api_routes.py:767`; `S/ws_bridge.py:66` | Origin allowlist |
| H6 ✔ | **Commands can run without approval through the keyboard.** `win+r` is not on the risky-key list, and `open_app` opens cmd, PowerShell and Terminal freely. | `S/desktop_control.py:192-205`; `S/pc_control.py:195-198` | Block terminals and the Run box |
| H7 ✔ | **Send can be reached by keyboard.** Pressing Enter is only checked in text boxes, so Tab to the Send button and Enter passes. Space is not in the submit-key list. | `S/desktop_control.py:209, 1157-1187` | Check the focused control |
| H8 ✔ | **Browser control can submit forms without asking.** `browser_type` with `press_enter`, and `browser_key`, have no approval step. | `S/browser_control.py:464-487` | Ask before Enter |
| H9 ✔ | **Approval depends on English words.** "Reply", "share", "comment", "confirm" and other languages are missing from the desktop click list. | `S/desktop_control.py:185-190` | One shared, wider list; ask when unsure |
| H10 ✔ | **The voice screen sends audio to a cloud service by default**, although the README says speech stays on the PC. The default is the browser's recogniser. | `frontend/src/pages/UltronPage.tsx:107` | Default to local Whisper |
| H11 ✔ | **The desktop shell can download and run upstream code** when it finds no local copy. | `frontend/src-tauri/src/lib.rs:1347-1353`, `uv sync` at 1557 | Remove |

**How H1, H2 and H3 combine (inferred, not tested).** A malicious web page opens the callback URL. The injected script runs as the local app, creates an agent with `shell_exec`, and sends it a message. The agent approves itself. Result: commands on your PC, if the model makes the tool call.

## What it can do on your PC

- **Mouse and keyboard:** `S/desktop_control.py:316-462`. The Pilot loop is `S/pilot_mode.py:582-787`. The off switch is the environment variable `ULTRON_DISABLE_DESKTOP_CONTROL` (`S/ultron_brain.py:735-738`).
- **Shell and code:** `tools/shell_exec.py:182` uses `shell=True` ✔. `tools/repl.py:336` runs code inside the server process with only word blocking. By default `ultron serve` enables only think, calculator and web search (`cli/serve.py:32`), but the generated minimal config enables shell, file reading and the code interpreter (`core/config.py:2217`).
- **Files:** no folder limit by default (`core/config.py:1458`). `security/file_policy.py` blocks known secret files. `file_write` can write anywhere else, including startup folders.
- **App-use tracking:** the foreground app is recorded every 5 seconds, stored locally, with no off switch (`S/app_tracker.py`, `S/app.py:491`).
- **Bug bounty scanner:** on unless `ULTRON_DISABLE_BUGBOUNTY` is set (`S/ultron_brain.py:741`).

## What leaves your PC

| Data | Goes to | Notes |
|---|---|---|
| Chat text and tool results | The AI provider you choose | Known secret patterns are removed first |
| Window titles and control names during Pilot | Cloud model | `S/pilot_mode.py:675-684` |
| A screenshot of the window, when Pilot cannot find a control | Cloud vision model, unredacted | `S/desktop_control.py:908-953`; refuses if a password box is visible |
| Webcam frames in vision mode | Cloud vision first | `S/vision_mode.py:23-46` |
| "What's on my screen" | Local Ollama only | Unless `OLLAMA_HOST` points elsewhere |
| Your voice | Microsoft or Google through the browser recogniser | See H10 |
| Text to be spoken | Microsoft Edge TTS, unless "Private voice" is on | `src/ultron/ultron_voice.py:92-124` |
| Search queries | Search engines | |
| Your AI keys | Your paired phone | See "Phone" |

**Telemetry: off.** `is_analytics_enabled` always returns false (`analytics/identity.py:47`), the frontend functions do nothing, and the leaderboard upload is a stub ✔ (`frontend/src/lib/api.ts:1044`). The opt-in window still describes PostHog and Supabase sharing that no longer exists. `cli/_version_check.py:18` still asks PyPI about the upstream package.

## Network and authentication

- The server listens on `127.0.0.1:8000` (`core/config.py:1165`), and refuses a wider address without a key (`S/auth_middleware.py:119`). The optional `server` profile and the Docker files use `0.0.0.0`; do not use them.
- `/v1/ultron/*` checks Origin, Host and content type (`S/ultron_brain.py:2661`). It accepts requests with no Origin, so any program running as you can call it.
- `phone_link.guard_middleware` ✔ (`phone_link.py:228`) refuses requests addressed to other hosts unless they carry the phone key. This also stops DNS rebinding.
- The Vite development proxy adds your OmniRoute key to any request that reaches it (`frontend/vite.config.ts`). It must stay on localhost.
- The Google OAuth flow has no `state` value (`S/connectors_router.py:743, 790`), so someone could link their account to your app.

## Approvals

**Main assistant: good.** An action is held as a draft for 120 seconds, dropped by any other message, and only run after a clear yes from you (`S/ultron_brain.py:1380, 1570`). The model cannot approve itself.

**Proactive agents: weak, and off by default.** The model can call `record_decision` and `execute_pending_actions` itself (`tools/proactive_tools.py:251, 341`). `update_status` ✔ changes a row without checking whether it expired or was already denied (`tools/approval_store.py:265`).

**Other tools.** Only three tools ask for confirmation at all: `shell_exec`, one git tool and one agent tool. `file_write`, `http_request`, `channel_send` and all MCP tools do not. `http_request` ✔ also fills in environment variables in headers the model writes (`tools/http_request.py:112-115`), so a tricked model could send your API key to any site.

## Pilot safety claims checked

| README claim | What the code does |
|---|---|
| Asks before send, post, buy, delete | Partly. See H6 to H9 |
| Esc twice stops it | Only in Pilot. Outside Pilot the stop check always says "keep going" ✔ (`S/desktop_control.py:311-313`) |
| Moving the mouse stops it | Partly ✔. It is checked only between actions of one reply (`S/pilot_mode.py:695-698`) |
| Never types passwords | Mostly. Password boxes are refused, but single-key presses are not checked |
| Never types PINs or card numbers | Not enforced on the PC. Android does enforce it |

Android Pilot is stricter than the PC version: it blocks bank and password apps, refuses card numbers and asks about unlabelled buttons.

## Voice

- The desktop app writes the first 80 characters of every loud phrase to a log before it checks for the wake word or your voice ✔ (`src/ultron/ultron_desktop.py:772`). That includes other people in the room.
- The microphone stays open when listening is "off"; the audio is thrown away (`ultron_desktop.py:822-825`).
- Voice ID lets commands through on short clips and errors, except for a pending yes (`voice_id.py:163-172`). It will probably not detect a recording (inferred).

## Phone

- **Pairing:** one random key, compared safely, over your private Tailscale network. Only the PC can pair or unpair.
- **One key for all phones, with no expiry.** It opens every `/v1/ultron/*` route, Pilot included.
- **Linking copies your free AI keys to the phone** (`S/ultron_brain.py:3462`). Paid keys are copied only if you agree. Mail and calendar secrets are not sent. Unpairing does not remove copied keys, so replace them if you lose the phone.
- **Storage:** the Android keystore, but it falls back to plain storage without telling you (`frontend/src/lib/vault.ts`).
- **Notification replies** on the phone are sent with no native confirmation; only the interface asks (`NoticePlugin.kt:72-85`).
- App updates come from the upstream author's GitHub page.

## Secrets on disk

API keys are plain text in `~/.openjarvis`, and loaded into the environment that child programs inherit. The owner lock can be turned off without the owner key ✔ (`S/ultron_brain.py:3413`).

## Installers

Do not use `deploy/windows/install.ps1` or `scripts/install/install.sh`: they download and run scripts from the internet. `Start Ultron.cmd` is harmless. `desktop/` contains a 77 MB macOS Ollama program of unknown origin; it is not needed.

## Where SECURITY-ASSESSMENT.md is wrong

| Claim | Code |
|---|---|
| Cross-site protection on each route | Only on `/v1/ultron/*` |
| No `shell=True` | `tools/shell_exec.py:182` |
| No tool fetches arbitrary URLs | `tools/http_request.py` |
| Model output never reaches a shell | `shell_exec`, `repl` |
| Side effects always need approval | Not for managed agents |
| Update server removed | The PyPI check remains |

## Fixes planned in `new-app`

The state of each fix is in [`PROGRESS.md`](../PROGRESS.md).

| Priority | Fix | Covers |
|---|---|---|
| Before first run | Global check of Origin, Host and content type on every route and WebSocket | H3, H4, H5 |
| Before first run | Escape the OAuth error page | H2 |
| Before first run | Managed agents refuse tools that need confirmation | H1 |
| Before first run | Stop filling environment variables into `http_request` headers; remove `env_passthrough` | Key theft |
| Before first run | Bug bounty tools off by default; stop logging room speech; local speech recognition by default | H10, privacy |
| Before Pilot | Block terminals and Run; check the focused control before Enter or Space; wider approval list; ask when unsure | H6 to H9 |
| Before Pilot | Emergency stop outside Pilot; watch the mouse all the time; refuse card-like numbers | Stop, card claims |
| Before the desktop build | Remove the clone-and-run and updater code | H11 |
| Later | Per-phone keys with expiry; keys in Windows Credential Manager | Phone, secrets |

## Not reviewed

- Dependencies' known vulnerabilities, git history and committed binaries.
- Fully: the Rust crate, `evals`, `sandbox/`, `daemon/`, `a2a/`, `bugbounty.py`, `self_dev.py`, most connectors, channels other than Telegram.
- Only partly: `UltronPage.tsx`, `lib.rs`, `PilotService.kt`, `VoicePlugin.kt`, installer scripts.
