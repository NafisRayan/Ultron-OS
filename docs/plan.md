# Build plan

Companion files: [security-review.md](security-review.md), [feature-map.md](feature-map.md), [PROGRESS.md](../PROGRESS.md), [HANDOVER.md](../HANDOVER.md), [CHANGES.md](../CHANGES.md).

## Rules that shape the plan

- OpenUltron code is not installed or run until you approve the security review. New code is therefore built so that it can run and be tested without it.
- `OpenUltron` and `Project V` are read-only. `Project V/.env.local` is never opened.
- Nothing is committed or pushed.
- No paid service is ever required.

## Architecture

You asked for a Kotlin Multiplatform app for Android, iOS, web and desktop. One part cannot move to Kotlin: Pilot, the wake word, Voice ID and PC care control Windows itself, and are Python programs that no phone or browser can run. So the work is split:

- **The PC runs the engine** (Python: `ultron` and `jarvis`).
- **Kotlin is the app** on every device. It holds the whole interface and talks to the engine.

```mermaid
flowchart LR
  subgraph K[Kotlin app, one code base]
    D[Desktop]
    W[Web]
    A[Android]
    I[iOS]
  end
  D -->|127.0.0.1| S
  W -->|same address| S
  A -->|Tailscale + key| S
  I -->|Tailscale + key| S
  S[Python server on the PC] --> J[jarvis: chat, tools, data]
  S --> U[ultron: Pilot, voice, agents]
  J -->|bridge.py only| U
  J --> DB[(ultron.db)]
  U --> DB
  J --> P[AI provider<br/>free tier or Ollama]
  A -.->|away from the PC: chat only, own key| P
  I -.-> P
```

### Kotlin app (`app/`)

| Part | Holds |
|---|---|
| `shared/src/commonMain` | All screens, the API client, chat logic, theme |
| `shared/src/{jvm,wasmJs,android,ios}Main` | Microphone, sound, key storage, file saving, start-up |
| `androidApp/` | The Android application. Included in the build only when an Android SDK is installed |
| `iosApp/` | The Xcode project. Needs a Mac |

- Compose Multiplatform draws the same interface everywhere. Web is WebAssembly.
- Messages stay as JSON in the app, so fields it does not know are saved unchanged.
- The React interface written earlier stays at `/classic`. It holds the parts that are not in the Kotlin app (see `feature-map.md`).

### Backend

- **One server process:** Ultron's FastAPI app on `127.0.0.1:8000`.
- **New package `src/jarvis/`,** beside `src/ultron/`. It holds everything rewritten from JARVIS and serves `/api/*`. Ultron only gains the lines that mount it, so upstream updates stay easy to merge.
- **It is separate from `ultron` on purpose.** Importing any `ultron.x` module runs Ultron's start-up code. Only `jarvis/bridge.py` may import `ultron`, and only when Ultron is running. Without it, `jarvis` runs alone as a small server for development and tests.
- **The API keeps the shapes the JARVIS interface already uses.** The streaming chat format is the Vercel AI SDK message stream. It is an open format over plain HTTP; nothing is hosted at Vercel.

### Storage and settings

- **One database:** Ultron's `ultron.db` in its settings folder (`~/.openjarvis`). `memory` and `reminders` are Ultron's own tables, shared by both. New tables start with `jv_`.
- **One settings table** for the new interface (`jv_settings`), in that same file. Ultron's `config.toml` and key file remain the source for Ultron's engine. They are read through the bridge, not copied.
- Dates are stored as Unix time and sent as ISO text.

### Request protection

`jarvis/guard.py` checks every request, including WebSockets and Ultron's older routes: the Host must be this PC or the paired phone, the Origin must be the app itself, and a request that changes something must be JSON or carry the app's own header. This closes findings H3, H4 and H5.

### Approvals

1. The model asks for an action that needs approval. The server stores the exact tool and input in `jv_approvals` and sends the interface an id.
2. You approve or deny on the card.
3. The server runs the stored input, not whatever the browser sends back. An approval works once and expires after 30 minutes.

Tools that always ask: sending mail, creating calendar events and tasks, video and film generation, and every MCP tool that is not marked read-only. Scheduled agents and automations cannot use these tools at all.

## API gaps

| Needed | Status in Ultron |
|---|---|
| Chat stream with tools, approvals, reasoning | Missing in this form |
| History, projects, personas, providers | Missing |
| Todos, notes, events, automations, scheduled agents | Missing |
| Images, videos, films, quizzes, writing | Missing or paid only |
| Backup, usage, storage | Missing |
| Memory, reminders | Tables exist; no screen API |
| Mail, weather, calendar reading | Exist; reached through the bridge |
| Speech | Exists (`/v1/speech/*`, `/v1/ultron/speak`) |

## Data model

| Area | Tables |
|---|---|
| Shared with Ultron | `memory`, `reminders`, `kv` |
| Chat | `jv_messages`, `jv_approvals`, `jv_projects`, `jv_personas`, `jv_providers`, `jv_settings` |
| My Data | `jv_todos`, `jv_notes`, `jv_events`, `jv_documents`, `jv_chunks`, `jv_inbox` |
| Automation | `jv_tasks`, `jv_rules`, `jv_runs` |
| Media | `jv_images`, `jv_videos`, `jv_video_jobs`, `jv_films` |
| Other | `jv_mcp`, `jv_usage` |

## Phases

| Phase | Work | Needs approval to run Ultron? |
|---|---|---|
| 0 | These documents | No |
| 1 | Get Ultron running unchanged, record its tests | **Yes** |
| 2 | JARVIS shell, theme, chat, approvals | No |
| 3 | Voice, wake word, Voice ID, Pilot in the new shell | Code: no. Test: **yes** |
| 4 | Tools grid and shared tools | No |
| 5 | JARVIS-only features | No |
| 6 | My Data, Settings, Ultron's other screens | Ultron screens: **yes** to test |
| 7 | Kotlin app for all four systems | Linking a phone: **yes**. Android needs an SDK, iOS a Mac |
| 8 | Backup importer | No |

**Change to your order:** phases 2, 4, 5, 6 and 8 come before phase 1, because they do not need your approval and you are away.

## Phone

- Linked to the PC: the app reaches the PC over Tailscale with the phone key. A paired phone may use `/v1/ultron/`, `/v1/speech/`, `/api/` and one chat route. Agents, connections and pairing stay on the PC.
- Away from the PC: the app can chat directly with an AI provider, using a key stored encrypted on the phone. Tools need the PC.
- OpenUltron's Tauri phone app (`android/`) stays in the copy but is replaced by the Kotlin app.

## Tests

- **Python:** `pytest` for the `jarvis` package against a temporary database and a fake AI provider. No test uses the network or sends anything.
- **Kotlin app:** shared logic tests, interface tests that open every screen at phone and desktop size against a made-up PC, and the web build in a real browser.
- **Classic interface:** TypeScript check, `vitest`, and a real browser at desktop and phone width against the `jarvis` server running alone.
- **After approval:** Ultron's own test suite, then Pilot on Calculator only, with a warning first.

## Risks

| Risk | Answer |
|---|---|
| Ultron can run commands without asking | Fixes in the security review, before the first run |
| Free search engines block requests | Several engines, Wikipedia, optional Tavily, clear failure message |
| Free AI models handle tools badly | Send fewer tools to small models; every tool also has a screen |
| No free video service known | Off until you choose a provider |
| Upstream updates | New code in its own folders; every changed Ultron file is listed in `CHANGES.md` |
| Only partly tested until approval | Progress file separates tested from untested |

## Questions only you can answer

1. Do you approve the security review, so that Ultron can be installed and run here?
2. The product is called ULTRON OS (decided). The name is in one place, `product.json`.
3. Which AI provider will you use first: Groq, Gemini, OpenRouter, or Ollama on this PC?
4. Which phone do you have, and do you use Tailscale? For Android, do you accept Google's SDK licence so the app can be built here? For iOS, do you have a Mac?
5. Do you want Gmail through an app password (simpler) or Google sign-in (also gives calendar and tasks)?
6. Should the bug bounty scanner stay, switched off, or be removed?
