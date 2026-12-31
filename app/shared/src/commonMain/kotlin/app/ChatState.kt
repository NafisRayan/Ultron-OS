package app

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
fun newId() = Uuid.random().toString()

class Attachment(val name: String, val block: String, val trimmed: Boolean = false)

/** Where answers come from: the PC, or (away from it) an AI provider called straight from this device. */
interface Brain {
    suspend fun reply(messages: List<Message>, options: JsonObject, onEvent: suspend (JsonObject) -> Unit)
    suspend fun load(): JsonObject
    suspend fun save(messages: List<Message>, known: List<String>)
    suspend fun followups(text: String): List<String>
    suspend fun greeting(): String
    val hasPc: Boolean
}

class PcBrain(private val api: Api) : Brain {
    override val hasPc = true

    override suspend fun reply(messages: List<Message>, options: JsonObject, onEvent: suspend (JsonObject) -> Unit) {
        val reader = SseReader(onEvent)
        api.stream("/api/chat", options.with("messages" to messages)) { reader.add(it) }
    }

    override suspend fun load() = api.get("/api/bootstrap")
    override suspend fun save(messages: List<Message>, known: List<String>) {
        api.patch("/api/chat", obj("messages" to messages, "knownIds" to known))
    }
    override suspend fun followups(text: String) = api.post("/api/followups", obj("reply" to text.take(200_000))).strings("suggestions")
    override suspend fun greeting() = api.get("/api/greeting?headlines=1&local=${localStamp()}").str("text")
}

@Stable
class ChatState(private val scope: CoroutineScope, private val brain: () -> Brain, private val app: AppState) {
    var messages by mutableStateOf(listOf<Message>()); private set
    var history by mutableStateOf(listOf<Message>()); private set
    var streaming by mutableStateOf(false); private set
    var error by mutableStateOf("")
    var followups by mutableStateOf(listOf<String>()); private set
    var queue by mutableStateOf(listOf<String>()); private set
    var input by mutableStateOf("")
    var research by mutableStateOf(false)
    var projectId by mutableStateOf<Int?>(null)
    var personaId by mutableStateOf<Int?>(null)
    var attachments by mutableStateOf(listOf<Attachment>())
    var image by mutableStateOf<String?>(null)
    var loaded by mutableStateOf(false); private set

    /** What the server suggests after a failed answer. */
    var advice by mutableStateOf<JsonObject?>(null)
    var storageOff by mutableStateOf(false); private set

    /** These go up to ask the message box for something: take the cursor, start listening, change the last message. */
    var focus by mutableStateOf(0)
    var talk by mutableStateOf(0)
    var editLast by mutableStateOf(0)

    /** A project or persona that was deleted is no longer chosen. */
    fun forget(kind: String, id: Int?) { if (kind == "project") { if (projectId == id) projectId = null } else if (personaId == id) personaId = null }

    private var job: Job? = null
    private var loading: Job? = null
    private var chatKey: String? = null
    private val known = LinkedHashSet<String>()

    /** Ids this view has held. A save may only remove these, never another session's messages. */
    private fun claim(list: List<Message>) {
        val key = list.firstOrNull { it.isUser }?.id
        if (key != chatKey) { known.clear(); chatKey = key }
        list.forEach { known += it.id }
    }

    fun load() {
        loading?.cancel()
        loading = scope.launch {
            try {
                val b = brain().load()
                val all = b.objects("messages")
                history = all
                if (messages.isEmpty() && all.isEmpty()) greet()
                loaded = true
                storageOff = b.flag("storageError")
            } catch (e: ApiError) { error = e.message.orEmpty() }
        }
    }

    private suspend fun greet() {
        val text = runCatching { brain().greeting() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        if (!text.isNullOrBlank() && messages.isEmpty()) {
            messages = listOf(obj("id" to "greeting", "role" to "assistant", "parts" to listOf(obj("type" to "text", "text" to text))))
            followups = if (brain().hasPc) listOf("Latest news", "My to-do list", "My schedule", "Check my email", "Quiz me", "Explore a topic") else emptyList()
        }
    }

    val sessions: List<Session> get() = sessions(merge(history, messages.filter { it.id != "greeting" }))
    val sessionId: String? get() = messages.firstOrNull { it.isUser }?.id

    fun send(text: String = input) {
        val words = text.trim()
        if (words.isEmpty() && image == null && attachments.isEmpty()) return
        input = ""
        if (streaming) { queue = queue + words; return }
        val parts = buildList {
            if (words.isNotEmpty()) add(obj("type" to "text", "text" to words))
            attachments.forEach { add(obj("type" to "text", "text" to it.block)) }
            image?.let { add(obj("type" to "file", "mediaType" to "image/jpeg", "url" to it)) }
        }
        attachments = emptyList()
        image = null
        ask(messages.filter { it.id != "greeting" } + obj("id" to newId(), "role" to "user", "parts" to parts))
    }

    fun unqueue(index: Int) { queue = queue.filterIndexed { i, _ -> i != index } }

    /** Sends the transcript. When the last message is an answer waiting for approvals, the reply goes on in it. */
    private fun ask(list: List<Message>, replaced: Message? = null) {
        app.stopSpeaking()
        error = ""
        advice = null
        followups = emptyList()
        val original = messages
        messages = list
        claim(list)
        streaming = true
        val goingOn = !list.last().isUser
        var answer = if (goingOn) list.last() else obj("id" to newId(), "role" to "assistant", "parts" to emptyList<Any>())
        val before = if (goingOn) list.dropLast(1) else list
        val sentences = Sentences()
        val aloud = app.link.sound
        job = scope.launch {
            var failed = false
            try {
                val options = obj(
                    "mode" to if (research) "research" else "chat", "projectId" to projectId, "personaId" to personaId,
                    "knownIds" to known.toList(), "clientDevice" to obj("userAgent" to "$PRODUCT ${Platform.device.name.lowercase()} app"),
                )
                brain().reply(list, options) { event ->
                    if (event.str("type") == "error") { failed = true; error = event.str("errorText").ifEmpty { "The answer stopped early." } }
                    answer = answer.apply(event)
                    messages = before + answer
                    if (aloud && event.str("type") == "text-delta") sentences.add(event.str("delta")).forEach(app::say)
                }
                if (aloud) sentences.finish().forEach(app::say)
            } catch (e: ApiError) {
                failed = true
                error = e.message.orEmpty()
                advice = e.advice
                // A model without eyes refuses the picture each time, so take pictures out for the next try.
                if (Regex("vision|image|multimodal", RegexOption.IGNORE_CASE).containsMatchIn(error)) {
                    messages = messages.map { m -> m.with("parts" to m.parts.filterNot { it.isImage() }) }
                }
            } finally {
                if (replaced != null && answer.parts.isNotEmpty()) {
                    answer = addVersion(replaced, answer)
                    messages = before + answer
                    // Everything that came after the old answer goes, as in JARVIS.
                    val gone = original.map { it.id }.toSet() - messages.map { it.id }.toSet()
                    history = history.filter { it.id !in gone }
                } else if (replaced != null) messages = original
                claim(messages)
                history = merge(history, messages)
                streaming = false
            }
            if (replaced != null || !brain().hasPc) save()
            if (!failed && !answer.parts.any { it.str("state") == "approval-requested" }) {
                val next = queue.firstOrNull()
                if (next != null) { queue = queue.drop(1); send(next) } else if (brain().hasPc) suggest(answer)
            }
        }
    }

    private fun suggest(answer: Message) = scope.launch {
        val text = answer.prose()
        val found = if (text.isEmpty()) emptyList() else runCatching { brain().followups(text) }.getOrDefault(emptyList())
        if (messages.lastOrNull()?.id == answer.id && !streaming) followups = found
    }

    fun stop() { job?.cancel(); app.stopSpeaking() }

    private suspend fun save() {
        try { brain().save(messages.filter { it.id != "greeting" }, known.toList()) }
        catch (e: ApiError) { error = "Not saved: ${e.message}" }
    }

    /** Asks again. An older answer can be asked again too: what followed it is then replaced. */
    fun regenerate(id: String? = messages.lastOrNull()?.id) {
        val at = messages.indexOfFirst { it.id == id }
        if (at < 0 || streaming) return
        if (messages[at].isUser) ask(messages.take(at + 1)) else if (at > 0) ask(messages.take(at), replaced = messages[at])
    }

    fun clearError() { error = ""; advice = null }

    /** Uses another provider and asks again. */
    fun switchTo(provider: Int) = scope.launch {
        try {
            app.api.put("/api/providers", obj("activeId" to provider))
            clearError()
            app.refresh()
            if (messages.isNotEmpty()) regenerate()
        } catch (e: ApiError) { error = e.message.orEmpty() }
    }

    fun showVersion(id: String, index: Int) {
        messages = messages.map { if (it.id == id) it.showVersion(index) else it }
        history = merge(history, messages)
        scope.launch { save() }
    }

    /** Asks again with other words. The message and everything after it are replaced. */
    fun edit(id: String, text: String) {
        val at = messages.indexOfFirst { it.id == id }
        if (at < 0 || streaming || text.isBlank()) return
        val kept = messages[at].parts.filter { it.str("type") != "text" || it.isAttachment() }
        val dropped = messages.drop(at).map { it.id }.toSet()
        history = history.filter { it.id !in dropped }
        val all = known.toList()
        ask(messages.take(at) + obj("id" to newId(), "role" to "user", "parts" to listOf(obj("type" to "text", "text" to text.trim())) + kept))
        known += all // so the server removes the replaced messages too
    }

    fun delete(ids: Set<String>) {
        if (streaming) return
        messages = messages.filter { it.id !in ids }
        history = history.filter { it.id !in ids }
        scope.launch {
            try {
                if (brain().hasPc) app.api.delete("/api/history", obj("ids" to ids.toList())) else save()
            } catch (e: ApiError) { error = "Not deleted: ${e.message}" }
        }
    }

    fun approve(approvalId: String, yes: Boolean) {
        if (streaming) return
        messages = messages.map { it.answerApproval(approvalId, yes) }
        if (messages.last().readyToContinue()) ask(messages)
    }

    fun fresh() {
        if (streaming) stop()
        messages = emptyList(); followups = emptyList(); clearError(); queue = emptyList()
    }

    fun open(s: Session) { if (streaming) stop(); messages = s.messages; claim(messages); followups = emptyList(); clearError() }

    /** Opens the chat with a tool's first words. */
    fun start(seed: String, deep: Boolean) { input = seed; research = deep }

    fun attach(file: Recording, keep: Boolean) = scope.launch {
        try {
            val r = app.api.upload("/api/attachments", "file", file, buildMap { if (keep) put("save", "1"); projectId?.let { put("projectId", "$it") } })
            attachments = attachments + Attachment(r.str("name"), r.str("block"), r.flag("truncated"))
        } catch (e: ApiError) { error = e.message.orEmpty() }
    }
}

fun now(): Long = Clock.System.now().toEpochMilliseconds()

/** One chat as Markdown. */
fun Session.markdown(): String = buildString {
    append("# ").append(title).append("\n")
    for (m in messages) if (m.prose().isNotEmpty()) append("\n**").append(if (m.isUser) "You" else m.meta.str("personaName").ifEmpty { PRODUCT }).append("**\n\n").append(m.prose()).append("\n")
}
