package app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import io.github.vinceglb.filekit.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.*
import kotlinx.serialization.json.JsonObject
import kotlin.io.encoding.Base64
import kotlin.math.*

/** One spoken conversation with Ultron, the engine that can also use the PC. */
@Stable
class Talk(private val state: AppState, private val scope: CoroutineScope) {
    var lines by mutableStateOf(listOf<JsonObject>()); private set
    var answer by mutableStateOf(""); private set
    var doing by mutableStateOf(""); private set
    var error by mutableStateOf("")
    var thinking by mutableStateOf(false); private set
    var handsFree by mutableStateOf(false)
    var photo by mutableStateOf<String?>(null)
    var listenAgain: () -> Unit = {}
    private val id = newId()
    private var job: Job? = null

    fun ask(text: String, spoken: Boolean) {
        if (text.isBlank()) return
        job?.cancel()
        state.stopSpeaking()
        state.ultronVoice = true
        error = ""; answer = ""; doing = ""; thinking = true
        lines = lines + obj("role" to "user", "content" to text.trim())
        val picture = photo
        photo = null
        job = scope.launch {
            val sentences = Sentences()
            val reader = FrameReader({ t ->
                answer += t
                doing = ""
                if (state.sound) sentences.add(t).forEach(state::say)
            }) { e ->
                when (e.str("type")) {
                    "tool" -> doing = if (e.str("phase") == "end") "" else toolLabel(e.str("name"))
                    "error" -> error = e.obj("detail")?.str("message").orEmpty().ifEmpty { "Something went wrong." }
                }
            }
            try {
                val body = obj("conversation_id" to id, "messages" to lines.takeLast(20), "events" to true, "spoken" to spoken)
                state.api.stream("/v1/ultron/reply/stream", if (picture == null) body else body.with("image" to picture)) { reader.add(it) }
                if (state.sound) sentences.finish().forEach(state::say)
            } catch (e: ApiError) {
                error = if (e.status == 404) "Ultron's engine is not running on the PC, only the chat part is." else e.message.orEmpty()
            } finally {
                thinking = false; doing = ""
                if (answer.isNotBlank()) lines = lines + obj("role" to "assistant", "content" to answer)
                answer = ""
            }
            state.finishSpeaking()
            if (handsFree && error.isEmpty()) listenAgain()
        }
    }

    fun stop() { handsFree = false; job?.cancel(); state.stopSpeaking() }
}

@Composable
fun VoiceScreen(state: AppState, narrow: Boolean, modifier: Modifier) {
    if (state.alone) return NeedsPc(state, "Voice", narrow, modifier)
    val scope = rememberCoroutineScope()
    val talk = remember { Talk(state, scope) }
    val mic = rememberMic(state) { talk.ask(it, spoken = true) }
    LaunchedEffect(mic) { mic.ultronEars = true; talk.listenAgain = { mic.start() } }
    DisposableEffect(talk) { onDispose { talk.stop(); state.ultronVoice = false } }
    var typed by remember { mutableStateOf("") }
    val pilot = rememberSwitch(state, "pilot")
    val camera = rememberFilePickerLauncher(type = FileKitType.Image) { file ->
        if (file != null) scope.launch { talk.photo = "data:image/jpeg;base64,${Base64.encode(shrink(file.readBytes()))}" }
    }
    val status = when {
        mic.recording -> "Listening"; mic.busy -> "Understanding"; talk.doing.isNotEmpty() -> talk.doing; talk.thinking && talk.answer.isEmpty() -> "Thinking"
        state.speaking -> "Speaking"; else -> "Press and speak"
    }
    Column(modifier.safeDrawingPadding().padding(horizontal = 15.dp).padding(bottom = if (narrow) 96.dp else 124.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
            Txt("Voice", Modifier.weight(1f).semantics { heading() }, T.title)
            Chip(if (pilot.on) "Pilot on" else "Pilot off", Icons.Bot, if (pilot.on) C.good else C.muted) { pilot.set(!pilot.on) }
            IconBtn(if (state.sound) Icons.Speaker else Icons.Mute, if (state.sound) "Turn the voice off" else "Turn the voice on", back = C.card) { state.toggleSound() }
        }
        if (pilot.on) Hint("Pilot can use the mouse and keyboard of the PC. Press Esc twice or move the mouse there to stop it.")
        Column(
            Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState(), reverseScrolling = true),
            Arrangement.spacedBy(14.dp, Alignment.Bottom),
        ) {
            talk.lines.takeLast(12).forEach { l ->
                if (l.str("role") == "user") Txt(l.str("content"), Modifier.fillMaxWidth(), T.body.copy(textAlign = TextAlign.End), C.muted) else Md(l.str("content"))
            }
            if (talk.answer.isNotEmpty()) Md(talk.answer)
        }
        val wrong = listOf(talk.error, mic.error, pilot.error).firstOrNull { it.isNotEmpty() }
        if (wrong != null) Txt(wrong, Modifier.padding(top = 8.dp), T.small, C.bad)
        Orb(
            if (mic.recording) mic.level else if (state.speaking) .5f else 0f, talk.thinking || mic.busy, if (narrow) 180.dp else 230.dp,
            if (mic.recording) "Stop listening" else if (state.speaking || talk.thinking) "Stop" else "Speak",
        ) { if (mic.recording) mic.finish() else if (state.speaking || talk.thinking) talk.stop() else mic.start() }
        Hint(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Row(Modifier.widthIn(max = 640.dp).padding(top = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            IconBtn(if (talk.photo == null) Icons.Camera else Icons.Check, "Show a picture", back = C.card) { camera.launch() }
            Field(typed, { typed = it }, placeholder = "Or type: open Calculator", modifier = Modifier.weight(1f))
            IconBtn(Icons.Send, "Send", back = C.ink, color = Color.Black, enabled = typed.isNotBlank()) { talk.ask(typed, spoken = false); typed = "" }
        }
        Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
            Chip(if (talk.handsFree) "Hands-free on" else "Hands-free off", Icons.Mic, if (talk.handsFree) C.good else C.muted) { talk.handsFree = !talk.handsFree; if (talk.handsFree) mic.start() }
            Chip("What's on my screen?", Icons.Eye) { talk.ask("What's on my screen?", spoken = false) }
        }
    }
}

/** A light that breathes, and moves with the voice. */
@Composable
private fun Orb(level: Float, busy: Boolean, size: Dp, label: String, onClick: () -> Unit) {
    val time by rememberInfiniteTransition().animateFloat(0f, 2 * PI.toFloat(), infiniteRepeatable(tween(if (busy) 2200 else 7000, easing = LinearEasing)))
    val loud by animateFloatAsState(level.coerceIn(0f, 1f), spring(stiffness = Spring.StiffnessMediumLow))
    Canvas(Modifier.padding(12.dp).size(size).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }) {
        val r = this.size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(C.violet.copy(alpha = .55f + loud * .4f), C.magenta.copy(alpha = .18f + loud * .3f), Color.Transparent), center, r * (.78f + loud * .22f)))
        for (ring in 0 until 14) {
            val path = Path()
            for (step in 0..72) {
                val a = step / 72f * 2 * PI.toFloat()
                val wave = sin(a * 3 + time + ring * .32f) * (.035f + loud * .11f) + cos(a * 5 - time * 2 + ring * .2f) * (.018f + loud * .06f)
                val d = r * (.46f + ring * .012f + wave)
                val p = center + Offset(cos(a) * d, sin(a) * d)
                if (step == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            drawPath(path, lerp(C.link, C.magenta, ring / 14f).copy(alpha = .55f), style = Stroke(1.4.dp.toPx()), blendMode = BlendMode.Screen)
        }
    }
}

/** An on/off state that Ultron keeps on the PC. */
@Stable
class Switch(private val state: AppState, private val scope: CoroutineScope, private val path: String, private val key: String) {
    var on by mutableStateOf(false)
    var error by mutableStateOf("")

    suspend fun load() { on = runCatching { state.api.get("/v1/ultron/events").flag(key) }.getOrDefault(false) }
    fun set(value: Boolean) {
        scope.launch {
            try {
                val r = state.api.post("$path?on=$value")
                on = r.flag("on"); error = ""
                r.str("say").takeIf { it.isNotEmpty() }?.let(state::toast)
            } catch (e: ApiError) { error = if (e.status == 404) "Ultron's engine is not running on the PC." else e.message.orEmpty() }
        }
    }
}

@Composable
fun rememberSwitch(state: AppState, name: String): Switch {
    val scope = rememberCoroutineScope()
    val s = remember(name) { Switch(state, scope, "/v1/ultron/$name", "${name}_on") }
    LaunchedEffect(s) { s.load() }
    return s
}

/** Ultron's own window has the live camera and the humanoid, which are not part of this app. */
@Composable
fun ClassicWindow(state: AppState) {
    val uri = LocalUriHandler.current
    if (!onPhone && state.link.key.isEmpty()) Btn("Camera and humanoid", Icons.Open) { uri.openUri("${state.link.base}/ultron") }
}

@Composable
fun NeedsPc(state: AppState, title: String, narrow: Boolean, modifier: Modifier) = Page(title, narrow, modifier, sections = listOf({
    Section("This needs your PC", "You are chatting without the PC. Connect to it to use this screen.") { Btn("Connect to the PC", look = Look.MAIN) { state.useAlone(false) } }
}))
