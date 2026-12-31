package app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.*
import com.russhwolf.settings.Settings
import kotlinx.serialization.json.JsonObject
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

enum class View(val label: String) { TOOLS("Tools"), CHAT("Chat"), VOICE("Voice"), CONTROL("Control"), DATA("Data"), SETTINGS("Settings") }

@Stable
class AppState(val scope: CoroutineScope, store: Settings = Settings(), api: Api? = null) {
    val link = api?.link ?: Link(store)
    val api = api ?: Api(link)

    /** Goes up when the address or key changes, so every screen loads again. */
    var epoch by mutableStateOf(0); private set
    var view by mutableStateOf(View.TOOLS)
    var tab by mutableStateOf("")
    var message by mutableStateOf(""); private set
    var alone by mutableStateOf(link.alone); private set

    /** null: still checking. */
    var reached by mutableStateOf<Boolean?>(null); private set
    var reachError by mutableStateOf(""); private set
    var sound by mutableStateOf(link.sound); private set
    var speaking by mutableStateOf(false); private set

    private val pc = PcBrain(this.api)
    private val direct = DirectBrain(this.api)
    val chat = ChatState(scope, { if (alone) direct else pc }, this)

    /** The docked list of chats, on wide windows. */
    var sidebar by mutableStateOf(true)

    /** The full-screen list over the pictures of Tools. */
    var toolList by mutableStateOf(false)

    var messageBad by mutableStateOf(false); private set
    var undo by mutableStateOf<(() -> Unit)?>(null); private set
    private var toastJob: Job? = null
    fun toast(text: String, undo: (() -> Unit)? = null, bad: Boolean = false) {
        message = text; messageBad = bad; this.undo = undo
        toastJob?.cancel()
        toastJob = scope.launch { delay(if (undo == null) 4000 else 7000); clearToast() }
    }
    fun clearToast() { message = ""; undo = null }

    /** Reads providers, settings and lists again, without leaving the chat. */
    fun refresh() { epoch++ }

    fun go(to: View, tab: String = "") { view = to; this.tab = tab }

    fun connect() = scope.launch {
        reached = null
        if (alone) { reached = true } else try {
            api.get("/api/setup")
            reached = true
            runCatching { api.get("/api/settings") }.getOrNull()?.let { use(it.obj("settings") ?: it) }
        } catch (e: ApiError) {
            reached = false
            reachError = if (e.status == 403) "This device is not paired yet, or its key was removed on the PC." else e.message.orEmpty()
        }
        if (reached == true) { epoch++; chat.load() }
    }

    /** How the microphone in chat works: hold, tap, auto or handsfree. */
    var micMode by mutableStateOf("auto"); private set

    /** The settings on the PC that change this app itself. */
    fun use(settings: JsonObject) {
        language = settings.str("uiLanguage").takeIf { c -> LANGUAGES.any { it.first == c } } ?: "en"
        micMode = settings.str("micMode").ifEmpty { "auto" }
    }

    fun useAlone(on: Boolean) { link.alone = on; alone = on; chat.fresh(); connect() }
    fun toggleSound() { sound = !sound; link.sound = sound; if (!sound) stopSpeaking() }

    // --- speech: sentences are made one ahead, so there is no gap between them
    private val player = Player()
    private var voice: Job? = null
    private var sentences = Channel<String>(Channel.UNLIMITED)

    /** Set by the voice screen, which uses Ultron's own voice. */
    var ultronVoice = false

    fun say(text: String) {
        if (alone) return
        if (voice?.isActive != true) {
            sentences = Channel(Channel.UNLIMITED)
            val queue = sentences
            voice = scope.launch {
                speaking = true
                val ready = Channel<ByteArray>(1)
                val maker = launch {
                    try {
                        while (true) {
                            val next = withTimeoutOrNull(1500) { queue.receive() } ?: if (chat.streaming) continue else break
                            val path = if (ultronVoice) "/v1/ultron/speak" else "/api/tts"
                            ready.send(api.bytes(path, obj("text" to next.take(1500))))
                        }
                    } catch (e: ApiError) {
                        if (e.status != 503) toast("No sound: ${e.message}")
                    } finally { ready.close() }
                }
                try { for (wav in ready) player.play(wav) } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                    toast("This device could not play the sound.")
                } finally { maker.cancel(); player.stop(); speaking = false }
            }
        }
        sentences.trySend(text)
    }

    /** Waits until everything is said. */
    suspend fun finishSpeaking() { voice?.join() }
    fun stopSpeaking() { voice?.cancel(); player.stop() }
}

@Composable
fun App(state: AppState = rememberAppState()) = AppTheme {
    LaunchedEffect(Unit) {
        readPairing(Platform.openedLink())?.let { (address, key) -> if (key.isNotEmpty()) { state.link.address = address; state.link.key = key } }
        state.connect()
    }
    OnBack(state.view != View.TOOLS) { state.go(View.TOOLS) }
    val keys = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { keys.requestFocus() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(C.canvas).onPreviewKeyEvent { state.shortcut(it) }.focusRequester(keys).focusable()) {
        CompositionLocalProvider(LocalWindow provides maxWidth) {
            when (state.reached) {
                null -> Box(Modifier.fillMaxSize(), Alignment.Center) { Busy(28.dp) }
                false -> LinkScreen(state)
                true -> Shell(state)
            }
            Toast(state, Modifier.align(if (maxWidth < 640.dp) Alignment.BottomCenter else Alignment.BottomEnd))
        }
    }
}

/** Ctrl or Cmd with K starts a chat, with / goes to the message box. Escape stops an answer. */
private fun AppState.shortcut(e: KeyEvent): Boolean {
    if (e.type != KeyEventType.KeyDown || reached != true) return false
    val command = e.isCtrlPressed || e.isMetaPressed
    return when {
        command && e.key == Key.K -> { chat.fresh(); go(View.CHAT); chat.focus++; true }
        command && e.key == Key.Slash -> { go(View.CHAT); chat.focus++; true }
        e.key == Key.Escape && view == View.CHAT && chat.streaming -> { chat.stop(); true }
        e.key == Key.Escape && view == View.TOOLS && toolList -> { toolList = false; true }
        else -> false
    }
}

@Composable
fun rememberAppState(): AppState {
    val scope = rememberCoroutineScope()
    return remember { AppState(scope) }
}

/** Shown when the PC does not answer. */
@Composable
private fun LinkScreen(state: AppState) = Box(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp), Alignment.Center) {
    val local = Platform.device == Device.DESKTOP
    var address by remember { mutableStateOf(state.link.address.ifEmpty { if (local) state.link.base else "" }) }
    var key by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 460.dp), Arrangement.spacedBy(16.dp)) {
        Txt(PRODUCT, style = T.pageTitle(LocalWindow.current))
        Section(if (local) "Start the engine" else "Connect to your PC", if (local) "This window is the interface. The engine that does the work is not answering." else "Your PC does the work. This device reaches it through Tailscale.") {
            if (state.reachError.isNotEmpty() && (local || state.link.address.isNotEmpty() || Platform.device == Device.WEB)) Txt(state.reachError, color = C.warn)
            if (local) Hint("Start it with “Start Ultron.cmd” in the project folder, then press Connect.")
            else Hint("On the PC, open Control, then Phone. Paste the whole link here, or type the address and the key.")
            Field(address, { address = it; wrong = "" }, "Address or link", "https://my-pc.tail1234.ts.net")
            if (!local) Field(key, { key = it }, "Pairing key", if (state.link.key.isEmpty()) "" else "Saved. Leave empty to keep it.", secret = true)
            if (wrong.isNotEmpty()) Txt(wrong, color = C.bad)
            Btn("Connect", look = Look.MAIN) {
                val found = readPairing(address)
                if (found == null) wrong = "Use an https:// address. Plain http is only for this device itself."
                else {
                    // A key belongs to one PC: never send it to another address.
                    if (found.first != state.link.address && !local) state.link.key = ""
                    state.link.address = found.first
                    (found.second.ifEmpty { key }).trim().let { if (it.isNotEmpty()) state.link.key = it }
                    state.connect()
                }
            }
        }
        if (onPhone) Section("Without the PC", "Only chat, with your own free AI key. The key stays on this device.") {
            DirectFields(state)
            Btn("Chat without the PC") { state.useAlone(true); state.go(View.CHAT) }
        }
    }
}

/** The provider this device uses when the PC is away. */
@Composable
fun DirectFields(state: AppState) {
    val link = state.link
    var base by remember { mutableStateOf(link.aloneBase) }
    var model by remember { mutableStateOf(link.aloneModel) }
    var key by remember { mutableStateOf("") }
    Pick(PRESETS.firstOrNull { it.base == base }?.kind ?: "other", PRESETS.filter { it.kind != "ollama" }.map { it.kind to it.name }, "Provider") { k ->
        base = PRESETS.first { it.kind == k }.base; link.aloneBase = base
    }
    Field(base, { base = it; link.aloneBase = it.trim() }, "Address")
    Field(key, { key = it; link.aloneKey = it.trim() }, "API key", if (link.aloneKey.isEmpty()) "" else "Saved", secret = true)
    Field(model, { model = it; link.aloneModel = it.trim() }, "Model")
}

class Preset(val kind: String, val name: String, val base: String, val hint: String = "")

val PRESETS = listOf(
    Preset("groq", "Groq", "https://api.groq.com/openai/v1", "Free key: console.groq.com"),
    Preset("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "Free key: aistudio.google.com"),
    Preset("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "Has free models: openrouter.ai"),
    Preset("ollama", "Ollama (on the PC)", "http://localhost:11434/v1", "Free, runs on the PC. No key."),
    Preset("openai", "OpenAI", "https://api.openai.com/v1", "Paid"),
    Preset("other", "Other (OpenAI-compatible)", ""),
)
