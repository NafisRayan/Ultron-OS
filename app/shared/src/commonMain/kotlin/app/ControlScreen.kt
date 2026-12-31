package app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.qrose.rememberQrCodePainter
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** Ultron's own controls. Agents and connections answer only on the PC itself. */
@Composable
fun ControlScreen(state: AppState, narrow: Boolean, modifier: Modifier) {
    if (state.alone) return NeedsPc(state, "Control", narrow, modifier)
    val onPc = state.link.key.isEmpty()
    val tabs = listOf("pc" to "PC") + (if (onPc) listOf("agents" to "Agents", "connections" to "Connections", "phone" to "Phone") else emptyList()) + listOf("safety" to "Safety", "dashboard" to "Dashboard")
    val tab = tabs.firstOrNull { it.first == state.tab }?.first ?: "pc"
    Page(
        "Control", narrow, modifier, { Tabs(tabs, tab) { state.go(View.CONTROL, it) } },
        sections = when (tab) {
            "agents" -> listOf({ Agents(state) }, { Approvals(state) })
            "connections" -> listOf({ Connections(state) })
            "phone" -> listOf({ Phone(state) })
            "safety" -> listOf({ Owner(state) }, { VoiceId(state) }, { Actions(state) }, { BugBounty(state) })
            "dashboard" -> listOf({ Machine(state) }, { Apps(state) }, { if (onPc) Savings(state) else Unit }, { SelfDev(state) })
            else -> listOf({ Switches(state) }, { EngineTools(state) }, {
                if (!onPc) Section("Only on the PC") { Hint("Agents, connections and phone pairing open only on the PC itself, not on a paired device.") }
            })
        },
    )
}

/** Shows engine data, and one clear sentence when only the chat part of the server runs. */
@Composable
private fun <V : Any> Engine(state: Loaded<V>, content: @Composable (V) -> Unit) {
    if (state.error.isNotEmpty() && state.value == null && ("404" in state.error || state.error == "Not Found" || state.error == "not found")) Hint("Ultron's engine is not running on the PC, only the chat part is.") else Show(state, content)
}

@Composable
private fun Switches(state: AppState) = Section("Now") {
    val pilot = rememberSwitch(state, "pilot")
    val scope = rememberCoroutineScope()
    val adhd = rememberLoaded(state) { state.api.get("/v1/ultron/accessibility").flag("adhd") }
    val look = rememberLoaded(state) { state.api.get("/v1/ultron/events").str("look") }
    Toggle("Pilot", pilot.on, "Uses the mouse and keyboard of the PC. Stop it with Esc twice or by moving the mouse. It asks before it sends, posts, buys or deletes.") { pilot.set(it) }
    Engine(adhd) { on -> Toggle("Short answers", on, "Steps one at a time, for easier focus.") { v -> adhd.act { state.api.post("/v1/ultron/accessibility", obj("adhd" to v)) } } }
    Engine(look) { l ->
        Txt("Look of the classic window", style = T.small)
        Tabs(listOf(false to "Orb", true to "Humanoid"), l == "sentinel") { v -> look.act { state.api.post("/v1/ultron/sentinel?on=$v") } }
    }
    pilot.error.takeIf { it.isNotEmpty() }?.let { Txt(it, style = T.small, color = C.bad) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Btn("Talk", Icons.Mic, Look.MAIN) { state.go(View.VOICE) }
        ClassicWindow(state)
        Btn("Check the engine", Icons.Refresh) { scope.launch { try { state.toast(state.api.get("/v1/ultron/health").toString().take(300)) } catch (e: ApiError) { state.toast(e.message.orEmpty()) } } }
    }
}

@Composable
private fun EngineTools(state: AppState) = Section("What Ultron may use", "A tool that is off is never offered to the AI.") {
    val list = rememberLoaded(state) { state.api.send(io.ktor.http.HttpMethod.Get, "/v1/ultron/tools").let { (it as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty() } }
    var open by remember { mutableStateOf("") }
    Engine(list) { all ->
        all.groupBy { it.str("group") }.forEach { (group, tools) ->
            Line(group, "${tools.count { it.flag("on") }} of ${tools.size} on", { open = if (open == group) "" else group }) { Ico(if (open == group) Icons.Down else Icons.Right, 14.dp, C.muted) }
            if (open == group) tools.forEach { t ->
                Toggle(t.str("name").replace('_', ' ').replaceFirstChar(Char::uppercase), t.flag("on"), t.str("description").take(160)) { on -> list.act { state.api.post("/v1/ultron/tools", obj("name" to t.str("name"), "on" to on)) } }
            }
        }
    }
}

@Composable
private fun Approvals(state: AppState) = Section("Waiting for your approval") {
    val list = rememberLoaded(state) { state.api.get("/v1/approvals/pending").objects("actions") }
    LaunchedEffect(list) { while (true) { delay(5000); list.load() } }
    Engine(list) { items ->
        if (items.isEmpty()) Hint("Nothing is waiting.")
        items.forEach { a ->
            Txt(a.str("description"), style = T.strong)
            a["payload"]?.let { Txt(it.toString().take(1200), style = T.code) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Approve", look = Look.MAIN) { list.act { state.api.post("/v1/approvals/${a.str("id")}/approve") } }
                Btn("Deny") { list.act { state.api.post("/v1/approvals/${a.str("id")}/deny") } }
            }
        }
    }
}

@Composable
private fun Agents(state: AppState) = Section("Agents", "They work in the background on the PC. Anything risky waits for your approval.") {
    val list = rememberLoaded(state) { state.api.get("/v1/managed-agents").objects("agents") }
    val templates = rememberLoaded(state) { state.api.get("/v1/templates").objects("templates") }
    var name by remember { mutableStateOf("") }
    var template by remember { mutableStateOf("") }
    var job by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<JsonMap?>(null) }
    Field(name, { name = it }, "New agent", "Name")
    Pick(template, listOf("" to "No template") + templates.value.orEmpty().map { it.str("id") to it.str("name") }) { template = it }
    Field(job, { job = it }, placeholder = "What should it do?", lines = 2)
    Btn("Create", Icons.Plus, enabled = name.isNotBlank() && !list.busy) {
        list.act("Created") {
            state.api.post("/v1/managed-agents", obj("name" to name, "config" to (if (job.isBlank()) emptyMap() else mapOf("instruction" to job)), "template_id" to template.ifEmpty { null }))
            name = ""; job = ""
        }
    }
    Engine(list) { items ->
        if (items.isEmpty()) Hint("No agents yet.")
        items.forEach { a ->
            val path = "/v1/managed-agents/${a.str("id")}"
            val status = a.str("status")
            Line(a.str("name"), status.replace('_', ' '), { open = a }) {
                when (status) {
                    "paused" -> IconBtn(Icons.Play, "Resume") { list.act { state.api.post("$path/resume") } }
                    "error", "needs_attention" -> IconBtn(Icons.Refresh, "Recover") { list.act { state.api.post("$path/recover") } }
                    else -> { IconBtn(Icons.Play, "Run now") { list.act("Started") { state.api.post("$path/run") } }; IconBtn(Icons.Pause, "Pause") { list.act { state.api.post("$path/pause") } } }
                }
                ConfirmDelete(a.str("name")) { list.act { state.api.delete(path) } }
            }
        }
    }
    open?.let { AgentSheet(state, it) { open = null } }
}

@Composable
private fun AgentSheet(state: AppState, a: JsonMap, close: () -> Unit) = Sheet(a.str("name"), close) {
    val path = "/v1/managed-agents/${a.str("id")}"
    val messages = rememberLoaded(state, path) { state.api.get("$path/messages").objects("messages") }
    val tasks = rememberLoaded(state, path) { state.api.get("$path/tasks").objects("tasks") }
    val channels = rememberLoaded(state, path) { state.api.get("$path/channels").let { it.objects("bindings") + it.objects("channels") } }
    var text by remember { mutableStateOf("") }
    LaunchedEffect(messages) { while (true) { delay(4000); messages.load() } }
    Show(messages) { all -> all.sortedBy { it.num("created_at") ?: 0.0 }.takeLast(20).forEach { m -> Hint(if (m.str("direction") == "user_to_agent") "You" else a.str("name")); Md(m.str("content")) } }
    Field(text, { text = it }, placeholder = "Tell it something")
    Btn("Send", Icons.Send, Look.MAIN, text.isNotBlank()) { val t = text; text = ""; messages.act { state.api.post("$path/messages", obj("content" to t, "mode" to "immediate")) } }
    Show(tasks) { all -> if (all.isNotEmpty()) Txt("Tasks", style = T.strong); all.forEach { Line(it.str("description"), it.str("status")) } }
    Show(channels) { all -> if (all.isNotEmpty()) Txt("Channels", style = T.strong); all.forEach { Line(it.str("channel_type")) } }
}

@Composable
private fun Connections(state: AppState) = Section("Connections", "Gmail, Telegram, calendars and other services. Keys stay on the PC.") {
    val list = rememberLoaded(state) { state.api.get("/v1/connectors").objects("connectors") }
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    Field(query, { query = it }, placeholder = "Search")
    Engine(list) { all ->
        all.filter { it.str("display_name").contains(query.trim(), true) }.sortedByDescending { it.flag("connected") }.forEach { c ->
            Line(c.str("display_name"), if (c.flag("connected")) "Connected" else "", { open = c.str("connector_id") }) { Ico(if (c.flag("connected")) Icons.Check else Icons.Right, 14.dp, if (c.flag("connected")) C.good else C.muted) }
        }
    }
    open?.let { id -> ConnectSheet(state, id) { open = null; list.act { } } }
}

@Composable
private fun ConnectSheet(state: AppState, id: String, close: () -> Unit) = Sheet("Connection", close) {
    val path = "/v1/connectors/$id"
    val detail = rememberLoaded(state, id) { state.api.get(path) }
    val uri = LocalUriHandler.current
    var v by remember { mutableStateOf(obj()) }
    val field = @Composable { key: String, label: String, secret: Boolean -> Field(v.str(key), { v = v.with(key to it) }, label, secret = secret) }
    Show(detail) { d ->
        Txt(d.str("display_name"), style = T.title)
        if (d.flag("connected")) {
            Txt("Connected", color = C.good)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Read new items", Icons.Refresh, enabled = !detail.busy) { detail.act("Started") { state.api.post("$path/sync") } }
                Btn("Disconnect", Icons.Trash, Look.DANGER) { detail.act { state.api.post("$path/disconnect") } }
            }
        } else {
            val setup = d.obj("oauth_setup")
            if (setup != null) {
                Hint(setup.str("setup_hint"))
                if (setup.str("setup_url").startsWith("https://")) Btn("Open the provider's page", Icons.Open) { uri.openUri(setup.str("setup_url")) }
                if (setup.flag("has_credentials")) Btn("Sign in", look = Look.MAIN) { uri.openUri("${state.link.base}$path/oauth/start") }
                else field("token", "client_id:client_secret", true)
            }
            when (d.str("auth_type")) {
                "filesystem" -> field("path", "Folder on the PC", false)
                "oauth" -> if (id.startsWith("gmail")) { Hint("Or use a Gmail app password, which needs no setup at Google."); field("email", "Email", false); field("password", "App password", true) }
                "local" -> Unit
                else -> { field("token", "Key or token", true); if (id == "imap") { field("email", "Email", false); field("password", "Password", true); field("host", "Server", false) } }
            }
            Btn(if (detail.busy) "Connecting…" else "Connect", look = Look.MAIN, enabled = !detail.busy) {
                detail.act { val r = state.api.post("$path/connect", JsonObject(v.filterValues { (it as? JsonPrimitive)?.content?.isNotBlank() == true })); v = obj(); state.toast(r.str("message").ifEmpty { r.str("status").ifEmpty { "Saved" } }) }
            }
        }
    }
}

@Composable
private fun Phone(state: AppState) = Section("Phone and other devices", "They reach this PC through Tailscale, which is free. Nothing is opened to the internet.") {
    val paired = rememberLoaded(state) { state.api.get("/v1/ultron/phone").flag("paired") }
    var made by remember { mutableStateOf<JsonMap?>(null) }
    val uri = LocalUriHandler.current
    Engine(paired) { on ->
        Txt(if (on) "A device is paired." else "No device is paired.")
        if (on) Hint("A new code stops the old one, on every device.")
        Btn(if (on) "Make a new code" else "Pair a device", Icons.Phone, Look.MAIN) { paired.act { made = state.api.post("/v1/ultron/phone") } }
        if (on) Btn("Unpair all devices", Icons.Trash, Look.DANGER) { made = null; paired.act { state.api.delete("/v1/ultron/phone") } }
    }
    made?.let { m ->
        val address = m.str("address")
        val link = m.obj("link") ?: obj()
        when {
            address.isEmpty() -> { Hint("Install Tailscale on the PC and on the phone, and sign in to the same account on both. Then make a code again."); Btn("Open tailscale.com", Icons.Open) { uri.openUri("https://tailscale.com/download") } }
            link.str("state") == "allow" -> { Hint("Tailscale asks you to allow HTTPS for this PC, once. Then make a code again."); if (link.str("url").startsWith("https://")) Btn("Open Tailscale", Icons.Open) { uri.openUri(link.str("url")) } }
            link.str("state") == "taken" -> Hint("Another program already uses Tailscale's HTTPS address on this PC. Free it, then make a code again.")
            else -> {
                val full = "https://$address/#pair=${m.str("key").encodeURLParameter()}"
                Box(Modifier.clip(RoundedCornerShape(15.dp)).background(Color.White).padding(14.dp)) { Image(rememberQrCodePainter(full), "Pairing code", Modifier.size(200.dp)) }
                Hint("Scan it with the phone's camera to open $PRODUCT in the browser. In the app, copy the link and paste it. Whoever has this link can use $PRODUCT, so show it to nobody.")
                Row(verticalAlignment = Alignment.CenterVertically) { Hint("https://$address", Modifier.weight(1f)); CopyBtn(full) }
                if (link.str("state") == "manual") Hint("Tailscale could not be set up by itself. Run this on the PC: tailscale serve --bg ${m.int("port") ?: 8000}")
            }
        }
    }
}

@Composable
private fun Owner(state: AppState) = Section("Owner lock", "While it is on, only this app, and your voice if Voice ID is set, can give orders to Ultron.") {
    val locked = rememberLoaded(state) { state.api.get("/v1/ultron/owner").flag("locked") }
    Engine(locked) { on ->
        Toggle("Locked", on) { v ->
            locked.act {
                if (v) state.link.ownerKey = state.api.post("/v1/ultron/owner").str("key") else { state.api.delete("/v1/ultron/owner"); state.link.ownerKey = "" }
            }
        }
    }
}

@Composable
private fun VoiceId(state: AppState) = Section("Voice ID", "Ultron learns your voice and ignores others. The recording is not kept, only a print of it on the PC.") {
    val data = rememberLoaded(state) { state.api.get("/v1/ultron/voice") }
    val clips = remember { mutableStateListOf<Recording>() }
    val recorder = remember { Recorder() }
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(false) }
    MicrophonePermission()
    Engine(data) { d ->
        val lines = d.strings("lines")
        if (d.flag("enrolled")) { Txt("Your voice is known.", color = C.good); Btn("Forget my voice", Icons.Trash, Look.DANGER) { data.act { state.api.delete("/v1/ultron/voice") } } }
        else if (clips.size < lines.size.coerceAtLeast(3)) {
            Hint("Read this aloud (${clips.size + 1} of ${lines.size.coerceAtLeast(3)}):")
            Txt(lines.getOrElse(clips.size) { "This is my voice, and I am the owner of this computer." }, style = T.strong)
            Btn(if (on) "Done" else "Record", if (on) Icons.Stop else Icons.Mic, Look.MAIN) {
                scope.launch {
                    try { if (on) { recorder.stop()?.let(clips::add); on = false } else { recorder.start { }; on = true } } catch (e: CancellationException) { throw e } catch (e: Throwable) { on = false; state.toast(e.message ?: "The microphone did not start.") }
                }
            }
        } else Btn(if (data.busy) "Learning…" else "Learn my voice", look = Look.MAIN, enabled = !data.busy) { data.act("Learned") { try { state.api.upload("/v1/ultron/voice", clips.mapIndexed { i, c -> "clip$i" to c }) } finally { clips.clear() } } }
    }
}

@Composable
private fun Actions(state: AppState) = Section("What Ultron did") {
    val list = rememberLoaded(state) { state.api.get("/v1/ultron/actions?limit=40").objects("actions") }
    Engine(list) { items ->
        if (items.isEmpty()) Hint("Nothing yet.")
        items.forEach { a -> Line(a.str("action").ifEmpty { a.str("tool").ifEmpty { a.str("name") } }.replace('_', ' '), listOf(a.str("ts").ifEmpty { a.str("time") }, a.str("detail").ifEmpty { a.str("result") }.take(160)).filter { it.isNotBlank() }.joinToString(", ")) }
    }
}

@Composable
private fun BugBounty(state: AppState) = Section("Bug bounty scanner", "Scans websites. Use it only where you have written permission.") {
    val data = rememberLoaded(state) { state.api.get("/v1/ultron/bugbounty") }
    Engine(data) { d -> Hint(if (d.flag("disabled")) "Off. Set ULTRON_ENABLE_BUGBOUNTY=1 on the PC to allow it." else if (d["active"] is JsonObject) d["active"].toString().take(600) else "On, with no scan running.") }
}

@Composable
private fun Machine(state: AppState) = Section("This PC") {
    val data = rememberLoaded(state) { state.api.get("/v1/ultron/stats") }
    val brain = rememberLoaded(state) { state.api.get("/v1/ultron/brain") }
    LaunchedEffect(data) { while (true) { delay(3000); data.load() } }
    Engine(data) { s ->
        Meter("Processor", s.num("cpu") ?: 0.0, "${s.num("cpu")?.toInt()}%")
        val total = s.num("ram_total") ?: 0.0
        Meter("Memory", if (total > 0) (s.num("ram_used") ?: 0.0) / total * 100 else 0.0, "${s.num("ram_used")} of $total GB")
        s.obj("gpu")?.let { g -> Meter(g.str("name").ifEmpty { "Graphics" }, g.num("util") ?: 0.0, "${g.num("util")?.toInt()}%") }
        Line("Thinks with", listOf(s.str("model"), brain.value?.str("mode").orEmpty()).filter { it.isNotEmpty() }.joinToString(", "))
        s.int("reply_ms")?.takeIf { it > 0 }?.let { Line("Last answer took", "$it ms") }
    }
}

@Composable
private fun Apps(state: AppState) = Section("Time in apps", "Counted on the PC, and kept there.") {
    var day by remember { mutableStateOf("today") }
    val data = rememberLoaded(state, day) { state.api.get("/v1/ultron/apps?day=$day") }
    Tabs(listOf("today" to "Today", "yesterday" to "Yesterday"), day) { day = it }
    Engine(data) { d ->
        Txt("${d.int("total_minutes") ?: 0} minutes", style = T.strong)
        val apps = d.objects("apps")
        val top = apps.maxOfOrNull { it.num("minutes") ?: 0.0 } ?: 0.0
        apps.forEach { a -> Meter(a.str("app"), if (top > 0) (a.num("minutes") ?: 0.0) / top * 100 else 0.0, "${a.num("minutes")} min") }
    }
}

@Composable
private fun Savings(state: AppState) = Section("Energy and cost of agents") {
    val data = rememberLoaded(state) { state.api.get("/v1/savings") }
    val energy = rememberLoaded(state) { state.api.get("/v1/telemetry/energy") }
    val traces = rememberLoaded(state) { state.api.get("/v1/traces?limit=10").objects("traces") }
    Engine(data) { s ->
        Line("Calls", "${s.int("total_calls") ?: 0}, ${s.int("total_tokens") ?: 0} tokens")
        s.objects("per_provider").forEach { p -> Line(p.str("label").ifEmpty { p.str("provider") }, "would have cost $" + ((p.num("total_cost") ?: 0.0) * 100).toInt() / 100.0) }
    }
    energy.value?.num("total_energy_j")?.let { Line("Energy", "${(it / 36).toInt() / 100.0} Wh") }
    traces.value?.takeIf { it.isNotEmpty() }?.let { t -> Txt("Latest runs", style = T.strong); t.forEach { Line(it.str("query").ifEmpty { it.str("agent") }.take(80), it.str("outcome")) } }
}

@Composable
private fun SelfDev(state: AppState) = Section("Self-improvement", "Ultron can plan changes to its own code. It applies one only after you say so.") {
    val data = rememberLoaded(state) { state.api.get("/v1/ultron/selfdev") }
    Engine(data) { d -> if (d.str("state").isEmpty()) Hint("Nothing is planned.") else { Line(d.str("request"), d.str("state")); if (d.str("plan").isNotEmpty()) Md(d.str("plan")) } }
}

@Composable
fun Meter(label: String, percent: Double, text: String) = Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
    Row { Txt(label, Modifier.weight(1f), T.small, lines = 1); Hint(text) }
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(C.raised)) {
        Box(Modifier.fillMaxWidth((percent / 100).toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(if (percent > 90) C.warn else C.ink))
    }
}

/** A small bar chart with the first and last day named. */
@Composable
fun Bars(items: List<Pair<String, Double>>) {
    val top = items.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: return
    Row(Modifier.fillMaxWidth().height(80.dp), Arrangement.spacedBy(3.dp), Alignment.Bottom) {
        items.forEach { (_, n) -> Box(Modifier.weight(1f, fill = false).widthIn(max = 24.dp).fillMaxWidth().fillMaxHeight((n / top).toFloat().coerceIn(.03f, 1f)).clip(RoundedCornerShape(3.dp)).background(C.ink)) }
    }
    Row { Hint(items.first().first, Modifier.weight(1f)); if (items.size > 1) Hint(items.last().first) }
}
