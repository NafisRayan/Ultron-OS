<div align="center">

<img src="assets/icon.png" width="112" alt="The ULTRON OS logo: a U that holds a dot">

# ULTRON OS

### Your own AI assistant. On your own PC. For one person: you.

Ask it, talk to it, let it research, draw, plan and remember.<br>
Built to work with free AI providers, or with Ollama and no internet at all.

![The wall of tools: photo tiles bent around you, one for each thing the assistant can do](docs/screenshots/tools-wall.webp)

**[Tools](#a-wall-of-25-tools) · [Chat](#a-chat-that-does-things) · [Your data](#everything-it-knows-in-one-place) · [Voice](#talk-to-it) · [Control](#mission-control) · [Settings](#make-it-yours) · [Phone](#on-your-phone) · [Start](#start)**

</div>

> [!WARNING]
> **Not ready to install yet.** The voice and PC-control engine was copied from OpenUltron. It can use your mouse and keyboard, and it has never been run here. It waits for approval of [the security review](docs/security-review.md). [What works today](#what-works-today) says exactly what is tested.

## Why this one

- **One person, one PC.** No account and no cloud server. Chats, notes, files and keys are stored on your computer. Your messages go to the AI provider you choose, or to nobody if you use Ollama.
- **No paid service needed.** Groq, Gemini and OpenRouter have free tiers. Web search, news, weather, reminders and built-in art need no key.
- **It asks first.** In chat, an email, a Google event or a video that may cost money waits for your yes. Pilot is written to ask before it sends, posts, buys or deletes.
- **One app, everywhere.** One Kotlin code base for desktop, web, Android and iOS.

It joins two projects: **OpenUltron** gave the engine (voice, PC control, agents), and **JARVIS OS** gave the interface, chat and tools.

<sub>All pictures show the real app with example data. A made-up AI provider wrote the answers. In Voice and Control, the engine's replies are made up too, because that engine has not been run yet.</sub>

---

## A wall of 25 tools

Drag the wall, throw it, click a tile. Each tile opens its screen, or the chat with the first words written for you. Prefer a list? Press the button in the corner and search.

![All tools as a list, in groups, with a search box](docs/screenshots/tools-list.webp)

| Group | Tools |
|---|---|
| **Research** | News headlines, web search, deep research, read any page |
| **Generate** | Images, video\*, films\*, quizzes, writing pad |
| **Knowledge** | Long-term memory, document search, skills |
| **Life** | To-dos and notes, reminders, scheduled agents, automations |
| **Connect** | Gmail†, Calendar†, Google Tasks†, Telegram and other services† |
| **PC** | Voice and Pilot†, agents†, dashboard† |
| **System** | Weather, backup and usage |

<sub>\* Needs an AI provider that makes video. No free one was found. † Built, but never tried with a real account or the real engine.</sub>

---

## A chat that does things

Ask about your day, and it can look at your calendar and to-dos before it answers.

![A chat answer with a table of the day, open to-dos and suggested next questions](docs/screenshots/chat-day.webp)

Answers stream in as they are written. You can edit a question, ask for another version of an answer, attach files and photos, hear it read aloud, save it as a note, share it as a picture, or export the whole chat. Projects give a group of chats their own instructions and documents. Personas give the assistant another character, with its own voice and, if you like, its own memory.

### It asks before it acts

An email is a draft until you press **Approve**. You see the exact message, and the approval counts once.

![An approval card with the recipient, subject and text of an email, and the buttons Approve and Deny](docs/screenshots/chat-approval.webp)

### Deep research, with sources

Switch to **Research**. It searches several times, reads the pages, and lists what it used.

![A research answer with the web pages it read](docs/screenshots/chat-research.webp)

### Quizzes, code and pictures

<table>
<tr>
<td width="50%"><img src="docs/screenshots/chat-quiz.webp" alt="A quiz about the solar system with four answers to choose from"><br><b>Quiz me</b> on anything, and play it in the chat.</td>
<td width="50%"><img src="docs/screenshots/chat-code.webp" alt="An answer with a block of code"><br><b>Code</b>, tables and lists, shown properly.</td>
</tr>
<tr>
<td><img src="docs/screenshots/chat-image.webp" alt="Abstract line art drawn in the chat"><br><b>Free art</b>, drawn on your PC. It is abstract: for a real lighthouse, choose an image model.</td>
<td><img src="docs/screenshots/chat-models.webp" alt="The menu to choose an AI model"><br><b>Change the model</b> in the middle of a chat.</td>
</tr>
</table>

### Lost? Ask the guide

![The guide window, with a short text about each feature and a box for questions](docs/screenshots/chat-guide.webp)

| Keys | What they do |
|---|---|
| <kbd>Ctrl</kbd> + <kbd>K</kbd> | New chat |
| <kbd>Ctrl</kbd> + <kbd>/</kbd> | Go to the message box |
| <kbd>Esc</kbd> | Stop the answer |

<sub>On a Mac, use <kbd>Cmd</kbd>.</sub>

---

## Everything it knows, in one place

To-dos, notes, reminders, events, memory and pictures. Nothing is hidden: if it remembers something about you, you can read it here and make it forget.

![The Data page with to-dos, notes, memory, reminders, events, automations, inbox, writing pad and gallery](docs/screenshots/data.webp)

- **Automations** in plain words: *when* rain is expected tomorrow, *then* remind me to take an umbrella.
- **Device inbox**: send text, links and files between your phone and PC. They disappear after 24 hours.
- **Write**: improve, shorten or translate any text.
- **Gallery**: restyle a picture, download it, or send it back to the chat.
- **Films**: scenes made from one idea, once you have a video provider.
- **Chat history**: search all of it, or export it as Markdown or JSON.

---

## Talk to it

Press and speak, stay hands-free, or type. Show it a photo, or ask what is on your screen.

![The Voice page with the moving orb and an answer about the screen](docs/screenshots/voice.webp)

**Pilot** goes further: it uses the mouse and keyboard for you. It is built to stop when you press <kbd>Esc</kbd> twice or move the mouse, to ask before it sends, posts, buys or deletes, and to refuse password boxes. This part has not been run yet, so none of it is proven here.

---

## Mission control

Decide what the assistant may touch. A tool that is off is never offered to the AI.

![The PC tab: Pilot, short answers, and the tools the assistant may use](docs/screenshots/control-pc.webp)

<table>
<tr>
<td width="50%"><img src="docs/screenshots/control-agents.webp" alt="Agents that run in the background, and one action that waits for approval"><br><b>Agents</b> work in the background. Risky steps wait for you.</td>
<td width="50%"><img src="docs/screenshots/control-dashboard.webp" alt="Use of the PC, time in apps, energy and cost"><br><b>Dashboard</b>: load, time in apps, energy and cost.</td>
</tr>
<tr>
<td><img src="docs/screenshots/control-connections.webp" alt="A list of services to connect"><br><b>Connections</b>: Gmail, Telegram, calendars and more.</td>
<td><img src="docs/screenshots/control-safety.webp" alt="Owner lock, Voice ID and the list of past actions"><br><b>Safety</b>: owner lock, Voice ID, and a record of what it did.</td>
</tr>
</table>

---

## Make it yours

The first start takes three steps: connect an AI, choose what you want to use it for, and hear its voice. You can skip the first two.

![The setup guide, step 1 of 3: connect an AI provider](docs/screenshots/setup.webp)

<table>
<tr>
<td width="50%"><img src="docs/screenshots/settings-model.webp" alt="Settings for AI providers, pictures and voice"><br><b>Model</b>: any provider that speaks the OpenAI format, several side by side.</td>
<td width="50%"><img src="docs/screenshots/settings-knowledge.webp" alt="Settings for documents, skills, MCP servers, projects and personas"><br><b>Knowledge</b>: your documents, skills from GitHub, MCP servers, projects, personas and news feeds.</td>
</tr>
<tr>
<td><img src="docs/screenshots/settings-automation.webp" alt="Scheduled agents and webhooks"><br><b>Automation</b>: a digest every morning, a watch on a topic, or a start from your own script.</td>
<td><img src="docs/screenshots/settings-system.webp" alt="Usage, backup, storage, language and diagnostics"><br><b>System</b>: usage, backup and restore, storage, language, a health check.</td>
</tr>
<tr>
<td><img src="docs/screenshots/settings-channels.webp" alt="Gmail, Telegram and paired devices"><br><b>Channels</b>: Gmail, Telegram and your other devices.</td>
<td><img src="docs/screenshots/settings-device.webp" alt="How this app reaches the engine"><br><b>This device</b>: where the app connects, and whether it speaks.</td>
</tr>
</table>

**Seven interface languages**: English, Bangla, Hindi, Spanish, French, German and Arabic. Only the most used words are translated so far. For Arabic, the whole layout turns around:

![The Data page mirrored for Arabic, still with English words](docs/screenshots/arabic.webp)

---

## On your phone

The same app, fitted to a small screen.

<table>
<tr>
<td width="33%"><img src="docs/screenshots/phone-tools.webp" alt="The tool wall on a phone"></td>
<td width="33%"><img src="docs/screenshots/phone-chat.webp" alt="The chat on a phone"></td>
<td width="33%"><img src="docs/screenshots/phone-data.webp" alt="The Data page on a phone"></td>
</tr>
<tr>
<td align="center"><b>Tools</b></td><td align="center"><b>Chat</b></td><td align="center"><b>Data</b></td>
</tr>
<tr>
<td><img src="docs/screenshots/phone-voice.webp" alt="The Voice page on a phone"></td>
<td><img src="docs/screenshots/phone-control.webp" alt="The Control page on a phone"></td>
<td valign="top">
<b>How it connects</b><br><br>
Your phone reaches your PC through <a href="https://tailscale.com">Tailscale</a>, which is free for personal use. Nothing is opened to the internet.<br><br>
<b>PC switched off?</b><br><br>
The phone app can still chat, with your own AI key. Tools, data and voice need the PC.
</td>
</tr>
<tr>
<td align="center"><b>Voice</b></td><td align="center"><b>Control</b></td><td></td>
</tr>
</table>

Open **Control**, then **Phone**, and scan the code:

![A code to scan with the phone](docs/screenshots/control-phone.webp)

---

## What works today

| Part | State |
|---|---|
| Chat, tools, data, settings | **Works.** Covered by automated tests, with a made-up AI provider |
| Desktop app (Windows) | **Works.** The packaged program starts and loads data. macOS and Linux were not tried |
| Web app | **Works.** Checked in a browser at desktop and phone size |
| Voice, Pilot, agents, connections, phone link | Written, **never run**. Waits for the security review |
| Gmail, Calendar, Google Tasks | Written, never tried. Needs your account |
| Video and films | Tested with a made-up provider only |
| Android app | **Builds.** A debug APK and a signed release APK compile with `gradlew` (see [app/README.md](app/README.md)). Not yet tried on a phone |
| iOS app | The Kotlin code compiles. The Xcode project was never opened, because that needs a Mac |

[PROGRESS.md](PROGRESS.md) has the details and the known gaps.

## Start

**After you approve the security review**, on Windows, with [uv](https://docs.astral.sh/uv/), a JDK 21 (tests and the Android build) and Node 22.22+ (web tests). Run these in this folder.

The Android app needs the Android SDK with the licence accepted, and builds against `android-37.2` (`compileSdk` in `app/gradle/libs.versions.toml`, which Coil 3.7 requires). A signed release APK needs a keystore, configured through `app/gradle.properties`.

1. Install the engine:

   ```powershell
   uv sync --extra desktop --extra voice --extra ultron-desktop --extra browser
   ```

2. Build the web app:

   ```powershell
   .\app\gradlew.bat -p app :shared:installWeb
   ```

3. Start:

   ```powershell
   & ".\Start Ultron.cmd"
   ```

Then open `http://127.0.0.1:8000`. [app/README.md](app/README.md) covers the desktop, Android and iOS apps.

## How it fits together

```mermaid
flowchart LR
    subgraph Devices["The app, in Kotlin"]
        D[Desktop]
        W[Web]
        P[Android and iOS]
    end
    subgraph PC["Your PC"]
        E["The engine, in Python<br>chat, tools, voice, agents"]
        S[("Your data")]
    end
    D --> E
    W --> E
    P -- Tailscale --> E
    E --> S
    E --> A["AI provider you choose<br>or Ollama on the PC"]
```

The engine listens only on `127.0.0.1`, so other devices on your network cannot reach it. The tile photos come from images.unsplash.com, and in the browser some letters come from fonts.gstatic.com. They receive no key and none of your data.

## Documents

| File | What |
|---|---|
| [PROGRESS.md](PROGRESS.md) | What works, what is untested, what is next |
| [HANDOVER.md](HANDOVER.md) | For whoever continues the work, and how to make these pictures again |
| [CHANGES.md](CHANGES.md) | Differences from OpenUltron, and what was removed |
| [docs/security-review.md](docs/security-review.md) | What the engine can do on your PC, and the risks found |
| [docs/feature-map.md](docs/feature-map.md), [docs/plan.md](docs/plan.md) | Every feature, and the architecture |
| [docs/openultron-README.md](docs/openultron-README.md) | OpenUltron's original README. Its download links lead to the original program, not to this one |

## Licence

Based on OpenUltron, Apache-2.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE). The app's fonts are listed in [app/FONT-LICENSES.txt](app/FONT-LICENSES.txt).
