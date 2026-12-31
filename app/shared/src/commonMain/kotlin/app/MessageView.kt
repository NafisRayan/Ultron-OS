package app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.*
import coil3.compose.AsyncImage
import com.mikepenz.markdown.m3.*
import io.github.vinceglb.filekit.*
import io.github.vinceglb.filekit.dialogs.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64

typealias JsonMap = JsonObject

/** Model lists come as text or as `{id}` objects. */
fun JsonElement?.names(): List<String> = (this as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull ?: (it as? JsonObject)?.str("id") }.orEmpty()

@Composable
fun Md(text: String, modifier: Modifier = Modifier) = SelectionContainer(modifier) {
    val type = T
    Markdown(
        text,
        colors = markdownColor(text = C.ink, codeBackground = C.card, inlineCodeBackground = C.raised, dividerColor = C.line, tableBackground = C.card),
        typography = markdownTypography(
            h1 = type.title, h2 = type.title.copy(fontSize = 19.sp), h3 = type.strong.copy(fontSize = 17.sp), h4 = type.strong, h5 = type.strong, h6 = type.strong,
            text = type.body, code = type.code, inlineCode = type.code, quote = type.body.copy(color = C.muted), paragraph = type.body, ordered = type.body, bullet = type.body, list = type.body,
        ),
    )
}

/** Small screens have no mouse to rest on a message, so its buttons always show there. */
@Composable
private fun alwaysShown() = onPhone || LocalWindow.current < 768.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserBubble(state: AppState, m: Message) {
    val chat = state.chat
    var edit by remember { mutableStateOf<String?>(null) }
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    var asked by remember { mutableStateOf(chat.editLast) }
    LaunchedEffect(chat.editLast) {
        if (chat.editLast > asked && chat.messages.lastOrNull { it.isUser }?.id == m.id) edit = m.prose()
        asked = chat.editLast
    }
    Column(Modifier.fillMaxWidth().hoverable(touch), Arrangement.spacedBy(4.dp), Alignment.End) {
        val files = m.parts.filter { it.isAttachment() }
        if (files.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            files.forEach { Badge(it.str("text").substringAfter("[Attached: ").substringBefore(']'), icon = Icons.Clip) }
        }
        m.parts.filter { it.isImage() }.forEach { DataImage(it.str("url"), Modifier.widthIn(max = 200.dp).clip(RoundedCornerShape(15.dp))) }
        val now = edit
        if (now != null) {
            val here = remember { FocusRequester() }
            val send = { if (now.isNotBlank() && !chat.streaming) { edit = null; chat.edit(m.id, now) } }
            LaunchedEffect(Unit) { runCatching { here.requestFocus() } }
            Column(Modifier.fillMaxWidth().focusRequester(here).onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) false else when {
                    it.key == Key.Escape -> { edit = null; chat.focus++; true }
                    it.key == Key.Enter && !it.isShiftPressed && !onPhone -> { send(); true }
                    else -> false
                }
            }, Arrangement.spacedBy(8.dp)) {
                Field(now, { edit = it }, lines = 3, name = "Edit message")
                Hint("Sending replaces this message and the replies after it.")
                Row(Modifier.align(Alignment.End), Arrangement.spacedBy(8.dp)) {
                    Btn("Cancel", small = true) { edit = null }
                    Btn("Send", look = Look.MAIN, small = true, enabled = now.isNotBlank() && !chat.streaming) { send() }
                }
            }
        } else BoxWithConstraints(Modifier.fillMaxWidth(), Alignment.CenterEnd) {
            val most = maxWidth * .85f
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (m.prose().isNotEmpty()) SelectionContainer { Box(Modifier.widthIn(max = most).clip(RoundedCornerShape(20.dp)).background(C.card).padding(15.dp, 10.dp)) { Txt(m.prose()) } }
                val seen by animateFloatAsState(if (hover || alwaysShown()) 1f else 0f, tween(200))
                Row(Modifier.graphicsLayer { alpha = seen }) {
                    CopyBtn(m.prose())
                    IconBtn(Icons.Edit, word("action.edit"), size = 32.dp, enabled = !chat.streaming) { edit = m.prose() }
                    IconBtn(Icons.Trash, word("action.delete"), size = 32.dp, enabled = !chat.streaming) { chat.delete(setOf(m.id)) }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
@Composable
fun CopyBtn(text: String) {
    val clipboard = LocalClipboardManager.current
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(done) { if (done) { kotlinx.coroutines.delay(1500); done = false } }
    IconBtn(if (done) Icons.Check else Icons.Copy, word("action.copy"), size = 32.dp) { clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)); done = true }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Answer(state: AppState, m: Message, last: Boolean) {
    val running = last && state.chat.streaming
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        val tools = m.parts.filter { it.str("type").startsWith("tool-") }
        if (tools.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { tools.forEach { ToolChip(it, running) } }
        val thoughts = m.parts.filter { it.str("type") == "reasoning" }
        if (thoughts.any { it.str("text").isNotBlank() }) Reasoning(m.id, thoughts.joinToString("\n\n") { it.str("text") }, running && thoughts.last().str("state") == "streaming")
        tools.filter { it.str("state") in ASKING }.forEach { Approval(state, it, last, m) }
        m.parts.filter { it.str("type") == "text" && it.str("text").isNotBlank() }.forEach { Md(it.str("text")) }
        if (running && m.parts.none { it.str("type") == "text" || it.str("type") == "reasoning" } && tools.none { it.str("state") == "input-available" }) Busy(14.dp)
        val sources = remember(m) { m.sources() }
        if (sources.isNotEmpty() && !running) Sources(sources)
        tools.filter { it.str("state") !in ASKING }.forEach { ToolResult(state, it) }
        if (!running && m.id != "greeting") Footer(state, m)
    }
}

private val ASKING = setOf("approval-requested", "approval-responded", "output-denied")

/** Which tool was used. A press shows what went in and what came out. */
@Composable
private fun ToolChip(p: JsonMap, running: Boolean) {
    var open by remember { mutableStateOf(false) }
    val name = p.str("type").removePrefix("tool-")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Badge(toolLabel(name), if (p.str("state") == "output-error") Mark.BAD else Mark.QUIET, busy = running && p.str("state") == "input-available", onClick = { open = !open })
        if (open) SelectionContainer {
            val text = "$name\n${p["input"] ?: ""}\n\n${p.str("errorText").ifEmpty { p["output"]?.toString().orEmpty() }}"
            Box(Modifier.widthIn(max = 640.dp).heightIn(max = 260.dp).clip(RoundedCornerShape(10.dp)).background(C.card).verticalScroll(rememberScrollState()).padding(15.dp)) { Txt(text.take(6000), style = T.code) }
        }
    }
}

/** How long each answer was thought about. Only known for answers that came in while this app was open. */
private val THOUGHT = mutableMapOf<String, Int>()

@Composable
private fun Reasoning(id: String, text: String, thinking: Boolean) {
    var open by remember { mutableStateOf(false) }
    val from = remember { now() }
    var watched by remember { mutableStateOf(false) }
    LaunchedEffect(thinking) { if (thinking) watched = true else if (watched) THOUGHT.getOrPut(id) { ((now() - from) / 1000).toInt().coerceAtLeast(1) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val label = when { thinking -> word("thinking.live"); THOUGHT[id] != null || watched -> word("thinking.label").replace("{s}", "${THOUGHT[id] ?: 1}"); else -> "Thoughts" }
        Btn(label, Icons.Brain, Look.PLAIN, small = true, tail = if (open) Icons.Down else Icons.Right) { open = !open }
        if (open) Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(2.dp).fillMaxHeight().background(C.line))
            SelectionContainer { Hint(text.trim(), Modifier.padding(start = 15.dp)) }
        }
    }
}

@Composable
private fun ToolResult(state: AppState, p: JsonMap) {
    val out = p.obj("output")
    when (p.str("state")) {
        "output-error" -> Txt("${toolLabel(p.str("type").removePrefix("tool-"))}: ${p.str("errorText")}", color = C.bad)
        "output-available" -> {
            readQuiz(out)?.let { QuizView(it) }
            out?.str("imageUrl")?.takeIf { it.isNotEmpty() }?.let { RemoteImage(state, it, Modifier.widthIn(max = 512.dp).clip(RoundedCornerShape(15.dp)), out.str("prompt")) }
            val clips = listOfNotNull(out?.str("videoUrl")?.takeIf { it.isNotEmpty() }) + out?.objects("completed").orEmpty().map { it.str("videoUrl") }
            clips.forEach { MediaButton(state, it, "Video") }
            out?.str("filmUrl")?.takeIf { it.isNotEmpty() }?.let { FilmView(state, it) }
            if (out != null && out.containsKey("error")) Hint(out.str("error"))
        }
    }
}

private const val APPROVAL_LIFE = 30 * 60_000L

/** What is about to happen, in full, with nothing done until you choose. After half an hour it can no longer be approved. */
@Composable
private fun Approval(state: AppState, p: JsonMap, last: Boolean, m: Message) {
    val made = m.meta.num("createdAt")?.toLong() ?: 0
    val asking = p.str("state") == "approval-requested"
    val expired = asking && (!last || made > 0 && now() - made > APPROVAL_LIFE)
    Section(word("approval.title"), p.str("type").removePrefix("tool-").replace('_', ' ')) {
        p.obj("input")?.forEach { (k, v) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Txt(k, Modifier.widthIn(min = 72.dp), T.row, C.muted)
                SelectionContainer(Modifier.weight(1f)) { Txt((v as? JsonPrimitive)?.contentOrNull ?: v.toString(), style = T.row) }
            }
        }
        val id = p.obj("approval")?.str("id").orEmpty()
        when {
            expired -> Hint(word("approval.expired"))
            asking -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn(word("approval.approve"), look = Look.MAIN, enabled = !state.chat.streaming) { state.chat.approve(id, true) }
                Btn(word("approval.deny"), enabled = !state.chat.streaming) { state.chat.approve(id, false) }
            }
            else -> Hint(word(if (p.str("state") == "output-denied" || p.obj("approval")?.flag("approved") == false) "approval.denied" else "approval.approved"))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sources(sources: List<Source>) {
    val uri = LocalUriHandler.current
    var all by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        sources.take(if (all) 40 else 3).forEach { s -> Badge(hostOf(s.url), Mark.OUTLINE) { uri.openUri(s.url) } }
        if (sources.size > 3 && !all) Badge("+${sources.size - 3}", Mark.OUTLINE) { all = true }
    }
}

@Composable
private fun Footer(state: AppState, m: Message) = Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    val chat = state.chat
    val scope = rememberCoroutineScope()
    val pen = rememberTextMeasurer()
    val type = T
    val g = m.meta.obj("gen")
    val facts = listOfNotNull(
        m.meta.str("personaName").ifEmpty { null }, g?.num("tokPerSec")?.takeIf { it > 0 }?.let { "$it tok/s" }, g?.int("ttftMs")?.let { "first word ${it / 10 / 100.0}s" },
        g?.int("outputTokens")?.takeIf { it > 0 }?.let { "$it tokens" }, g?.int("contextPct")?.let { "$it% context" }, g?.str("ranOn")?.ifEmpty { null },
    )
    if (facts.isNotEmpty()) Meta(facts.joinToString(" · "))
    val question = chat.messages.take(chat.messages.indexOfFirst { it.id == m.id }.coerceAtLeast(0)).lastOrNull { it.isUser }?.prose().orEmpty()
    Row(verticalAlignment = Alignment.CenterVertically) {
        val versions = m.meta.objects("versions").size
        if (versions > 1) {
            val at = m.meta.int("versionIndex") ?: 0
            IconBtn(Icons.Left, "Previous version", size = 32.dp, enabled = at > 0) { chat.showVersion(m.id, at - 1) }
            Meta("${at + 1}/$versions")
            IconBtn(Icons.Right, "Next version", size = 32.dp, enabled = at < versions - 1) { chat.showVersion(m.id, at + 1) }
        }
        CopyBtn(m.prose())
        if (!state.alone && m.prose().isNotEmpty()) IconBtn(if (state.speaking) Icons.Stop else Icons.Speaker, if (state.speaking) "Stop reading" else word("action.readAloud"), size = 32.dp) {
            if (state.speaking) state.stopSpeaking() else Sentences().let { s -> (s.add(m.prose()) + s.finish()).forEach(state::say) }
        }
        IconBtn(Icons.Refresh, word("action.regenerate"), size = 32.dp, enabled = !chat.streaming) { chat.regenerate(m.id) }
        Box {
            var menu by remember { mutableStateOf(false) }
            IconBtn(Icons.More, "More actions", size = 32.dp) { menu = true }
            Menu(menu, { menu = false }, listOfNotNull(
                MenuItem(word("action.share"), Icons.Share) { scope.launch { saveBytes(shareCard(question, m.prose(), pen, type), "jarvis-reply", "png") } },
                MenuItem(word("action.saveNote"), Icons.Note) {
                    scope.launch {
                        try { state.api.post("/api/data/notes", obj("title" to question.replace('\n', ' ').take(80).ifEmpty { "Note" }, "body" to m.prose())); state.toast("Saved to notes") } catch (e: ApiError) { state.toast(e.message.orEmpty(), bad = true) }
                    }
                }.takeIf { !state.alone },
                MenuItem(word("action.delete"), Icons.Trash, bad = true) { chat.delete(setOf(m.id)) },
            ))
        }
    }
}

@Composable
private fun QuizView(quiz: Quiz) = Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.card).padding(18.dp), Arrangement.spacedBy(12.dp)) {
    var at by remember(quiz) { mutableStateOf(0) }
    var picked by remember(quiz) { mutableStateOf<Int?>(null) }
    var score by remember(quiz) { mutableStateOf(0) }
    Txt(quiz.title, style = T.title)
    val q = quiz.questions.getOrNull(at)
    if (q == null) {
        Txt("$score of ${quiz.questions.size} right", style = T.strong)
        Btn("Play again", Icons.Refresh) { at = 0; score = 0; picked = null }
    } else {
        Hint("Question ${at + 1} of ${quiz.questions.size}")
        Txt(q.text, style = T.strong)
        q.options.forEachIndexed { i, o ->
            val color = when { picked == null -> C.raised; i == q.answer -> C.good.copy(alpha = .3f); i == picked -> C.bad.copy(alpha = .3f); else -> C.raised }
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(color).clickable(picked == null, role = Role.Button) { picked = i; if (i == q.answer) score++ }.padding(12.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) { Txt(o, Modifier.weight(1f)); if (picked != null && i == q.answer) Ico(Icons.Check, 16.dp, C.good) else if (picked == i) Ico(Icons.Close, 16.dp, C.bad) }
        }
        if (picked != null) { if (q.why.isNotBlank()) Hint(q.why); Btn(if (at < quiz.questions.lastIndex) "Next" else "See the result", look = Look.MAIN) { at++; picked = null } }
    }
}

@Composable
private fun FilmView(state: AppState, path: String) {
    val film = rememberLoaded(state, path) { state.api.get(path).obj("film") ?: obj() }
    Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.card).padding(18.dp), Arrangement.spacedBy(10.dp)) {
        Show(film) { f ->
            Txt(f.str("title").ifEmpty { "Film" }, style = T.title)
            Hint("${f.strings("clips").size} of ${f.objects("scenes").size} scenes are ready")
            f.strings("clips").forEachIndexed { i, c -> MediaButton(state, c, "Scene ${i + 1}") }
            Btn("Check again", Icons.Refresh) { film.act { } }
        }
    }
}

/** On the PC the clip opens in the browser. A phone has to send its key, so it saves the file instead. */
@Composable
private fun MediaButton(state: AppState, path: String, label: String) {
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    if (!onPhone && state.link.key.isEmpty()) Btn("Play $label", Icons.Play) { uri.openUri(state.link.base + path) }
    else Btn(if (busy) "Loading…" else "Save $label", Icons.Download, enabled = !busy) {
        scope.launch { busy = true; try { saveFile(state, path, label.lowercase().replace(' ', '-'), "mp4") } finally { busy = false } }
    }
}

suspend fun saveFile(state: AppState, path: String, name: String, extension: String) {
    try { saveBytes(state.api.bytes(path), name, extension); state.toast("Saved") } catch (e: ApiError) { state.toast(e.message.orEmpty()) }
}

private val IMAGES = LinkedHashMap<String, ByteArray>()

/** A picture from the PC. It is read with this device's key, which a plain image address could not carry. */
@Composable
fun RemoteImage(state: AppState, path: String, modifier: Modifier = Modifier, about: String = "", scale: ContentScale = ContentScale.Fit) {
    var bytes by remember(path) { mutableStateOf(IMAGES[path]) }
    var failed by remember(path) { mutableStateOf(false) }
    LaunchedEffect(path) {
        if (bytes == null) try {
            bytes = state.api.bytes(path).also { IMAGES[path] = it; if (IMAGES.size > 60) IMAGES.remove(IMAGES.keys.first()) }
        } catch (e: ApiError) { failed = true }
    }
    val b = bytes
    if (b != null) AsyncImage(b, about.ifEmpty { "Picture" }, modifier, contentScale = scale)
    else Box(modifier.defaultMinSize(120.dp, 120.dp).background(C.raised), Alignment.Center) { if (failed) Hint("The picture is gone.") else Busy() }
}

@Composable
fun DataImage(url: String, modifier: Modifier) {
    val bytes = remember(url) { runCatching { Base64.decode(url.substringAfter("base64,")) }.getOrNull() }
    if (bytes != null) AsyncImage(bytes, "Attached picture", modifier, contentScale = ContentScale.Crop)
}
