# Feature map

Every feature found in OpenUltron and JARVIS, and what happens to it. Sources were read, not run.

**Decision:** *Keep* = Ultron's version. *Port* = rewrite JARVIS's version. *Merge* = one implementation using parts of both. *Drop* = not included.
**Effort:** S = under a day, M = days, L = a week or more, for a person.
**State:** *Built* = code written, not tried. *Tested* = automated test or checked on screen with a made-up AI provider. *Blocked* = needs your approval of the security review, a key, an account or a device. *Classic* = in the React interface at `/classic` or Ultron's window at `/ultron`.

Path roots: `U/` = `src/ultron/`, `UF/` = `frontend/src/`, `J/` = `Project V/src/`.

## Chat

| Feature | Sources | Decision | Reason | Effort | Free-tier limits | State |
|---|---|---|---|---|---|---|
| Chat screen and streaming | `J/components/chat`, `J/app/api/chat`; `UF/components/Chat`, `U/server/routes.py` | Port | JARVIS has versions, follow-ups and approval cards; Ultron's chat has none | L | Depends on the AI provider | Tested |
| Conversation history | `J/lib/history.ts`; Ultron keeps it in the browser | Port | Stored on the PC, searchable, exportable | M | None | Tested |
| Projects | `J/app/api/projects` | Port | Not in Ultron | S | None | Tested |
| Personas | `J/app/api/personas`; `U/prompt/personas` (files, no screen) | Port | JARVIS has a screen and per-persona memory | S | None | Tested |
| Provider and model switching | `J/lib/providers.ts`; `U/server/ultron_brain.py:64` | Merge | JARVIS's list and screen; Ultron's configured brain appears as one more provider | M | Groq, Gemini, OpenRouter have free tiers; Ollama is free and local | Tested |
| Attachments (files, photos) | `J/app/api/attachments` | Port | Ultron's chat has none | M | Photos need a vision model | Tested (files); photos built, need a vision model |
| Edit, delete, regenerate, versions | `J/components/chat/useJarvisChat.ts` | Port | Not in Ultron | M | None | Tested |
| Follow-up suggestions | `J/app/api/followups` | Port | Not in Ultron | S | One extra AI call per reply | Tested |
| Reasoning display | `J/components/chat/ThinkingBlock` | Port | Ultron hides reasoning | S | Model must send it | Tested |
| Sources | `J/components/chat` | Port | Shown for web search | S | None | Tested |
| Approval cards | `J/lib/approvals.ts`; `U/server/ultron_brain.py:1380, 1570`; `U/server/approval_routes.py` | Merge | JARVIS's card, with the exact action held on the server and used once. Ultron's spoken "yes" still works in its own screen | M | None | Tested |
| Deep Research | `J/lib/jarvis-agent.ts`; `U/server/research_router.py` | Port, keep Ultron's beside it | Different things: JARVIS searches the web, Ultron searches your connected data | M | Up to 12 AI calls per question | Tested |
| Slash menu, prompts, share card, shortcuts | `J/components/chat/parity` | Port | Not in Ultron | S | None | Share card and shortcuts: tested. Slash menu and prompt library: classic interface only |

## Tools

| Feature | Sources | Decision | Reason | Effort | Free-tier limits | State |
|---|---|---|---|---|---|---|
| Tools grid, WebGL look | `J/components/tools` | Port | Requested | M | Tile photos came from Unsplash; loaded from there again, with drawn pictures when offline | Tested. In Kotlin it is drawn without WebGL, with the same look and motion |
| News | `J/lib/tools/news.ts`; Ultron only in the morning brief | Port | Real RSS tool with your own feeds | S | None | Tested |
| Web search | `J/lib/tools/search.ts`; `U/server/ultron_brain.py:639` | Merge | See "Web search" below | M | Tavily free tier is optional | Tested |
| Page reading | `J/lib/tools/webpage.ts`; `U/tools` | Port | Blocks private addresses | S | None | Tested |
| Image generation | `J/lib/image-gen.ts`; `U/tools/image_tool.py` | Port | Ultron's only supports paid DALL-E. JARVIS draws SVG art with your chat model for free | M | Photo-real images need a provider that offers them | Tested |
| Video generation | `J/lib/video-gen.ts` | Port, off until a model is set | Needs a provider with an OpenAI-style `/videos` API. **I know of no free one** | M | Normally paid; never required | Tested with a made-up provider; blocked: needs a provider with video |
| Film maker (`make_film`) | `J/lib/film.ts` | Port, same condition | Missing from the catalog. JARVIS has no viewer: the link opens raw data, so one must be built | M | As video | Tested with a made-up provider; blocked: needs a provider with video |
| Quizzes | `J/lib/quiz.ts` | Port | Not in Ultron | S | None | Tested |
| Writing scratchpad | `J/app/api/writing` | Port | Missing from the catalog | S | None | Tested |
| Memory | `J/lib/memory.ts`; `U/server/ultron_safety.py:324` | Merge | One table: Ultron's `memory`, plus two columns for source and persona | S | Ultron keeps the newest 200 | Tested |
| Document search | `J/lib/documents.ts`; `U/server/upload_router.py`, `U/connectors` | Port, keep Ultron's beside it | JARVIS links documents to projects; Ultron indexes connected services | M | Keyword search is free; meaning search needs an embeddings model | Tested |
| Skills | `J/lib/skills.ts`; `U/skills` | Merge | JARVIS's list and toggles, reading skill folders | S | GitHub allows 60 requests an hour without a key | Tested |
| Todos, notes | `J/app/api/data` | Port | Not in Ultron | S | None | Tested |
| Reminders | `J/lib/reminders.ts`; `U/server/ultron_safety.py:325` | Merge | One table: Ultron's `reminders`. Ultron already speaks and sends them | S | PC must be on | Tested |
| Scheduled agents | `J/lib/scheduler.ts`; `U/scheduler`, managed agents | Port, keep Ultron's beside it | Simple digests and monitors. Ultron's managed agents stay on the Agents screen | M | PC must be on; each run uses AI calls | Tested |
| Automations (when/then) | `J/lib/automations.ts` | Port | Not in Ultron | M | One AI call per rule per hour | Tested |
| Gmail | `J/lib/google.ts`; `U/server/ultron_brain.py:396`, `U/connectors/gmail.py` | Keep | Ultron's works with a free app password and needs no Google Cloud project | S | None | Built. Blocked: needs your account |
| Calendar | `J/lib/google.ts`; `U/server/assistant_tools.py:453` | Merge | Ultron's reading; creating Google events needs Google sign-in | M | Google Cloud project is free | Built. Blocked: needs your account |
| Google Tasks | `J/lib/google.ts`; `U/connectors/google_tasks.py` (read only) | Merge | Adding tasks is not in Ultron | S | Needs Google sign-in | Built. Blocked: needs your account |
| Weather | both, Open-Meteo | Keep | Same service; Ultron's place matching is better | S | Free without a key | Tested |
| Backup and usage | `J/lib/backup.ts`, `J/app/api/usage` | Port | Ultron exports conversations only | M | None | Tested |
| Calculator, date, device info | both | Port | Trivial | S | None | Tested |
| Run code | `J/lib/tools/run-code.ts`; `U/tools/repl.py` | Drop for now | JARVIS's safe version needs Vercel. Ultron's runs inside the server (see security review) | M | None | Dropped |
| MCP servers | `J/lib/mcp.ts`; `U/mcp` (no screen) | Merge | JARVIS's screen with Ultron's client; every write tool asks first | M | None | Tested |
| Inbox (send to self) | `J/app/api/inbox` | Port | Moves text and files from phone to PC | S | None | Tested |

## My Data and Settings

| Feature | Sources | Decision | Reason | Effort | State |
|---|---|---|---|---|---|
| My Data screens | `J/components/data` | Port | Requested | M | Tested |
| Settings screens | `J/components/settings` | Port | Requested; adds Ultron's own settings | M | Tested |
| Setup guide | `J/app/api/setup`; `UF/components/SetupScreen.tsx` | Port | Ultron's stays for the desktop program only | S | Tested |
| Backup import | `J/lib/backup.ts` | Port | Merges, never deletes what you have | M | Tested |
| Languages | `J/lib/i18n` | Port | Interface text | S | Reply language: tested. Interface: the most used words in 7 languages, the rest in English |
| Push notifications | `J/lib/push.ts` | Drop | Web push cannot work on `localhost`. Ultron's PC notices, Telegram and phone notifications cover it | – | Dropped |
| Passphrase login, passkeys, device pairing | `J/app/api/auth`, `devices`, `pair` | Drop | For a hosted site. Ultron's phone link replaces it | – | Dropped |
| Webhooks | `J/app/api/hooks` | Drop for now | Needs an address reachable from the internet | S | Built as a local address (changed from Drop) |

## Ultron features

All kept. "Now" is where the feature's interface is today.

| Feature | Sources | Now | New place | Effort | State |
|---|---|---|---|---|---|
| Voice screen, orb and humanoid looks | `UF/pages/UltronPage.tsx`, `UF/components/Sentinel` | `/ultron` | Ultron view | M | Built: voice and orb in Kotlin; humanoid in the classic window. Blocked: approval |
| Talking brain | `U/server/ultron_brain.py` | `/ultron` | Ultron view | S | Built. Blocked: approval |
| Pilot | `U/server/pilot_mode.py` | `/ultron` | Ultron view | M | Built (switch, voice). Blocked: approval |
| PC and browser control | `U/server/desktop_control.py`, `pc_control.py`, `browser_control.py` | By voice | Ultron view | M | Kept. Blocked: approval |
| Wake word, Voice ID, barge-in | `U/ultron_desktop.py`, `voice_id.py` | HUD settings | Ultron view | S | Built: Voice ID in Control, Safety; wake word in the PC program. Blocked: approval |
| Vision mode, "what's on my screen" | `U/server/vision_mode.py`, `assistant_tools.py:509` | `/ultron` | Ultron view | S | Built: pictures and "what's on my screen" in Voice; live camera in the classic window. Blocked: approval |
| Instant commands, PC care | `U/server/ultron_brain.py:1744`, `pc_control.py` | By voice | Ultron view | S | Kept. Blocked: approval |
| Morning brief | `U/server/assistant_tools.py` | By voice | Ultron view | S | Kept. Blocked: approval |
| Telegram and other channels | `U/channels` | Data sources | Connections | S | Built: Control, Connections. Blocked: approval |
| Phone link | `U/phone_link.py` | HUD settings | Ultron view | M | Built: Control, Phone. Blocked: approval |
| Managed agents | `UF/pages/AgentsPage.tsx` | `/agents` | Agents | M | Built: Control, Agents (create, run, pause, talk). Editing tools and schedules: classic. Blocked: approval |
| Data sources | `UF/pages/DataSourcesPage.tsx` | `/data-sources` | Connections | M | Built: Control, Connections. Blocked: approval |
| Dashboard, traces, energy | `UF/pages/DashboardPage.tsx` | `/dashboard` | System | S | Built: Control, Dashboard. Blocked: approval |
| Logs | `UF/pages/LogsPage.tsx` | `/logs` | System | S | Built: Settings, System; full log in the classic window. Blocked: approval |
| Ultron settings | `UF/pages/SettingsPage.tsx` | `/settings` | System | M | Classic window. Blocked: approval |
| Approval bell | `UF/components/ApprovalBell` | Header | Shell | S | Built: Control, Agents. Blocked: approval |
| Offline use | `U/engine`, Ollama | Automatic | Provider list | S | Built: Ollama as a provider. Blocked: approval |
| Self test, activity log | `U/server/ultron_brain.py:2892, 2966` | HUD panels | Ultron view | S | Built: Control. Blocked: approval |
| Bug bounty scanner | `U/server/bugbounty.py` | HUD panel | Kept, off by default | S | Built: Control, Safety. Off by default |
| Desktop program | `frontend/src-tauri` | – | Same | M | Replaced by the Kotlin desktop app. The wake-word program stays in Python |
| Android app | `android/` | – | Same, new interface | L | Replaced by the Kotlin app. Blocked: Android SDK licence |
| Command line, SDK, evals | `U/cli`, `U/evals` | – | Unchanged | – | Kept. Blocked: approval |

## Removed

| What | Where | Reason |
|---|---|---|
| Donation window, supporter key, credits links | `UF/components/SupportBill.tsx`, `UF/lib/license.ts`, `early.ts`, `supportStats.ts`, `UltronPage.tsx` | You asked |
| PostHog package and code, sharing opt-in, leaderboard | `UF/lib/analytics.ts`, `OptInModal.tsx` | You asked. They were already inactive |
| Updater that installs the author's builds | `UF/components/UpdateChecker`, `U/cli/self_update_cmd.py` | Would replace this app with upstream code |
| Code Studio, Agent Browser | `J/components/code`, `browser` | You asked |
| Vercel, Neon, Next.js server code | `J/app/api/cron`, `J/db` | You asked |

## Does not work today

- Ultron `/v1/sessions*`: imports a file that does not exist (`ultron.sessions.store`).
- Ultron `POST` and `DELETE /v1/skills`: answer "not implemented".
- JARVIS catalog tile "Automations": no chat tool can create one.
- JARVIS undo of a deleted, finished todo: comes back unfinished (`TodosSection.tsx:19-24`).
- JARVIS prompt says it never sends mail, although `send_email` exists.

## Web search

I tested free sources from this PC on 2026-12-30 with three queries each. This is a small sample and results change with time and network.

| Source | Good answers | Note |
|---|---|---|
| Mojeek | 3 of 3 | Not in Ultron's list |
| Yandex, Google, Bing, Brave, auto | 2 of 3 each | Brave is not in Ultron's list |
| DuckDuckGo, Yahoo | 1 of 3 each | DuckDuckGo is JARVIS's first choice |
| Startpage | 0 of 3 | |
| Wikipedia | 3 of 3 | Refuses requests without a descriptive client name |

Order used: Tavily if you add a key, then several free engines through the `ddgs` package, then Wikipedia. If all fail, the app says that search is unavailable and does not let the model guess.
