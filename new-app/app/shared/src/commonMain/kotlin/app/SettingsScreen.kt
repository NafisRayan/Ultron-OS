package app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.vinceglb.filekit.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

val VOICES = listOf("bm_daniel" to "Daniel (British)", "bm_george" to "George (British)", "bf_emma" to "Emma (British)", "am_michael" to "Michael (American)", "af_heart" to "Heart (American)", "am_adam" to "Adam (American)")
private val SPOKEN = listOf(
    "en" to "English", "bn" to "Bangla", "hi" to "Hindi", "ur" to "Urdu", "ar" to "Arabic", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian",
    "pt" to "Portuguese", "ru" to "Russian", "ja" to "Japanese", "ko" to "Korean", "zh" to "Chinese", "tr" to "Turkish", "id" to "Indonesian",
)

private class Topic(val id: String, val name: String, val blurb: String)

private val TOPICS = listOf(
    Topic("model", "Model", "Provider, models, voice and generation context."),
    Topic("knowledge", "Knowledge", "What $PRODUCT can read, install and search."),
    Topic("channels", "Channels", "Other doors to $PRODUCT: email, Telegram and paired devices."),
    Topic("automation", "Automation", "Scheduled agents and inbound webhooks."),
    Topic("system", "System", "Usage, backup, appearance, storage and diagnostics."),
    Topic("device", "This device", "How this app reaches $PRODUCT."),
)

private typealias Saver = (String, Any?) -> Unit

@Composable
fun SettingsScreen(state: AppState, narrow: Boolean, modifier: Modifier) {
    val topics = if (state.alone) TOPICS.takeLast(1) else TOPICS
    val topic = topics.firstOrNull { it.id == state.tab } ?: topics.first()
    val form = if (state.alone) null else rememberLoaded(state) { state.api.get("/api/settings").let { it.obj("settings") ?: it } }
    LaunchedEffect(form?.value) { form?.value?.let(state::use) }
    val save: Saver = { key, value -> form?.act { state.api.put("/api/settings", obj(key to value)) } }
    val need = @Composable { f: @Composable (JsonMap) -> Unit -> if (form != null) Show(form) { f(it) } }
    Page(
        "Settings", narrow, modifier, {
            Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                if (topics.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Tabs(topics.map { it.id to it.name }, topic.id) { state.go(View.SETTINGS, it) } }
                    if (LocalWindow.current >= 640.dp) Btn("My data", small = true, tail = Icons.Open) { state.go(View.DATA) }
                }
                Txt(topic.blurb, style = T.large, color = C.muted)
            }
        },
        sections = when (topic.id) {
            "model" -> listOf({ Providers(state) }, { Section("Image & video", "Video is made by a tool: it uses your provider's OpenAI-compatible /videos endpoint.") { need { ImageForm(it, save) } } },
                { Section("Voice") { need { VoiceForm(it, save) } } }, { Section("Context", "Where $PRODUCT is and how it looks things up.") { need { ContextForm(it, save) } } },
                { Section("Image studio") { need { StudioForm(it, save) } } }, { Section("Voice input", "Your speech is turned into text on the PC.") { need { HearForm(it, save) } } })
            "knowledge" -> listOf({ Documents(state) }, { Skills(state, form?.value) { save("disabledSkills", it) } }, { Section("News feeds", "RSS / Atom URLs, one per line. Used for headlines and briefings.") { need { FeedForm(it, save) } } },
                { Section("Web search", "DuckDuckGo needs no key, but it often blocks automated searches; $PRODUCT then tries others. Brave or Tavily with your own API key work reliably.") { need { SearchForm(it, save) } } },
                { Servers(state) }, { Things(state, "project") }, { Things(state, "persona") })
            "channels" -> listOf({ Gmail(state) }, { Telegram(state) }, { Devices(state) })
            "automation" -> listOf({ Tasks(state) }, { Webhooks(state) })
            "system" -> listOf({ Usage(state) }, { Backup(state) }, { Section(word("settings.appearance"), word("settings.appearanceHint")) { need { s -> Pick(s.str("uiLanguage"), LANGUAGES, word("settings.language")) { save("uiLanguage", it) } } } }, { Storage(state) }, { Diagnostics(state) })
            else -> listOf({ ThisDevice(state) }, { if (onPhone) Section("Without the PC", "Only chat, with your own key. The key stays on this device.") { DirectFields(state) } })
        },
    )
}

/** A text setting. A button appears once it is changed, so half-typed values are never used. */
@Composable
private fun TextSetting(label: String, value: String, help: String = "", example: String = "", secret: Boolean = false, isSet: Boolean = false, save: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    Field(text, { text = it }, label, if (secret && isSet) "Saved. Type to replace it." else example, secret = secret, help = help, onEnter = { if (text != value) save(text.trim()) })
    if (text != value) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Save", look = Look.MAIN, small = true) { save(text.trim()); if (secret) text = "" }; Btn("Undo", small = true) { text = value } }
    else if (secret && isSet) Btn("Remove the key", look = Look.DANGER, small = true) { save("") }
}

@Composable
private fun RadioLine(label: String, on: Boolean, pick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = pick).padding(vertical = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) { RadioMark(on); Txt(label, Modifier.weight(1f)) }

@Composable
private fun Providers(state: AppState) = Section("Provider profiles", "Save several OpenAI-compatible endpoints and switch between them from the chat header. Groq, Gemini and OpenRouter have free keys. Ollama runs on the PC and needs none.") {
    val list = rememberLoaded(state) { state.api.get("/api/providers") }
    var edit by remember { mutableStateOf<JsonMap?>(null) }
    Show(list) { r ->
        Rows(r.objects("providers"), "No profiles yet.") { p ->
            val on = p.int("id") == r.int("activeId")
            DataRow(Modifier.clickable(role = Role.RadioButton) { if (!on) list.act { state.api.put("/api/providers", obj("activeId" to p.int("id"))) } }, {
                IconBtn(Icons.Edit, "Edit ${p.str("name")}", size = 36.dp, back = androidx.compose.ui.graphics.Color.Transparent) { edit = p }
                ConfirmDelete(p.str("name")) { list.act { state.api.delete("/api/providers", obj("id" to p.int("id"))); state.refresh() } }
            }) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioMark(on)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Txt(p.str("name"), style = T.row.copy(fontWeight = FontWeight.Medium))
                        Meta(listOfNotNull(PRESETS.firstOrNull { it.kind == p.str("kind") }?.name, p.str("model").ifEmpty { "no model" }, "vision".takeIf { p.flag("visionCapable") }, "tools".takeIf { p.flag("toolCapable") }).joinToString(" · "))
                    }
                }
            }
        }
    }
    val e = edit
    if (e == null) Btn("Add profile", Icons.Plus) { edit = obj("kind" to "groq", "name" to "Groq", "baseUrl" to PRESETS[0].base, "toolCapable" to true) }
    else ProviderForm(state, e, { edit = null }) { v ->
        list.act("Saved") {
            if (v.int("id") == null) {
                val made = state.api.post("/api/providers", v)
                val id = made.int("id") ?: made.obj("provider")?.int("id")
                if (list.value?.int("activeId") == null && id != null) state.api.put("/api/providers", obj("activeId" to id))
            } else state.api.patch("/api/providers", v)
            state.refresh()
        }
        edit = null
    }
}

@Composable
private fun ProviderForm(state: AppState, start: JsonMap, cancel: () -> Unit, save: (JsonMap) -> Unit) {
    var p by remember(start) { mutableStateOf(start) }
    var key by remember(start) { mutableStateOf("") }
    val found = rememberLoaded(state, start) { listOf<String>() }
    val set = { k: String, v: Any? -> p = p.with(k to v) }
    Pick(p.str("kind"), PRESETS.map { it.kind to it.name }, "Kind") { k -> val s = PRESETS.first { it.kind == k }; p = p.with("kind" to k, "name" to s.name, "baseUrl" to s.base) }
    PRESETS.firstOrNull { it.kind == p.str("kind") }?.hint?.takeIf { it.isNotEmpty() }?.let { Hint(it) }
    Field(p.str("name"), { set("name", it) }, "Name")
    Field(p.str("baseUrl"), { set("baseUrl", it) }, "Base URL", "https://…/v1")
    Field(key, { key = it }, if (p.str("kind") == "ollama") "API key (optional for Ollama)" else "API key", if (p.flag("apiKeySet")) "Saved. Leave empty to keep it." else "sk-…", secret = true)
    Btn(if (found.busy) "Fetching…" else "Fetch models", enabled = !found.busy) {
        found.act { val r = state.api.post("/api/models", obj("baseUrl" to p.str("baseUrl"), "apiKey" to key, "kind" to p.str("kind"), "providerId" to p.int("id"))); r["models"].names().let { m -> found.value = m; if (m.isEmpty()) state.toast("No models found.") else models = m } }
    }
    if (models.isNotEmpty()) Pick(p.str("model"), models.map { it to it }, "Pick a model") { set("model", it) }
    Field(p.str("model"), { set("model", it) }, "Chat model", "provider/model-id")
    CheckLine("Can see images", p.flag("visionCapable")) { set("visionCapable", it) }
    CheckLine("Supports tools", p.flag("toolCapable"), "Switch off for models that answer badly with tools.") { set("toolCapable", it) }
        CheckLine("Reasoning model", p.flag("reasoningCapable")) { set("reasoningCapable", it) }
    var more by remember { mutableStateOf(false) }
    Btn(if (more) "Less" else "More", if (more) Icons.Down else Icons.Right, Look.PLAIN) { more = !more }
    if (more) {
        Field(p.int("contextWindow")?.toString().orEmpty(), { set("contextWindow", it.filter(Char::isDigit).take(8).toIntOrNull()) }, "Context window (tokens)", number = true)
        Field(p.str("embeddingsModel"), { set("embeddingsModel", it) }, "Embeddings model (blank = keyword search)", "text-embedding-3-small")
        Field(p.str("imageModel"), { set("imageModel", it) }, "Image model", "e.g. openai/gpt-image-1")
        Field(p.str("videoModel"), { set("videoModel", it) }, "Video model (blank = video generation disabled)", "e.g. sora-2")
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn(if (p.int("id") == null) "Add profile" else "Save profile", look = Look.MAIN, enabled = p.str("name").isNotBlank()) { save(JsonObject((if (key.isBlank()) p else p.with("apiKey" to key.trim())).filterKeys { it != "active" && it != "apiKeySet" }.filterValues { it !is JsonNull })) }
        Btn("Cancel", look = Look.PLAIN, onClick = cancel)
    }
}

/** Names from the last "Fetch models", kept while the form is open. */
private var models by mutableStateOf(listOf<String>())

@Composable
private fun ImageForm(s: JsonMap, save: Saver) {
    RadioLine("Programmatic (built-in generative art — free, no model needed)", s.str("imageMode") != "model") { save("imageMode", "programmatic") }
    RadioLine("Model (your provider's image endpoint)", s.str("imageMode") == "model") { save("imageMode", "model") }
    if (s.str("imageMode") == "model") TextSetting("Image model", s.str("imageModel"), "Must exist on your provider.", "e.g. openai/gpt-image-1") { save("imageModel", it) }
    TextSetting("Video model", s.str("videoModel"), "Blank = video generation disabled.", "e.g. sora-2") { save("videoModel", it) }
}

@Composable
private fun VoiceForm(s: JsonMap, save: Saver) {
    Pick(s.str("ttsVoice"), VOICES, "Voice") { save("ttsVoice", it) }
    Hint("Kokoro neural voices, free. They speak on the PC.")
    TextSetting("Speech-to-text API key", "", "Groq — free at console.groq.com. Optional: the PC understands speech without it.", "gsk_…", secret = true, isSet = s.flag("sttApiKeySet")) { save("sttApiKey", it) }
}

@Composable
private fun ContextForm(s: JsonMap, save: Saver) {
    TextSetting("Location", s.str("location"), "City — powers weather and briefings.", "Dhaka") { save("location", it) }
    TextSetting("Embeddings model", s.str("embeddingsModel"), "Optional: enables semantic memory and document search. Must exist on your provider; blank = keyword search.", "text-embedding-3-small") { save("embeddingsModel", it) }
}

@Composable
private fun StudioForm(s: JsonMap, save: Saver) {
    Toggle("Enhance prompts", s.flag("imageEnhance"), "Rewrites short ideas into detailed prompts (model mode).") { save("imageEnhance", it) }
    Toggle("Content safety filter", s.flag("imageSafety"), "Blocks harmful image requests.") { save("imageSafety", it) }
}

@Composable
private fun HearForm(s: JsonMap, save: Saver) {
    Pick(s.str("sttLanguage"), SPOKEN, "Language") { save("sttLanguage", it) }
    Pick(s.str("micMode"), listOf("hold" to "Hold to talk", "tap" to "Tap to start / stop", "auto" to "Auto — stops when you go quiet", "handsfree" to "Hands-free — reopens after each reply"), "Mic mode") { save("micMode", it) }
    Hint("The wake word runs in Ultron's background app on the PC. Voice ID is in Control.")
}

@Composable
private fun SearchForm(s: JsonMap, save: Saver) {
    Pick(s.str("searchProvider"), listOf("free" to "DuckDuckGo (free)", "brave" to "Brave Search API", "tavily" to "Tavily"), "Provider") { save("searchProvider", it) }
    if (s.str("searchProvider") != "free") TextSetting("API key", "", if (s.str("searchProvider") == "tavily") "Free key: app.tavily.com" else "", "Paste key", secret = true, isSet = s.flag("searchApiKeySet")) { save("searchApiKey", it) }
}

@Composable
private fun FeedForm(s: JsonMap, save: Saver) {
    val feeds = s.strings("rssFeeds").joinToString("\n")
    var text by remember(feeds) { mutableStateOf(feeds) }
    Field(text, { text = it }, "Feed URLs", "https://feeds.bbci.co.uk/news/world/rss.xml", lines = 4)
    if (text != feeds) Btn("Save", look = Look.MAIN, small = true) { save("rssFeeds", text.lines().map { it.trim() }.filter { it.isNotEmpty() }) }
}

@Composable
private fun Documents(state: AppState) = Section("Documents", "Upload text or PDF documents (.txt, .md, .csv, .pdf) — $PRODUCT can search them with citations. Semantic search needs an embeddings model; otherwise keyword search.") {
    val list = rememberLoaded(state) { state.api.get("/api/documents").objects("documents") }
    var open by remember { mutableStateOf<JsonMap?>(null) }
    val scope = rememberCoroutineScope()
    val pick = rememberFilePickerLauncher(type = FileKitType.File()) { file ->
        if (file != null) list.act("Indexed ${file.name}") { state.api.upload("/api/documents", "file", Recording(file.readBytes(), file.name, mimeOf(file.name))) }
    }
    Btn(if (list.busy) "Indexing…" else "Upload documents", Icons.Upload, enabled = !list.busy) { pick.launch() }
    Show(list) { items ->
        Rows(items, "No documents uploaded.") { d ->
            DataRow(Modifier.clickable(role = Role.Button) { scope.launch { try { open = state.api.get("/api/documents/${d.int("id")}") } catch (e: ApiError) { state.toast(e.message.orEmpty(), bad = true) } } }, {
                ConfirmDelete("document ${d.str("name")}") { list.act("Document deleted") { state.api.delete("/api/documents?id=${d.int("id")}") } }
            }) { Txt(d.str("name"), style = T.row); Meta("${size(d.num("size"))} · ${d.int("chunkCount")} chunks") }
        }
    }
    open?.let { d -> Sheet(d.obj("document")?.str("name").orEmpty(), { open = null }, width = 768.dp) { SelectionContainer { Txt(d.str("content").take(20_000), style = T.row) } } }
}

@Composable
private fun Skills(state: AppState, s: JsonMap?, saveOff: (String) -> Unit) = Section("Skills", "Playbooks $PRODUCT can follow, installed from any GitHub repo's SKILL.md. Install only from authors you trust: a skill tells the assistant what to do. Disabled skills stay installed but are hidden.") {
    val list = rememberLoaded(state, s) { state.api.get("/api/skills") }
    var repo by remember { mutableStateOf("") }
    Show(list) { r ->
        val off = r.strings("disabled").toSet()
        Rows(r.objects("skills"), "No skills installed.") { k ->
            val name = k.str("name")
            DataRow(tail = {
                KnobBtn("Enable $name", name !in off) { on -> saveOff(toJson(if (on) off - name else off + name).toString()) }
                ConfirmDelete("skill $name") { list.act("Skill removed") { state.api.delete("/api/skills", obj("name" to name)) } }
            }) { Txt(name, style = T.row.copy(fontWeight = FontWeight.Medium)); Meta(k.str("description").take(200)) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Field(repo, { repo = it }, placeholder = "owner/repo (SKILL.md at repo root)", modifier = Modifier.weight(1f), name = "Skill repository")
        Btn(if (list.busy) "Installing…" else "Install", enabled = '/' in repo && !list.busy) { list.act("Installed") { state.api.post("/api/skills", obj("repo" to repo.trim())); repo = "" } }
    }
}

/** Projects or personas: the list, then a form. */
@Composable
private fun Things(state: AppState, kind: String) = Section(
    if (kind == "project") "Projects" else "Personas",
    if (kind == "project") "Each project has its own instructions and documents. Pick one next to the message box." else "$PRODUCT is the built-in default. Custom personas can speak with their own voice and keep their own memories.",
) {
    val path = "/api/${kind}s"
    val list = rememberLoaded(state) { state.api.get(path).objects("${kind}s") }
    var edit by remember { mutableStateOf<JsonMap?>(null) }
    Show(list) { items ->
        Rows(items, "No ${kind}s yet.") { p ->
            DataRow(tail = {
                Btn("Edit", small = true) { edit = p }
                ConfirmDelete(p.str("name")) { list.act { state.api.delete("$path?id=${p.int("id")}"); state.chat.forget(kind, p.int("id")); state.refresh() } }
            }) { Txt("${p.str("avatar")} ${p.str("name")}".trim(), style = T.row.copy(fontWeight = FontWeight.Medium)); if (p.str("systemPrompt").isNotEmpty()) Txt(p.str("systemPrompt"), style = T.small, color = C.muted, lines = 2) }
        }
    }
    val e = edit
    if (e == null) Btn("New $kind", Icons.Plus) { edit = obj("name" to "", "systemPrompt" to "") } else {
        Field(e.str("name"), { edit = e.with("name" to it) }, "Name")
        if (kind == "persona") Field(e.str("avatar"), { edit = e.with("avatar" to it) }, "Avatar (emoji)")
        Field(e.str("systemPrompt"), { edit = e.with("systemPrompt" to it) }, if (kind == "project") "Instructions" else "Personality and instructions", if (kind == "project") "e.g. You are helping me plan the house renovation." else "", lines = 4)
        if (kind == "persona") {
            Pick(e.str("ttsVoice"), listOf("" to "Same as in Settings") + VOICES, "Voice") { edit = e.with("ttsVoice" to it.ifEmpty { null }) }
            Toggle("Own memory (isolated from $PRODUCT)", e.str("memoryScope") == "own") { edit = e.with("memoryScope" to if (it) "own" else "shared") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Save", look = Look.MAIN, enabled = e.str("name").isNotBlank()) {
                edit = null
                list.act("Saved") { if (e.int("id") == null) state.api.post(path, e) else state.api.patch(path, e); state.refresh() }
            }
            Btn("Cancel", look = Look.PLAIN) { edit = null }
        }
    }
}

private val TIMES = listOf("0 9 * * *" to "Every day at 9:00", "0 13 * * *" to "Every day at 13:00", "0 18 * * *" to "Every day at 18:00", "0 9 * * 1" to "Mondays at 9:00", "0 * * * *" to "Every hour")

@Composable
private fun Tasks(state: AppState) = Section("Scheduled agents", "Run on a 5-field cron schedule (UTC), while the PC is on. “digest” composes a full briefing; “monitor” only reports changes against your memories.") {
    val list = rememberLoaded(state) { state.api.get("/api/tasks").objects("tasks") }
    var edit by remember { mutableStateOf<JsonMap?>(null) }
    var read by remember { mutableStateOf<JsonMap?>(null) }
    var fresh by remember { mutableStateOf(NEW_TASK) }
    Show(list) { items ->
        Rows(items, "No scheduled agents yet.") { t ->
            val id = t.int("id")
            val e = edit?.takeIf { it.int("id") == id }
            Column {
                DataRow {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Txt(t.str("name"), Modifier.weight(1f, false), T.row.copy(fontWeight = FontWeight.Medium)); Badge(t.str("kind")) }
                    Meta("${t.str("cron")} · last run ${t.str("lastRunAt").takeIf { it.isNotEmpty() }?.let(::showTime) ?: "never"}")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        KnobBtn("Enable ${t.str("name")}", t.flag("enabled"), !list.busy) { on -> list.act { state.api.patch("/api/tasks/$id", obj("enabled" to on)) } }
                        IconBtn(Icons.Play, "Run ${t.str("name")} now", size = 36.dp, back = androidx.compose.ui.graphics.Color.Transparent, enabled = !list.busy) { list.act("“${t.str("name")}” finished") { state.api.post("/api/tasks/$id") } }
                        IconBtn(if (e == null) Icons.Edit else Icons.Close, if (e == null) "Edit ${t.str("name")}" else "Close editor for ${t.str("name")}", size = 36.dp, back = androidx.compose.ui.graphics.Color.Transparent) { edit = if (e == null) t else null }
                        if (t.str("lastResult").isNotEmpty()) Btn("Last report", look = Look.PLAIN, small = true) { read = t }
                        Spacer(Modifier.weight(1f))
                        ConfirmDelete(t.str("name")) { list.act { state.api.delete("/api/tasks/$id") } }
                    }
                    if (list.busy) Busy()
                }
                if (e != null) Column(Modifier.padding(15.dp, 0.dp, 15.dp, 15.dp), Arrangement.spacedBy(16.dp)) {
                    Field(e.str("cron"), { edit = e.with("cron" to it) }, "Cron (5 fields, UTC)")
                    Field(e.str("prompt"), { edit = e.with("prompt" to it) }, "Extra instructions", lines = 3)
                    Btn("Save changes", small = true) { edit = null; list.act("Saved") { state.api.patch("/api/tasks/$id", obj("cron" to e.str("cron").trim(), "prompt" to e.str("prompt"))) } }
                }
            }
        }
    }
    SubHeading("New agent")
    Field(fresh.str("name"), { fresh = fresh.with("name" to it) }, "Name", "e.g. Evening digest")
    Pick(fresh.str("kind"), listOf("digest" to "digest", "monitor" to "monitor"), "Kind") { fresh = fresh.with("kind" to it) }
    Pick(fresh.str("cron"), TIMES.map { (cron, name) -> cron to "$name UTC" } + listOf(fresh.str("cron") to "As written below").filter { f -> TIMES.none { it.first == f.first } }, "When") { fresh = fresh.with("cron" to it) }
    Field(fresh.str("cron"), { fresh = fresh.with("cron" to it) }, "Cron (UTC)", "0 9 * * *")
    Field(fresh.str("prompt"), { fresh = fresh.with("prompt" to it) }, "Extra instructions (optional)", lines = 3)
    Btn("Create agent", enabled = fresh.str("name").isNotBlank() && !list.busy) { val t = fresh; fresh = NEW_TASK; list.act("Created “${t.str("name")}”") { state.api.post("/api/tasks", t) } }
    read?.let { t -> Sheet(t.str("name"), { read = null }, width = 768.dp) { Md(t.str("lastResult")) } }
}

private val NEW_TASK = obj("name" to "", "kind" to "digest", "cron" to "0 9 * * *", "prompt" to "")

@Suppress("DEPRECATION")
@Composable
private fun Webhooks(state: AppState) = Section("Webhooks", "Your own scripts on the PC can start an automation. Give the automation a trigger source in Data, then POST to this address with that name at the end.") {
    val address = "${state.link.base}/api/hooks/"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { SelectionContainer(Modifier.weight(1f)) { Txt("$address<source>", style = T.code) }; CopyBtn(address) }
    Hint("Services on the internet cannot reach it, because nothing on the PC is open to the internet.")
}

@Composable
private fun Gmail(state: AppState) = Section("Gmail", "Lets $PRODUCT read your inbox and draft replies. It asks you before it sends anything.") {
    val mail = rememberLoaded(state) { try { state.api.get("/api/gmail/auth").flag("connected") } catch (e: ApiError) { if (e.status in 400..499) false else throw e } }
    Show(mail) { Hint(if (it) "Connected — $PRODUCT can read your inbox and create drafts." else "Not connected yet.") }
    Btn(if (mail.value == true) "Manage" else "Connect Gmail") { state.go(View.CONTROL, "connections") }
}

@Composable
private fun Telegram(state: AppState) = Section("Telegram bridge", "Chat with Ultron from Telegram. Free: create a bot with @BotFather, then paste its token under Control → Connections.") {
    Btn("Open connections") { state.go(View.CONTROL, "connections") }
}

@Composable
private fun Devices(state: AppState) = Section("Devices", "Pair your phone or another computer with a QR code. The key can be changed at any time, which signs every device out.") {
    Btn("Pair a device") { state.go(View.CONTROL, "phone") }
}

@Composable
private fun Servers(state: AppState) = Section("MCP servers", "Connect remote MCP servers. Their tools become available to $PRODUCT. Tools you list as needing approval ask you in chat before they run.") {
    val list = rememberLoaded(state) { state.api.get("/api/mcp").objects("servers") }
    val uri = LocalUriHandler.current
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var header by remember { mutableStateOf("") }
    var write by remember { mutableStateOf("*") }
    Show(list) { items ->
        Rows(items, "No MCP servers.") { m ->
            DataRow(tail = {
                KnobBtn("Enable ${m.str("name")}", m.flag("enabled")) { on -> list.act { state.api.patch("/api/mcp", obj("id" to m.int("id"), "enabled" to on)) } }
                ConfirmDelete(m.str("name")) { list.act { state.api.delete("/api/mcp?id=${m.int("id")}") } }
            }) {
                Txt(m.str("name"), style = T.row.copy(fontWeight = FontWeight.Medium))
                Meta(listOfNotNull(m.str("url"), "OAuth connected".takeIf { m.flag("oauthConnected") }, "approval: ${m.strings("writeTools").joinToString().ifEmpty { "none" }}").joinToString(" · "))
                if (!m.flag("oauthConnected") && !onPhone) Btn("Sign in", small = true) { list.act { state.api.post("/api/mcp/oauth/start?id=${m.int("id")}").str("authUrl").takeIf { it.startsWith("https://") || it.startsWith("http://127.0.0.1") || it.startsWith("http://localhost") }?.let(uri::openUri) } }
            }
        }
    }
    SubHeading("Add a server")
    Field(name, { name = it }, "Name", "e.g. github")
    Field(url, { url = it }, "URL", "https://example.com/mcp")
    Field(header, { header = it }, "Header (optional)", secret = true, help = "e.g. Authorization: Bearer …")
    Field(write, { write = it }, "Tools needing approval", "*", help = "* = all, the safe default; or list names separated by commas.")
    Btn("Add server", enabled = name.isNotBlank() && url.isNotBlank()) {
        list.act("Added") {
            val headers = if (':' in header) mapOf(header.substringBefore(':').trim() to header.substringAfter(':').trim()) else emptyMap()
            state.api.post("/api/mcp", obj("name" to name, "url" to url, "transport" to "http", "headers" to headers, "writeTools" to approvalList(write)))
            name = ""; url = ""; header = ""; write = "*"
        }
    }
}

@Composable
private fun Usage(state: AppState) = Section("Usage", "Model calls and tokens over the last 30 days.") {
    val data = rememberLoaded(state) { state.api.get("/api/usage") }
    Show(data) { u ->
        val t = u.obj("totals") ?: obj()
        Txt("${t.int("requests") ?: 0} requests, ${(t.int("promptTokens") ?: 0) + (t.int("completionTokens") ?: 0)} tokens", style = T.strong)
        Bars(u.objects("byDay").map { it.str("day").takeLast(5) to (it.num("requests") ?: 0.0) })
        u.objects("byRoute").take(8).forEach { Line(it.str("route"), "${it.int("requests")} requests, ${it.int("avgDurationMs")} ms on average") }
    }
}

@Composable
private fun Storage(state: AppState) = Section("Storage", "What $PRODUCT stores, and cleanup for media nothing refers to anymore.") {
    val data = rememberLoaded(state) { state.api.get("/api/storage") }
    Show(data) { r ->
        r.objects("tables").filter { (it.int("rows") ?: 0) > 0 }.forEach { Line(it.str("table").replaceFirstChar(Char::uppercase), "${it.int("rows")} items, ${size(it.num("bytes"))}") }
        val o = r.obj("orphans") ?: obj()
        Hint("Left over: ${o.int("chunks") ?: 0} document parts. Not shown anywhere and older than 30 days: ${o.int("images") ?: 0} pictures, ${o.int("videos") ?: 0} videos.")
        Btn("Remove leftovers") { data.act("Cleaned") { state.api.delete("/api/storage") } }
    }
}

@Composable
private fun Backup(state: AppState) = Section("Backup & restore", "A backup holds your chats, notes and other data, but no keys. JARVIS OS backup files work here too.") {
    val work = rememberLoaded(state) { }
    var restore by remember { mutableStateOf<JsonMap?>(null) }
    val pick = rememberFilePickerLauncher(type = FileKitType.File("json")) { f -> if (f != null) work.act { restore = parseObj(f.readBytes().decodeToString()) ?: throw ApiError("That is not a backup file.") } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn("Download backup", Icons.Download, enabled = !work.busy) { work.act { saveFile(state, "/api/backup", "${PRODUCT.lowercase().replace(' ', '-')}-backup-${localStamp().take(10)}", "json") } }
        Btn("Restore from file…", Icons.Upload, enabled = !work.busy) { pick.launch() }
    }
    restore?.let { b ->
        Hint("Restoring adds what is missing. It deletes nothing.")
        Btn("Restore now", look = Look.MAIN) { restore = null; work.act { val r = state.api.post("/api/backup", b).obj("restored"); state.toast("Restored: " + r.orEmpty().entries.joinToString { "${it.value} ${it.key}" }); state.chat.load() } }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun Diagnostics(state: AppState) = Section("Diagnostics") {
    val data = rememberLoaded(state) { state.api.get("/api/diagnostics") }
    Show(data) { d ->
        val p = d.obj("provider") ?: obj()
        val h = p.obj("health") ?: obj()
        Line("AI provider: ${p.str("name").ifEmpty { "none" }}", if (h.flag("ok")) "Answers in ${h.int("latencyMs")} ms" else h.str("error"), lead = { Ico(if (h.flag("ok")) Icons.Check else Icons.Alert, 16.dp, if (h.flag("ok")) C.good else C.bad) })
        val r = d.obj("runtime") ?: obj()
        Line("Engine", "Version ${d.obj("app")?.str("version")}, Python ${r.str("python")}, running ${r.int("uptimeMin")} min, database ${size(r.num("dbBytes"))}")
        d.objects("logs").filter { it.str("level") != "info" }.takeLast(5).forEach { Hint("${showTime(it.str("at"))} ${it.str("msg")}") }
        Row(verticalAlignment = Alignment.CenterVertically) { Hint("Copy the full report, without keys", Modifier.weight(1f)); CopyBtn(d.toString()) }
    }
}

@Composable
private fun ThisDevice(state: AppState) = Section("This device") {
    val scope = rememberCoroutineScope()
    if (state.alone) Btn("Connect to the PC", look = Look.MAIN) { state.useAlone(false) }
    else {
        Line("Connected to", state.link.base)
        Toggle("Speak replies", state.sound) { state.toggleSound() }
        if (Platform.device != Device.DESKTOP) {
            if (onPhone) Btn("Use without the PC") { state.useAlone(true); state.go(View.CHAT) }
            if (state.link.key.isNotEmpty()) Btn("Forget the PC", Icons.Trash, Look.DANGER) { state.link.key = ""; state.link.address = ""; scope.launch { state.connect() } }
        }
        if (!onPhone && state.link.key.isEmpty()) { val uri = LocalUriHandler.current; Btn("Open the classic screens", Icons.Open) { uri.openUri("${state.link.base}/classic") } }
    }
    Hint("The app has a dark design only.")
}

private val USES = listOf("voice" to "🎙️ Talking hands-free", "research" to "🔎 Research & news", "email" to "✉️ Email & calendar", "images" to "🎨 Images & video", "writing" to "✍️ Writing help")

/** The first start, in three steps: an AI provider, what you will use, and the voice. */
@Composable
fun SetupWizard(state: AppState) {
    val setup = rememberLoaded(state) { state.api.get("/api/setup") }
    // It stays open between the steps, although saving a provider already ends the need for it.
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(setup.value) { if (setup.value?.flag("showWizard") == true) open = true }
    if (!open) return
    var step by remember { mutableStateOf(1) }
    var picks by remember { mutableStateOf(setOf<String>()) }
    val work = rememberLoaded(state) { }
    // Work of this window stops when it closes, so the last step runs in the app itself.
    val finish = { open = false; state.scope.launch { runCatching { state.api.post("/api/setup", obj("picks" to picks.toList(), "done" to true)) }; state.refresh() }; Unit }
    var p by remember { mutableStateOf(PRESETS[0]) }
    var base by remember { mutableStateOf(PRESETS[0].base) }
    var key by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(listOf<String>()) }
    var model by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    val (title, hint) = when (step) {
        1 -> word("setup.provider") to "Any OpenAI-compatible API works. The key stays on your PC."
        2 -> word("setup.picks") to "Pick as many as you like."
        else -> word("setup.voice") to "$PRODUCT speaks every reply. Change the voice any time in Settings."
    }
    Sheet(title, null, hint, small = "${word("setup.title")} · $step/3", footer = {
        if (step < 3) { Btn(word("setup.skip"), look = Look.PLAIN) { step++ }; Spacer(Modifier.weight(1f)) }
        when (step) {
            1 -> Btn("Continue", look = Look.MAIN, enabled = model.isNotBlank() && base.isNotBlank() && !work.busy) {
                work.act {
                    val made = state.api.post("/api/providers", obj("kind" to p.kind, "name" to p.name, "baseUrl" to base.trim(), "apiKey" to key.trim(), "model" to model.trim(), "toolCapable" to true))
                    state.api.put("/api/providers", obj("activeId" to (made.int("id") ?: made.obj("provider")?.int("id"))))
                    step = 2
                }
            }
            2 -> Btn("Continue", look = Look.MAIN) { step = 3 }
            else -> Btn(word("setup.done"), look = Look.MAIN) { finish() }
        }
    }) {
        when (step) {
            1 -> {
                Pick(p.kind, PRESETS.map { it.kind to it.name }, "Provider") { k -> p = PRESETS.first { it.kind == k }; base = p.base; found = listOf(); model = ""; status = "" }
                if (p.hint.isNotEmpty()) Hint(p.hint)
                Field(base, { base = it }, "Base URL", "https://…/v1")
                Field(key, { key = it }, "API key", "sk-…", secret = true)
                Btn(if (work.busy) "Testing…" else "Test", enabled = base.isNotBlank() && !work.busy) {
                    status = ""
                    work.act {
                        try {
                            found = state.api.post("/api/models", obj("baseUrl" to base.trim(), "apiKey" to key.trim(), "kind" to p.kind))["models"].names()
                            status = "Connected — ${found.size} models available."
                        } catch (e: ApiError) { status = e.message.orEmpty() }
                    }
                }
                if (status.isNotEmpty()) Hint(status)
                if (found.isNotEmpty()) Pick(model, listOf("" to "Pick a model").filter { model.isEmpty() } + found.map { it to it }, "Model") { model = it }
                else Field(model, { model = it }, "Model", "provider/model-id")
            }
            2 -> USES.forEach { (id, name) -> CheckLine(name, id in picks) { picks = if (it) picks + id else picks - id } }
            else -> {
                val player = remember { Player() }
                DisposableEffect(player) { onDispose { player.stop() } }
                Btn(if (work.busy) "Playing…" else "Play", Icons.Play, enabled = !work.busy) { work.act { player.play(state.api.bytes("/api/tts", obj("text" to "Good day, sir. All systems are online."))) } }
            }
        }
    }
}

/** The tools of an MCP server that ask first. An empty field means all of them. */
fun approvalList(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("*") }
