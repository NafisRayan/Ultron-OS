package app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.*
import io.github.vinceglb.filekit.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

@Composable
fun DataScreen(state: AppState, narrow: Boolean, modifier: Modifier) {
    if (state.alone) return NeedsPc(state, "Data", narrow, modifier)
    Page(
        "Data", narrow, modifier, space = 40.dp, foot = { Gallery(state) },
        sections = listOf(
            { Todos(state) }, { Notes(state) }, { Memories(state) }, { Reminders(state) }, { Events(state) }, { HistorySearch(state) },
            { Automations(state) }, { Inbox(state) }, { Write(state) }, { Films(state) }, { Checklist(state) },
        ),
    )
}

/** A field and its button on one line. Enter does the same as the button. */
@Composable
private fun AddLine(value: String, onChange: (String) -> Unit, hint: String, button: String = "Add", look: Look = Look.QUIET, add: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    val go = { if (value.isNotBlank()) add() }
    Field(value, onChange, placeholder = hint, modifier = Modifier.weight(1f), onEnter = go)
    Btn(button, look = look, enabled = value.isNotBlank(), onClick = go)
}

@Composable
private fun Todos(state: AppState) = Section("To-dos") {
    val list = rememberLoaded(state) { state.api.get("/api/data/todos").objects("todos") }
    var text by remember { mutableStateOf("") }
    Show(list) { items ->
        Rows(items, "No to-dos yet — add one below or ask $PRODUCT in chat.") { t ->
            val done = t.flag("done")
            DataRow(Modifier.clickable(role = Role.Checkbox) { list.act { state.api.patch("/api/data/todos", obj("id" to t.int("id"), "done" to !done)) } }, {
                DeleteBtn("Delete to-do") {
                    list.act("To-do deleted", {
                        val made = state.api.post("/api/data/todos", obj("text" to t.str("text"))).let { it.obj("todo") ?: it }
                        if (done) state.api.patch("/api/data/todos", obj("id" to made.int("id"), "done" to true))
                    }) { state.api.delete("/api/data/todos?id=${t.int("id")}") }
                }
            }) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckMark(done)
                    Txt(t.str("text"), style = T.row.copy(textDecoration = if (done) TextDecoration.LineThrough else null), color = if (done) C.muted else C.ink)
                }
            }
        }
    }
    AddLine(text, { text = it }, "New to-do…") { val t = text; text = ""; list.act { state.api.post("/api/data/todos", obj("text" to t)) } }
}

@Composable
private fun Notes(state: AppState) = Section("Notes") {
    val list = rememberLoaded(state) { state.api.get("/api/data/notes").objects("notes") }
    var open by remember { mutableStateOf<JsonMap?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    Show(list) { items ->
        Rows(items, "No notes yet.") { n ->
            DataRow(Modifier.clickable(role = Role.Button) { open = n }, {
                DeleteBtn("Delete note ${n.str("title")}") {
                    list.act("Note deleted", { state.api.post("/api/data/notes", obj("title" to n.str("title"), "body" to n.str("body"))) }) { state.api.delete("/api/data/notes?id=${n.int("id")}") }
                }
            }) { Txt(n.str("title"), style = T.row.copy(fontWeight = FontWeight.Medium)); if (n.str("body").isNotEmpty()) Txt(n.str("body"), style = T.small, color = C.muted, lines = 3) }
        }
    }
    Field(title, { title = it }, "Title", "Note title…")
    Field(body, { body = it }, "Body (optional)", "Write something…", lines = 3)
    Btn("Add note", enabled = title.isNotBlank()) { val n = obj("title" to title, "body" to body); title = ""; body = ""; list.act { state.api.post("/api/data/notes", n) } }
    open?.let { start ->
        var n by remember(start) { mutableStateOf(start) }
        Sheet("Note", { open = null }, footer = {
            Btn("Cancel") { open = null }
            Btn("Save", look = Look.MAIN, enabled = n.str("title").isNotBlank()) { open = null; list.act("Saved") { state.api.patch("/api/data/notes", n) } }
        }) { Field(n.str("title"), { n = n.with("title" to it) }, "Title"); Field(n.str("body"), { n = n.with("body" to it) }, "Body", lines = 8) }
    }
}

@Composable
private fun Memories(state: AppState) = Section("$PRODUCT's memory", "Facts $PRODUCT remembers about you across conversations. Forgotten memories stop influencing replies immediately.") {
    val list = rememberLoaded(state) { state.api.get("/api/data/memories").objects("memories") }
    var text by remember { mutableStateOf("") }
    Show(list) { items ->
        Rows(items, "No memories yet — tell $PRODUCT something about yourself, or add one below.") { m ->
            DataRow(tail = {
                DeleteBtn("Forget this memory", Icons.Close) {
                    list.act("Memory forgotten", { state.api.post("/api/data/memories", obj("content" to m.str("content"))) }) { state.api.delete("/api/data/memories?id=${m.int("id")}") }
                }
            }) {
                Txt(m.str("content"), style = T.row)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Badge(if (m.str("source") == "user") "Added by you" else "Learned by $PRODUCT"); Meta(showTime(m.str("createdAt")).take(10)) }
            }
        }
    }
    AddLine(text, { text = it }, "A fact about you…", "Remember") { val t = text; text = ""; list.act { state.api.post("/api/data/memories", obj("content" to t)) } }
}

@Composable
private fun TimeField(value: String, label: String, onChange: (String) -> Unit) = Field(value, onChange, label, "2026-12-31 09:00", help = if (readTime(value) == null) "Write the time like 2026-12-31 09:00." else "")

@Composable
private fun Reminders(state: AppState) = Section("Reminders") {
    val list = rememberLoaded(state) { state.api.get("/api/data/reminders").objects("reminders") }
    var text by remember { mutableStateOf("") }
    var time by remember { mutableStateOf(nextHour()) }
    Show(list) { items ->
        Rows(items, "No reminders yet.") { r ->
            DataRow(tail = {
                DeleteBtn("Delete reminder") { list.act("Reminder deleted", { state.api.post("/api/data/reminders", obj("text" to r.str("text"), "dueAt" to r.str("dueAt"))) }) { state.api.delete("/api/data/reminders?id=${r.int("id")}") } }
            }) { Txt(r.str("text"), style = T.row); Meta("Due ${showTime(r.str("dueAt"))}" + if (r.flag("fired")) " · fired" else "") }
        }
    }
    Field(text, { text = it }, "Remind me to", "Call the dentist…")
    TimeField(time, "When") { time = it }
    Btn("Set reminder", enabled = text.isNotBlank() && readTime(time) != null) { val r = obj("text" to text, "dueAt" to readTime(time)); text = ""; list.act { state.api.post("/api/data/reminders", r) } }
}

@Composable
private fun Events(state: AppState) = Section("Events", "Your calendar events (Google Calendar events appear via chat, not here).") {
    val list = rememberLoaded(state) { state.api.get("/api/data/events").objects("events") }
    var text by remember { mutableStateOf("") }
    var time by remember { mutableStateOf(nextHour()) }
    Show(list) { items ->
        Rows(items, "No events yet.") { e ->
            DataRow(tail = {
                DeleteBtn("Delete event ${e.str("title")}") { list.act("Event deleted", { state.api.post("/api/data/events", JsonMap(e - "id")) }) { state.api.delete("/api/data/events?id=${e.int("id")}") } }
            }) { Txt(e.str("title"), style = T.row); Meta(showTime(e.str("startAt"))) }
        }
    }
    Field(text, { text = it }, "Title", "Event title…")
    TimeField(time, "Starts") { time = it }
    Btn("Add event", enabled = text.isNotBlank() && readTime(time) != null) { val e = obj("title" to text, "startAt" to readTime(time)); text = ""; list.act { state.api.post("/api/data/events", e) } }
}

@Composable
private fun HistorySearch(state: AppState) = Section("Chat history", "Search past conversations, or download everything as Markdown or JSON.") {
    var query by remember { mutableStateOf("") }
    val found = rememberLoaded(state) { null as List<JsonMap>? }
    val scope = rememberCoroutineScope()
    AddLine(query, { query = it }, "Search past conversations…", "Search") {
        scope.launch { found.busy = true; try { found.value = state.api.get("/api/history/search?q=${encode(query.trim())}").objects("results"); found.error = "" } catch (e: ApiError) { found.error = e.message.orEmpty() } finally { found.busy = false } }
    }
    if (found.busy) Skeleton()
    if (found.error.isNotEmpty()) Txt(found.error, color = C.bad)
    found.value?.let { items ->
        Meta("${items.size} match${if (items.size == 1) "" else "es"}")
        Rows(items) { m ->
            DataRow {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Badge(if (m.str("role") == "user") "You" else PRODUCT); Meta(showTime(m.str("createdAt"))) }
                Txt(m.str("content"), style = T.row, lines = 4)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (kind in listOf("md", "json")) Btn("Export .$kind", Icons.Download, small = true) { scope.launch { saveFile(state, "/api/history/export?format=$kind", "chat-history", kind) } }
    }
}

@Composable
private fun Automations(state: AppState) = Section(
    "Automations", "If-then rules in plain words. $PRODUCT checks them at most once an hour, or right away when a webhook calls. Nothing is sent, posted or deleted without your approval.",
) {
    val list = rememberLoaded(state) { state.api.get("/api/data/automations").objects("rules") }
    val runs = rememberLoaded(state, list.value) { state.api.get("/api/data/automations/runs").objects("runs") }
    var name by remember { mutableStateOf("") }
    var whenText by remember { mutableStateOf("") }
    var thenText by remember { mutableStateOf("") }
    Show(list) { items ->
        if (items.isEmpty()) Hint("No automations yet.")
        items.forEach { a -> Rule(state, list, a) }
    }
    SubHeading("New automation")
    Field(name, { name = it }, "Name", "Pay AWS bills")
    Field(whenText, { whenText = it }, "When", "an email from AWS arrived")
    Field(thenText, { thenText = it }, "Then", "add a todo to pay the invoice")
    Btn("Create automation", enabled = name.isNotBlank() && whenText.isNotBlank() && thenText.isNotBlank()) {
        val rule = obj("name" to name, "whenText" to whenText, "thenText" to thenText)
        name = ""; whenText = ""; thenText = ""
        list.act("Automation created") { state.api.post("/api/data/automations", rule) }
    }
    SubHeading("Recent runs")
    Rows(runs.value.orEmpty().take(10), "No runs yet — runs appear here after a rule fires.") { r ->
        DataRow {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(if (r.flag("ok")) "OK" else "Failed", if (r.flag("ok")) Mark.QUIET else Mark.BAD); Txt(r.str("ruleName"), Modifier.weight(1f), T.row, lines = 1); Meta(showTime(r.str("createdAt")))
            }
            Meta(r.str("result").take(300))
        }
    }
}

@Composable
fun SubHeading(text: String) = Txt(text, Modifier.padding(top = 8.dp), T.large)

@Composable
private fun Rule(state: AppState, list: Loaded<List<JsonMap>>, a: JsonMap) = Column(
    Modifier.fillMaxWidth().border(1.dp, C.line, RoundedCornerShape(10.dp)).padding(15.dp), Arrangement.spacedBy(10.dp),
) {
    val id = a.int("id")
    val change = { key: String, v: Any? -> list.act { state.api.patch("/api/data/automations", obj("id" to id, key to v)) }; Unit }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(a.str("name"), Modifier.weight(1f), T.row.copy(fontWeight = FontWeight.Medium)); KnobBtn("Enable ${a.str("name")}", a.flag("enabled")) { change("enabled", it) }
    }
    for ((k, v) in listOf("When" to a.str("whenText"), "Then" to a.str("thenText"))) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Txt(k, Modifier.width(44.dp), T.row, C.muted); Txt(v, style = T.row) }
    var source by remember(a.str("triggerSource")) { mutableStateOf(a.str("triggerSource")) }
    Field(source, { source = it }, "Webhook trigger source", "e.g. github")
    if (source != a.str("triggerSource")) Btn("Save", small = true) { change("triggerSource", source.trim()) }
    if (a.str("lastResult").isNotEmpty()) Meta("Last: ${a.str("lastResult").take(200)}")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Meta(a.str("lastChecked").takeIf { it.isNotEmpty() }?.let { "Checked ${showTime(it)}" } ?: "Never checked", Modifier.weight(1f))
        Btn(if (list.busy) "Running…" else "Run now", small = true, enabled = !list.busy) { list.act { state.toast(state.api.post("/api/data/automations", obj("action" to "run", "id" to id)).str("result").ifEmpty { "Checked" }) } }
        ConfirmDelete(a.str("name")) { list.act("Automation deleted") { state.api.delete("/api/data/automations?id=$id") } }
    }
}

@Suppress("DEPRECATION")
@Composable
private fun Inbox(state: AppState) = Section(word("inbox.title"), "Send clipboard text, links or files between your paired devices. Items disappear after 24 hours.") {
    val list = rememberLoaded(state) { state.api.get("/api/inbox").objects("items") }
    val clipboard = LocalClipboardManager.current
    val uri = LocalUriHandler.current
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val pick = rememberFilePickerLauncher(type = FileKitType.File()) { f -> if (f != null) list.act { state.api.upload("/api/inbox", "file", Recording(f.readBytes(), f.name, mimeOf(f.name))); status = "Sent to your other devices." } }
    val send = { t: String -> list.act { state.api.post("/api/inbox", obj("text" to t)); status = "Sent to your other devices." }; Unit }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // A browser does not let a drawn page read the clipboard, so there you paste into the field.
        if (Platform.device != Device.WEB) Btn(word("inbox.send"), enabled = !list.busy) { val t = clipboard.getText()?.text.orEmpty(); if (t.isBlank()) status = "Clipboard is empty." else send(t) }
        Btn("Send file", Icons.Upload, enabled = !list.busy) { pick.launch() }
    }
    AddLine(text, { text = it }, "Text or a link…", "Send") { val t = text; text = ""; send(t) }
    if (status.isNotEmpty()) Hint(status)
    Show(list) { items ->
        Rows(items, "Inbox empty.") { i ->
            val id = i.int("id")
            val kind = i.str("kind")
            DataRow(tail = {
                if (kind == "url") IconBtn(Icons.Open, "Open", size = 36.dp, back = androidx.compose.ui.graphics.Color.Transparent) { uri.openUri(i.str("content")) }
                if (kind == "file" || kind == "image") IconBtn(Icons.Download, "Download", size = 36.dp, back = androidx.compose.ui.graphics.Color.Transparent) { scope.launch { saveFile(state, "/api/inbox/$id", i.str("name").substringBeforeLast('.'), i.str("name").substringAfterLast('.', "bin")) } } else CopyBtn(i.str("content"))
                DeleteBtn("Delete item") { list.act { state.api.delete("/api/inbox/$id") } }
            }) { Txt(i.str("name").ifEmpty { i.str("content") }, style = T.row, lines = 3); Meta(showTime(i.str("createdAt"))) }
        }
    }
}

private val MODES = listOf("improve" to "Improve", "fix_grammar" to "Fix grammar", "shorter" to "Shorter", "longer" to "Longer", "formal" to "Formal", "casual" to "Casual", "bullet_points" to "Bullet points", "translate" to "Translate")

@Composable
private fun Write(state: AppState) = Section(word("write.title")) {
    var text by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("improve") }
    var to by remember { mutableStateOf("English") }
    var result by remember { mutableStateOf<Pair<String, String>?>(null) }
    val work = rememberLoaded(state) { }
    Field(text, { text = it }, placeholder = word("write.placeholder"), lines = 7, name = "Text")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        Pick(mode, MODES, modifier = Modifier.weight(1f), name = "Mode") { mode = it }
        if (mode == "translate") Field(to, { to = it }, placeholder = "Target language", modifier = Modifier.weight(1f))
        Btn(if (work.busy) "Working…" else word("action.improve"), look = Look.MAIN, enabled = text.isNotBlank() && !work.busy && (mode != "translate" || to.isNotBlank())) {
            val before = text
            work.act { result = before to state.api.post("/api/writing", obj("text" to before, "mode" to if (mode == "translate") "translate:${to.trim()}" else mode)).str("result") }
        }
    }
    result?.let { (before, after) ->
        val words = remember(before, after) { if (mode == "translate") listOf(Word(after, 0)) else diffWords(before, after) }
        SelectionContainer {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(LocalLayer.current.control).padding(15.dp)) {
                androidx.compose.material3.Text(buildAnnotatedString {
                    words.forEach { w ->
                        when (w.change) {
                            0 -> append(w.text)
                            1 -> withStyle(SpanStyle(background = C.good.copy(alpha = .25f))) { append(w.text) }
                            else -> withStyle(SpanStyle(C.muted, textDecoration = TextDecoration.LineThrough)) { append(w.text) }
                        }
                    }
                }, style = T.body)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { CopyBtn(after); Btn("Use as input", small = true) { text = after; result = null } }
    }
}

/** [change]: 0 kept, 1 added, -1 removed. */
class Word(val text: String, val change: Int)

/** Which words were removed, added or kept, as in JARVIS. */
fun diffWords(before: String, after: String): List<Word> {
    val split = Regex("\\s+|\\S+")
    val a = split.findAll(before).map { it.value }.toList()
    val b = split.findAll(after).map { it.value }.toList()
    if (a.size.toLong() * b.size > 4_000_000) return listOf(Word(after, 1))
    val same = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.indices.reversed()) for (j in b.indices.reversed()) same[i][j] = if (a[i] == b[j]) same[i + 1][j + 1] + 1 else maxOf(same[i + 1][j], same[i][j + 1])
    val out = mutableListOf<Word>()
    var i = 0
    var j = 0
    while (i < a.size && j < b.size) when {
        a[i] == b[j] -> { out += Word(a[i++], 0); j++ }
        same[i + 1][j] >= same[i][j + 1] -> out += Word(a[i++], -1)
        else -> out += Word(b[j++], 1)
    }
    while (i < a.size) out += Word(a[i++], -1)
    while (j < b.size) out += Word(b[j++], 1)
    return out
}

@Composable
private fun Films(state: AppState) = Section("Films", "Ask for one in chat. Making video needs a provider that has a video model.") {
    val list = rememberLoaded(state) { state.api.get("/api/films").objects("films") }
    Show(list) { items -> Rows(items, "No films yet.") { f -> DataRow { Txt(f.str("title"), style = T.row); Meta("${f.strings("clips").size} of ${f.objects("scenes").size} scenes") } } }
}

/** The first steps, until all of them are done. */
@Composable
private fun Checklist(state: AppState) {
    val setup = rememberLoaded(state) { state.api.get("/api/setup") }
    val s = setup.value ?: return
    val part = s.int("progress") ?: 0
    if (part >= 100 || state.link.hideChecklist) return
    var gone by remember { mutableStateOf(false) }
    if (gone) return
    Spotlight(Tone.VIOLET, "Getting started", action = { IconBtn(Icons.Close, "Hide checklist", back = C.raised.copy(alpha = .8f)) { state.link.hideChecklist = true; gone = true } }) {
        Txt("$part% complete", style = T.group)
        Progress(part / 100f)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            s.objects("checklist").forEach { c ->
                val done = c.flag("done")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val ink = C.ink.copy(alpha = if (done) .7f else 1f)
                    Ico(if (done) Icons.RingCheck else Icons.Ring, 16.dp, ink)
                    Txt(c.str("label"), style = T.body.copy(textDecoration = if (done) TextDecoration.LineThrough else null), color = ink)
                }
            }
        }
    }
}

private val STYLES = listOf("" to "No style") + listOf("photo", "cinematic", "anime", "watercolor", "pixel", "line-art", "3d-render", "sketch").map { it to it.replace('-', ' ').replaceFirstChar(Char::uppercase) }

@Composable
private fun Gallery(state: AppState) {
    var pages by remember { mutableStateOf(1) }
    var open by remember { mutableStateOf<JsonMap?>(null) }
    val list = rememberLoaded(state, pages) {
        val all = mutableListOf<JsonMap>()
        var more = false
        for (p in 0 until pages) { val r = state.api.get("/api/images?page=$p"); all += r.objects("images"); more = r.flag("hasMore"); if (!more) break }
        all.toList() to more
    }
    // The old pictures stay while the next page loads.
    var shown by remember { mutableStateOf<Pair<List<JsonMap>, Boolean>?>(null) }
    LaunchedEffect(list.value) { list.value?.let { shown = it } }
    val now = shown
    if (now != null && now.first.isEmpty()) Spotlight(Tone.CORAL, "No images yet") { Txt("Ask $PRODUCT to draw something.") }
    else Section(word("gallery.title"), "Every image $PRODUCT generated. Open one to download, restyle or send it back to chat.") {
        if (now == null) Show(list) {} else {
            val across = if (LocalWindow.current >= 1024.dp) 6 else if (LocalWindow.current >= 640.dp) 4 else 3
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                now.first.chunked(across).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { i -> RemoteImage(state, "/api/images/${i.int("id")}", Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button) { open = i }, i.str("prompt"), ContentScale.Crop) }
                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (now.second) Btn(if (list.value == null) "Loading…" else "Load more") { pages++ }
        }
    }
    open?.let { i -> Picture(state, i, list, { open = it }) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Picture(state: AppState, i: JsonMap, list: Loaded<*>, show: (JsonMap?) -> Unit) {
    val path = "/api/images/${i.int("id")}"
    val scope = rememberCoroutineScope()
    var style by remember { mutableStateOf("cinematic") }
    var status by remember { mutableStateOf("") }
    var ask by remember { mutableStateOf(false) }
    Sheet("Image", { show(null) }, i.str("prompt"), 768.dp) {
        Box(Modifier.fillMaxWidth(), Alignment.Center) { RemoteImage(state, path, Modifier.heightIn(max = 480.dp).clip(RoundedCornerShape(15.dp)), i.str("prompt")) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pick(style, STYLES, modifier = Modifier.width(160.dp), name = "Style") { style = it }
            Btn(if (list.busy) "Restyling…" else "Restyle", enabled = !list.busy) {
                status = "Restyling…"
                list.act { try { state.api.post("/api/images", obj("prompt" to i.str("prompt"), "style" to style)).obj("image")?.let(show); status = "Done." } catch (e: ApiError) { status = e.message.orEmpty() } }
            }
            Btn("Download", Icons.Download) { scope.launch { saveFile(state, path, "image-${i.int("id")}", if ("svg" in i.str("mime")) "svg" else if ("jpeg" in i.str("mime")) "jpg" else "png") } }
            Btn("Use in chat") { state.chat.input = (state.chat.input + "\n![${i.str("prompt").take(80)}]($path)").trim(); show(null); state.go(View.CHAT); state.chat.focus++ }
            Btn("Delete", look = Look.DANGER) { ask = true }
        }
        if (status.isNotEmpty()) Hint(status)
    }
    if (ask) Confirm("Delete image?", "This image will be removed from your gallery.", "Delete", { ask = false }) { show(null); list.act("Image deleted") { state.api.delete("/api/images?id=${i.int("id")}") } }
}

fun size(bytes: Double?): String = (bytes ?: 0.0).let { b -> if (b >= 1048576) "${(b / 104857.6).toInt() / 10.0} MB" else if (b >= 1024) "${(b / 1024).toInt()} KB" else "${b.toInt()} B" }

/** Text for an address. */
fun encode(text: String) = text.encodeToByteArray().joinToString("") { b ->
    val c = b.toInt() and 0xFF
    if (c.toChar() in 'a'..'z' || c.toChar() in 'A'..'Z' || c.toChar() in '0'..'9') c.toChar().toString() else "%" + c.toString(16).uppercase().padStart(2, '0')
}
