# User guide

## Start
Open the app on your PC. The home screen shows the tools grid. The pill at the bottom leads to Tools, Chat, Voice and Control; Data and Settings are at the top right. The two small buttons at the bottom left of Tools switch between the wall of tiles and a list with a search field.

## Connect an AI provider
Settings → Model → Add profile. Pick Gemini, Groq or OpenRouter and paste a free API key, or pick Ollama to run a model on this PC. Press Fetch models, choose one and save. Switch on "vision" if the model can see images and "tools" if it can use tools.

## Chat
Type and press Enter. Attach files or pictures with the paper clip. You can edit a message, regenerate a reply and switch between versions. Pick a project, a persona or another provider above the text box. "New chat" clears the conversation.

## Approvals
Sending an email, creating a Google Calendar event, adding a Google task, making videos and changing things through MCP servers always ask first. An approval card shows exactly what will happen. It expires after 30 minutes.

## Deep research
Switch the chat to Research. The assistant searches several times, reads pages and answers with sources.

## Web search
Works without a key, through several free engines and Wikipedia. Free engines sometimes block programs. For reliable search add a free Tavily key in Settings → Knowledge.

## Voice
The Voice screen has the talking assistant with the orb or humanoid look, the wake word, Voice ID, vision mode and Pilot. In Chat, hold or tap the microphone to dictate.

## Pilot
Pilot controls the mouse and keyboard. It asks before it starts. Press Esc twice or move the mouse to stop it. It never types into password fields.

## Memory
Say "remember that…". See and delete memories in Data. Voice and chat share the same memories.

## Todos, notes, events, reminders
Ask in chat, or use Data. Reminders appear in the chat and are spoken when the full app runs.

## Documents
Upload text, code or PDF files in Settings → Knowledge → Documents, or attach them in chat and save them. Ask questions about them. Documents of a project are only used inside that project.

## Scheduled agents
Settings → Automation → Scheduled agents. A digest is a full briefing, a monitor reports changes. Times use cron format in UTC. "Morning digest" is there as an example and is switched off.

## Automations
Data → Automations. Write a condition and an action in plain words. Rules are checked every hour while the app runs. They cannot do anything that needs approval, such as sending mail.

## Images, video and film
Images work without a key as generated art. With an image model in your provider, switch image mode to "model" in Settings. Video and film need a provider with a video model; no free one is known.

## Quizzes and writing
Ask "quiz me on…" for an interactive quiz. The writing tool rewrites, shortens, corrects and translates text.

## Gmail, calendar and tasks
Control → Connections. A Gmail app password allows reading, drafting and sending mail. Google sign-in adds calendar and tasks.

## Skills
Settings → Knowledge → Skills. Install a skill from a public GitHub repository, switch it off or remove it.

## MCP servers
Settings → Knowledge → MCP servers. Add the address of a remote MCP server. All its tools ask for approval unless you list which ones change things.

## Phone
Control → Phone shows how to link a phone. The PC must be on and the app running. The link uses Tailscale, which is free for personal use.

## Inbox
Send text, links and files between phone and PC in Data → Inbox. Items are kept for 24 hours.

## Backup
Settings → System → Backup & restore. Download a file with your data, without keys. Restoring a file adds what is missing and never deletes. Files exported from JARVIS OS work too.
