package app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import io.github.vinceglb.filekit.*
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.io.encoding.Base64
import kotlin.math.roundToInt

/** The box to write in, with everything that belongs to the next message. */
@Composable
fun Composer(state: AppState, modifier: Modifier) {
    val chat = state.chat
    val scope = rememberCoroutineScope()
    val window = LocalWindow.current
    val phone = window < 768.dp
    var menu by remember { mutableStateOf(false) }
    var keep by remember { mutableStateOf(false) }
    val pickImage = rememberFilePickerLauncher(type = FileKitType.Image) { file ->
        if (file != null) scope.launch {
            if (chat.image != null) { chat.error = "One image at a time — kept the first."; return@launch }
            try {
                val raw = file.readBytes()
                val small = shrink(raw)
                if (small.size > 6_000_000) chat.error = "That picture is too large. Use one under 6 MB."
                else chat.image = "data:${if (small === raw) mimeOf(file.name) else "image/jpeg"};base64,${Base64.encode(small)}"
            } catch (e: CancellationException) { throw e } catch (e: Exception) { chat.error = "That picture could not be read." }
        }
    }
    val pickFile = rememberFilePickerLauncher(type = FileKitType.File()) { file ->
        if (file != null) scope.launch { chat.attach(Recording(file.readBytes(), file.name, mimeOf(file.name)), keep) }
    }
    var spoken by remember { mutableStateOf(false) }
    val mic = rememberMic(state) { spoken = true; chat.send(it) }
    // Hands-free: after an answer to something spoken, listen again.
    LaunchedEffect(chat.streaming) {
        if (!chat.streaming && spoken) { spoken = false; if (state.micMode == "handsfree" && chat.error.isEmpty()) { state.finishSpeaking(); mic.start() } }
    }
    val field = remember { FocusRequester() }
    LaunchedEffect(chat.focus) { if (chat.focus > 0) runCatching { field.requestFocus() } }
    // “Let's Talk” opens this view and listens at once.
    var talked by remember { mutableStateOf(chat.talk) }
    LaunchedEffect(chat.talk) { if (chat.talk > talked) { talked = chat.talk; if (!state.alone) mic.start() } }
    val touch = remember { MutableInteractionSource() }
    val focus by touch.collectIsFocusedAsState()
    val edge by animateColorAsState(if (focus) C.link else Color.Transparent, tween(150))
    val shape = RoundedCornerShape(20.dp)
    val low = when { window < 640.dp -> 96.dp; window < 1024.dp -> 116.dp; state.sidebar -> 56.dp; else -> 120.dp }
    Column(modifier.padding(horizontal = if (window >= 1024.dp) 24.dp else 16.dp).padding(top = 8.dp, bottom = low), Arrangement.spacedBy(8.dp)) {
        if (chat.queue.isNotEmpty()) Wrapped { chat.queue.forEachIndexed { i, q -> Badge("$q · ${word("chat.queued")}") { chat.unqueue(i) } } }
        if (chat.attachments.isNotEmpty()) Wrapped { chat.attachments.forEach { a -> Badge(a.name + if (a.trimmed) " (trimmed)" else "", icon = Icons.Clip) { chat.attachments = chat.attachments - a } } }
        chat.image?.let { url ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { DataImage(url, Modifier.size(96.dp).clip(RoundedCornerShape(15.dp))); IconBtn(Icons.Close, "Remove image", size = 24.dp) { chat.image = null } }
        }
        if (mic.error.isNotEmpty()) Txt(mic.error, color = C.bad)
        Raised {
            Column(Modifier.fillMaxWidth().clip(shape).background(C.card).border(1.dp, edge, shape).padding(10.dp), Arrangement.spacedBy(4.dp)) {
                BasicTextField(
                    chat.input, { chat.input = it },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp, max = 180.dp).padding(horizontal = 10.dp, vertical = 6.dp).focusRequester(field).semantics { contentDescription = "Message" }.onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) false else when {
                            (it.key == Key.Enter || it.key == Key.NumPadEnter) && !it.isShiftPressed && !onPhone -> { chat.send(); true }
                            it.key == Key.DirectionUp && chat.input.isEmpty() && !chat.streaming && chat.messages.any { m -> m.isUser } -> { chat.editLast++; true }
                            else -> false
                        }
                    },
                    textStyle = T.body.copy(fontSize = if (onPhone) 16.sp else 15.sp), minLines = 2, cursorBrush = SolidColor(C.ink), interactionSource = touch,
                    decorationBox = { inner -> Box { if (chat.input.isEmpty()) Txt(if (mic.recording) "Listening…" else if (mic.busy) "Transcribing…" else "Type a message", color = C.muted); inner() } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val round = if (phone) 32.dp else 40.dp
                    if (!state.alone) Tabs(listOf(false to "Chat", true to "Research"), chat.research, tight = phone) { chat.research = it }
                    Box {
                        IconBtn(Icons.Clip, word("attach.file"), size = round, back = Color.Transparent) { menu = true }
                        Menu(menu, { menu = false }, buildList {
                            add(MenuItem("Attach picture", Icons.Image) { pickImage.launch() })
                            if (!state.alone) {
                                add(MenuItem(word("attach.file"), Icons.Clip) { keep = false; pickFile.launch() })
                                add(MenuItem(word("attach.save"), Icons.Data) { keep = true; pickFile.launch() })
                            }
                        })
                    }
                    if (!phone && !state.alone) ContextPicker(state, Modifier.weight(1f, false))
                    Spacer(Modifier.weight(1f))
                    if (!state.alone) { Generation(state, round); MicButton(mic, round, state.micMode == "hold") }
                    if (chat.streaming && chat.input.isBlank()) IconBtn(Icons.Stop, "Stop generating", size = round, back = C.ink, color = Color.Black) { chat.stop() }
                    else IconBtn(Icons.Send, "Send", size = round, back = C.ink, color = Color.Black, enabled = chat.input.isNotBlank() || chat.image != null || chat.attachments.isNotEmpty()) { chat.send() }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Wrapped(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

private class Dial(val key: String, val label: String, val range: ClosedFloatingPointRange<Float>, val step: Float, val normal: Float)

private val DIALS = listOf(Dial("temperature", "Temperature", 0f..2f, .05f, .7f), Dial("topP", "Top-p", 0f..1f, .05f, 1f), Dial("maxOutputTokens", "Max output tokens", 64f..8192f, 64f, 2048f))

/** How freely the model writes, and how much. It belongs to the provider in use. */
@Composable
private fun Generation(state: AppState, size: Dp) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconBtn(Icons.Sliders, "Generation settings", size = size, back = Color.Transparent) { open = true }
        Drop(open, { open = false }) {
            val providers = rememberLoaded(state) { state.api.get("/api/providers") }
            Column(Modifier.width(288.dp).padding(20.dp, 12.dp), Arrangement.spacedBy(16.dp)) {
                Show(providers) { all ->
                    val active = all.objects("providers").firstOrNull { it.int("id") == all.int("activeId") }
                    if (active == null) { Hint("Add a provider profile in Settings to tune generation."); return@Show }
                    val saved = active.obj("params") ?: obj()
                    val save = { p: JsonMap -> providers.act { state.api.patch("/api/providers", obj("id" to active.int("id"), "params" to p)) }; Unit }
                    DIALS.forEach { d -> DialRow(d, saved.num(d.key)?.toFloat()) { v -> save(saved.with(d.key to if (d.step >= 1) v.roundToInt() else (v * 100).roundToInt() / 100.0)) } }
                    Btn("Reset to defaults", small = true, enabled = DIALS.any { it.key in saved }) { save(JsonMap(saved.filterKeys { k -> DIALS.none { it.key == k } })) }
                }
            }
        }
    }
}

@Composable
private fun DialRow(d: Dial, saved: Float?, save: (Float) -> Unit) {
    var now by remember(saved) { mutableStateOf(saved) }
    fun show(v: Float) = if (d.step >= 1) "${v.roundToInt()}" else "${(v * 100).roundToInt() / 100.0}"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row { Box(Modifier.weight(1f)) { Label(d.label) }; Meta(now?.let(::show) ?: "Default") }
        Dragger(now ?: d.normal, d.range, d.step, d.label, { now = ((it / d.step).roundToInt() * d.step).coerceIn(d.range) }) { now?.let(save) }
    }
}

/** A thin line with a white knob. Drag or press it, or use the arrow keys. */
@Composable
fun Dragger(value: Float, range: ClosedFloatingPointRange<Float>, step: Float, name: String, onChange: (Float) -> Unit, onDone: () -> Unit) {
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl // in Arabic the line starts at the right
    val part = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(24.dp).semantics {
            contentDescription = name
            progressBarRangeInfo = ProgressBarRangeInfo(value, range)
            setProgress { change(it.coerceIn(range)); done(); true }
        }.onKeyEvent {
            val right = if (mirrored) -1 else 1
            val way = when (it.key) { Key.DirectionUp -> 1; Key.DirectionDown -> -1; Key.DirectionRight -> right; Key.DirectionLeft -> -right; else -> 0 }
            if (way == 0) return@onKeyEvent false
            if (it.type == KeyEventType.KeyDown) change((value + way * step).coerceIn(range)) else done()
            true
        }.focusable().pointerInput(range, mirrored) {
            fun at(x: Float) = change(range.start + (if (mirrored) 1 - x / size.width else x / size.width).coerceIn(0f, 1f) * (range.endInclusive - range.start))
            awaitEachGesture {
                val down = awaitFirstDown()
                at(down.position.x)
                horizontalDrag(down.id) { at(it.position.x); it.consume() }
                done()
            }
        },
        Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(C.hover)) { Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(C.ink)) }
        Box(Modifier.offset(x = (maxWidth - 20.dp) * part).size(20.dp).clip(CircleShape).background(C.ink))
    }
}

/** Quiet when idle, white while it listens. */
@Composable
fun MicButton(mic: Mic, size: Dp = 40.dp, hold: Boolean = false) = if (mic.busy) Box(Modifier.size(size), Alignment.Center) { Busy() } else IconBtn(
    if (mic.recording) Icons.Stop else Icons.Mic, if (mic.recording) "Stop listening" else if (hold) "Hold to talk" else "Dictate", size = size,
    modifier = if (!hold) Modifier else Modifier.pointerInput(mic) {
        awaitEachGesture {
            awaitFirstDown(false, PointerEventPass.Initial)
            mic.start()
            waitForUpOrCancellation(PointerEventPass.Initial)?.consume()
            mic.release()
        }
    },
    back = if (mic.recording) C.ink else LocalLayer.current.control, color = if (mic.recording) Color.Black else C.ink,
) { mic.toggle() }

fun mimeOf(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
    "png" -> "image/png"; "jpg", "jpeg" -> "image/jpeg"; "webp" -> "image/webp"; "gif" -> "image/gif"; "pdf" -> "application/pdf"
    "md" -> "text/markdown"; "csv" -> "text/csv"; "json" -> "application/json"; "txt" -> "text/plain"; else -> "application/octet-stream"
}
