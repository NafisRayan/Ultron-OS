package app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

@Composable
fun ChatScreen(state: AppState, narrow: Boolean, modifier: Modifier) {
    var drawer by remember { mutableStateOf(false) }
    val docked = LocalWindow.current >= 1024.dp
    LaunchedEffect(docked, state.view) { drawer = false }
    val side by animateDpAsState(if (docked && state.sidebar) 324.dp else 0.dp, tween(300, easing = EASE))
    Row(modifier.background(C.canvas)) {
        if (docked && side > 0.dp) Box(Modifier.width(side).fillMaxHeight().clipToBounds()) {
            Row(Modifier.requiredWidth(324.dp).align(Alignment.CenterEnd).fillMaxHeight()) {
                History(state, Modifier.weight(1f).fillMaxHeight(), { state.sidebar = false }) {}
                Box(Modifier.width(1.dp).fillMaxHeight().background(C.soft))
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Header(state, narrow, docked) { if (docked) state.sidebar = true else drawer = true }
            Messages(state, Modifier.weight(1f).fillMaxWidth())
            Composer(state, Modifier.widthIn(max = if (LocalWindow.current >= 1024.dp) 816.dp else 800.dp).fillMaxWidth())
        }
    }
    AnimatedVisibility(drawer, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(C.shade).clickable(remember { MutableInteractionSource() }, null) { drawer = false })
    }
    AnimatedVisibility(drawer, enter = slideInHorizontally(tween(400, easing = EASE)) { -it }, exit = slideOutHorizontally(tween(300)) { -it }) {
        Box(Modifier.width(324.dp).fillMaxHeight().background(C.canvas)) { History(state, Modifier.fillMaxSize(), null) { drawer = false } }
    }
    OnBack(drawer) { drawer = false }
    if (!state.alone && state.view == View.CHAT) SetupWizard(state)
}

@Composable
private fun History(state: AppState, modifier: Modifier, hide: (() -> Unit)?, done: () -> Unit) {
    val chat = state.chat
    var query by remember { mutableStateOf("") }
    val all = remember(chat.history, chat.messages) { chat.sessions }
    val shown = if (query.isBlank()) all else all.filter { s -> s.messages.any { it.prose().contains(query.trim(), true) } }
    Column(modifier.safeDrawingPadding().padding(start = 15.dp, end = 15.dp, top = 24.dp, bottom = 76.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("New session", Icons.Plus, modifier = Modifier.weight(1f)) { chat.fresh(); done() }
            if (hide != null) IconBtn(Icons.Hide, "Hide sidebar", back = Color.Transparent, onClick = hide)
            else IconBtn(Icons.Close, "Close", onClick = done)
        }
        if (all.size > 7) { Spacer(Modifier.height(12.dp)); Field(query, { query = it }, placeholder = "Search chats") }
        Txt("Recent", Modifier.padding(start = 12.dp, top = 24.dp, bottom = 8.dp), T.small.copy(fontWeight = FontWeight.Medium), C.muted)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(shown, { it.id }) { s -> SessionRow(state, s) { chat.open(s); done() } }
            if (shown.isEmpty()) item { Hint(if (query.isBlank()) "No sessions yet" else "Nothing found", Modifier.padding(horizontal = 12.dp)) }
        }
    }
}

/** One chat in the list. The menu shows on hover; on a phone it is always there, and a swipe to the left deletes. */
@Composable
private fun SessionRow(state: AppState, s: Session, open: () -> Unit) {
    val scope = rememberCoroutineScope()
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    var menu by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val pull = remember { Animatable(0f) }
    val on = s.id == state.chat.sessionId
    val swipe = if (!onPhone) Modifier else Modifier.draggable(
        rememberDraggableState { d -> scope.launch { pull.snapTo((pull.value + d).coerceAtMost(0f)) } }, Orientation.Horizontal,
        onDragStopped = { if (pull.value < -180f) ask = true; pull.animateTo(0f, tween(250, easing = EASE)) },
    )
    Row(
        Modifier.fillMaxWidth().graphicsLayer { translationX = pull.value }.then(swipe).heightIn(min = 44.dp).clip(CircleShape)
            .background(if (on) C.raised else if (hover || menu) C.raised.copy(alpha = .6f) else Color.Transparent).hoverable(touch).clickable(touch, null, role = Role.Button, onClick = open).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Txt(s.title, Modifier.weight(1f), T.button, lines = 1)
        if (hover || menu || onPhone || LocalWindow.current < 1024.dp) Box {
            IconBtn(Icons.More, "Options for ${s.title}", size = 32.dp) { menu = true }
            Menu(menu, { menu = false }, listOf(
                MenuItem("Export .md", Icons.Download) { scope.launch { saveBytes(s.markdown().encodeToByteArray(), "chat", "md") } },
                MenuItem(word("action.delete"), Icons.Trash, bad = true) { ask = true },
            ))
        }
    }
    if (ask) Confirm("Delete this chat?", "Its messages are removed from this app and from the PC. This can't be undone.", word("action.delete"), { ask = false }) { state.chat.delete(s.messages.map { it.id }.toSet()) }
}

@Composable
private fun Header(state: AppState, narrow: Boolean, docked: Boolean, showList: () -> Unit) {
    var guide by remember { mutableStateOf(false) }
    val providers = rememberLoaded(state) { if (state.alone) obj() else state.api.get("/api/providers") }
    val list = providers.value?.objects("providers").orEmpty()
    Column(Modifier.fillMaxWidth().padding(horizontal = if (docked) 20.dp else 15.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!(docked && state.sidebar)) IconBtn(Icons.Menu, "Show chat history", onClick = showList)
            if (list.size > 1) Pick(providers.value?.int("activeId"), list.map { it.int("id") to it.str("name") }, modifier = Modifier.width(if (narrow) 112.dp else 160.dp), name = "Provider") { id ->
                providers.act { state.api.put("/api/providers", obj("activeId" to id)) }
            }
            Box(Modifier.weight(1f)) { ModelPicker(state, providers) }
            if (!state.alone) IconBtn(Icons.Help, word("guide.title")) { guide = true }
            if (!state.alone) IconBtn(if (state.sound) Icons.Speaker else Icons.Mute, if (state.sound) "Sound on: replies are spoken" else "Sound off: replies are text only") { state.toggleSound() }
        }
        if (narrow && !state.alone) ContextPicker(state)
    }
    if (guide) Guide(state) { guide = false }
}

@Composable
private fun ModelPicker(state: AppState, providers: Loaded<JsonMap>) {
    var open by remember { mutableStateOf(false) }
    val model = if (state.alone) state.link.aloneModel else providers.value?.obj("active")?.str("model").orEmpty()
    Box {
        Btn(model.substringAfterLast('/').ifEmpty { "Choose a model" }, tail = Icons.UpDown, modifier = Modifier.widthIn(max = 320.dp)) { if (state.alone) state.go(View.SETTINGS, "device") else open = true }
        Drop(open, { open = false }, 320.dp) { Models(state, providers, model) { open = false } }
    }
}

@Composable
private fun ColumnScope.Models(state: AppState, providers: Loaded<JsonMap>, now: String, close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val found = rememberLoaded(state, providers.value?.int("activeId")) { state.api.get("/api/models")["models"].names() }
    val pick = { m: String -> providers.act { state.api.patch("/api/models", obj("model" to m)) }; close() }
    Column(Modifier.width(320.dp).padding(horizontal = 6.dp), Arrangement.spacedBy(2.dp)) {
        Field(query, { query = it }, placeholder = "Search models…", modifier = Modifier.padding(bottom = 6.dp))
        val names = found.value
        val fit = names.orEmpty().filter { it.contains(query.trim(), true) }
        when {
            found.error.isNotEmpty() -> Hint("${found.error.trimEnd('.')}. Check the provider in Settings.", Modifier.padding(10.dp))
            names == null -> Skeleton()
            names.isEmpty() -> Hint("No models. Set the base URL and key in Settings.", Modifier.padding(10.dp))
            fit.isEmpty() && query.isBlank() -> Hint("No models match.", Modifier.padding(10.dp))
        }
        fit.take(80).forEach { m -> Option(m, m == now) { pick(m) } }
        // Some providers do not list every model that they have.
        if (query.isNotBlank() && query.trim() !in fit) Option("Use “${query.trim()}”", false) { pick(query.trim()) }
        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(C.line))
        Btn("Change provider in Settings", Icons.Settings, Look.PLAIN, modifier = Modifier.fillMaxWidth(), small = true, start = true) { close(); state.go(View.SETTINGS, "model") }
    }
}

@Composable
private fun Option(text: String, on: Boolean, action: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (hover) C.raised else Color.Transparent).clickable(touch, null, role = Role.Button, onClick = action).padding(10.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) { Box(Modifier.size(16.dp)) { if (on) Ico(Icons.Check) }; Txt(text, Modifier.weight(1f), lines = 2) }
}

/** Which project and which persona the next message uses. It shows only when there are any. */
@Composable
fun ContextPicker(state: AppState, modifier: Modifier = Modifier) {
    val chat = state.chat
    val projects = rememberLoaded(state) { state.api.get("/api/projects").objects("projects") }
    val personas = rememberLoaded(state) { state.api.get("/api/personas").objects("personas") }
    val a = projects.value.orEmpty()
    val b = personas.value.orEmpty()
    if (a.isEmpty() && b.isEmpty()) return
    Row(modifier, Arrangement.spacedBy(6.dp)) {
        if (a.isNotEmpty()) Pick(chat.projectId, listOf(null to word("chat.noProject")) + a.map { it.int("id") to it.str("name") }, modifier = Modifier.widthIn(max = 144.dp).weight(1f, false), small = true, name = word("chat.project")) { chat.projectId = it }
        if (b.isNotEmpty()) Pick(chat.personaId, listOf(null to PRODUCT) + b.map { it.int("id") to "${it.str("avatar")} ${it.str("name")}".trim() }, modifier = Modifier.widthIn(max = 144.dp).weight(1f, false), small = true, name = word("chat.persona")) { chat.personaId = it }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Messages(state: AppState, modifier: Modifier) {
    val chat = state.chat
    val list = rememberLazyListState()
    val last = chat.messages.lastOrNull()
    val untouched = chat.messages.none { it.isUser }
    val phone = LocalWindow.current < 640.dp
    // Follow the answer while it grows, unless the reader has scrolled up.
    val atEnd by remember { derivedStateOf { !list.canScrollForward } }
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(list.isScrollInProgress) { if (!list.isScrollInProgress) follow = atEnd || follow && !list.lastScrolledBackward }
    LaunchedEffect(chat.sessionId, chat.messages.size) { follow = true }
    LaunchedEffect(last, chat.followups, chat.error) { if (follow && !untouched) list.scrollToItem(list.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1, 0) }
    val row = Modifier.widthIn(max = 768.dp).fillMaxWidth()
    LazyColumn(
        modifier, list, PaddingValues(horizontal = if (LocalWindow.current >= 1024.dp) 24.dp else 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (chat.storageOff) item(key = "storage") { Box(row) { Notice("Storage is offline. Chat history is unavailable.") } }
        if (untouched) item(key = "title") { Box(row.padding(top = if (phone) 24.dp else 64.dp)) { PageTitle("Ask $PRODUCT anything") } }
        items(chat.messages, { it.id }) { m -> Box(row) { if (m.isUser) UserBubble(state, m) else Answer(state, m, m.id == last?.id) } }
        if (chat.streaming && last?.isUser == true) item(key = "wait") { Box(row) { LoadingTip() } }
        if (chat.error.isNotEmpty()) item(key = "error") { Box(row) { ErrorCard(state) } }
        if (chat.followups.isNotEmpty() && !chat.streaming) item(key = "next") {
            FlowRow(row, Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) { chat.followups.forEach { f -> Suggestion(f) { chat.send(f) } } }
        }
    }
}

@Composable
private fun Suggestion(text: String, action: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    Box(Modifier.press(touch, onClick = action).clip(RoundedCornerShape(20.dp)).background(if (hover) C.raised else C.card).heightIn(min = 36.dp).padding(14.dp, 10.dp), Alignment.CenterStart) { Txt(text, style = T.button) }
}

/** What went wrong. When the server knows a way out, there is a button for it. */
@Composable
private fun ErrorCard(state: AppState) {
    val chat = state.chat
    val tip = chat.advice
    if (tip == null) Notice(chat.error, buttons = if (chat.messages.any { it.isUser } && !chat.streaming) ({ Btn("Try again", small = true) { chat.regenerate() } }) else null) { chat.clearError() }
    else Notice(tip.str("title"), tip.str("body"), buttons = {
        val to = tip.obj("action")?.int("switchToProviderId")
        if (to != null) Btn(tip.obj("action")!!.str("label"), small = true) { chat.switchTo(to) } else Btn("Try again", small = true) { chat.regenerate() }
        Btn("Dismiss", look = Look.PLAIN, small = true) { chat.clearError() }
    })
}

private val TIPS = listOf(
    "Tip: say “remind me at 6pm to…” and $PRODUCT sets a reminder.", "Tip: Research mode runs multi-step cited searches.", "Tip: attach a PDF to ask about it.",
    "Tip: projects give chats their own instructions and documents.", "Tip: personas can have their own memory and voice.", "Tip: Data → Write improves, shortens or translates your text.",
    "Tip: Ctrl+K starts a new chat, Esc stops a reply.", "Tip: pair your phone from Control with a QR code.", "Tip: the gallery keeps every generated image — restyle any of them.",
    "Tip: scheduled agents can brief you every morning.",
)

@Composable
private fun LoadingTip() {
    var tip by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { delay(2000); tip = TIPS.random() }
    val glow by rememberInfiniteTransition().animateFloat(1f, .5f, infiniteRepeatable(tween(1000), RepeatMode.Reverse))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Hint(word("thinking.live"), Modifier.graphicsLayer { alpha = glow })
        if (tip.isNotEmpty()) Meta(tip)
    }
}
