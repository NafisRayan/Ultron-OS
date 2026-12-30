# Changes compared with OpenUltron

This project is based on OpenUltron (Apache-2.0). `LICENSE` and `NOTICE` are kept. `CHANGELOG.md` is OpenUltron's own history and is not edited. Each modified Python file carries the line `# Modified for new-app (see CHANGES.md).`

## Added

| Where | What |
|---|---|
| `app/` | The Kotlin Multiplatform app: Android, iOS, web and desktop from one shared interface |
| `src/jarvis/`, `tests/jarvis/` | JARVIS's features rewritten in Python: chat, tools, data, settings, scheduler, backup |
| `frontend/src/jarvis/` | JARVIS's interface ported to React. Written before the Kotlin decision, now the "classic" interface at `/classic` |
| `README.md` (the original is now `docs/openultron-README.md`), `docs/`, `PROGRESS.md`, `HANDOVER.md`, `product.json` | Documents, and the one place for the product name |

## Removed

- **Donation and promotion:** support and bill screens, supporter key, licence and early-access code, Instagram link, daily tip pop-up, leaderboard, `public/support/*`.
- **Telemetry:** PostHog and the analytics screens and code in the interface, the Supabase client, the analytics opt-in window. Python analytics are off.
- **Self-updating:** the update checker, the auto-update setting and updater plug-in, the phone's APK updater, and the desktop app's automatic clone of the source from GitHub.
- **Not brought over from JARVIS:** Code Studio, Agent Browser, and all Vercel, Neon and Next.js server code.

## Modified OpenUltron files

| File (under `src/ultron/` unless shown) | Change |
|---|---|
| `server/agent_manager_routes.py`, `cli/ask.py` | A confirmation nobody can answer now means "no". It meant "yes" |
| `server/approval_routes.py`, `tools/approval_store.py` | An approval works once; a second try gets 409 |
| `tools/proactive_tools.py` | The AI can deny a waiting action, never approve it |
| `tools/shell_exec.py` | The AI can no longer ask for environment variables, which can hold keys, to be passed to a command |
| `tools/http_request.py` | Headers no longer expand environment variables, which could leak keys |
| `server/connectors_router.py` | Text on the sign-in result page is escaped |
| `connectors/oauth.py` | Asks Google for permission to add tasks |
| `server/app.py` | Mounts `jarvis` and its request guard; serves the Kotlin web app at `/`, the classic interface at `/classic`, Ultron's window at `/ultron` |
| `server/middleware.py` | Page protection headers that allow Ultron's window inside the interface, and only there |
| `phone_link.py` | Lets a paired phone reach `/api/`, and the web app's files load before pairing |
| `server/ultron_brain.py` | Bug bounty scanner is off unless `ULTRON_ENABLE_BUGBOUNTY=1`; turning the owner lock off needs its key |
| `ultron_desktop.py` | Speech heard in the room is no longer written to the log |
| `server/desktop_control.py`, `server/pilot_mode.py`, `server/pc_control.py`, `server/browser_control.py` | Fixes from the security review: see `docs/security-review.md` |
| `pyproject.toml` | Packages `jarvis`, `product.json` and the web app |
| `frontend/src/pages/UltronPage.tsx` | Speech recognition runs on the PC by default, not in the browser's cloud service |
| `frontend/src/lib/{store,api,update}.ts`, `frontend/src/App.tsx`, `index.css`, `pages/SettingsPage.tsx`, `components/{PhoneSettings,Chat/SystemPanel,Sidebar/Sidebar,Sidebar/ConversationList}.tsx`, `package.json`, `vite.config.ts`, `tsconfig.json`, `index.html`, `main.tsx` (now `ultron-main.tsx`) | Removals above, and running inside the new interface |
| `frontend/src-tauri/src/lib.rs` | Automatic clone from GitHub removed |
| `tests/server/test_middleware.py`, `tests/tools/test_shell_exec.py` | Follow the changes above |

## Different from JARVIS on purpose

- The example "Morning digest" agent starts switched off, because it sends mail subjects to the AI provider.
- Restoring a backup adds what is missing and never deletes.
- Quiz questions without a valid answer are dropped.
- Webhooks are a local address, `POST /api/hooks/{source}`, that only this PC can call.
- A monitoring agent compares with its last report instead of repeating it.
- The setup list has no push-notification or device steps.
- Only the reply language can be chosen. The interface itself is in English.
- API keys are in the local database without encryption, as in Ultron. On phones they are encrypted by the system.
