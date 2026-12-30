package app

import kotlinx.serialization.json.*

/* Chat messages, in the shape the server stores: {id, role, parts, metadata}. No screen code here. */

typealias Message = JsonObject

val Message.id get() = str("id")
val Message.isUser get() = str("role") == "user"
val Message.parts get() = objects("parts")
val Message.meta get() = obj("metadata") ?: JsonObject(emptyMap())

fun JsonObject.isAttachment() = str("type") == "text" && str("text").startsWith("[Attached: ")
fun JsonObject.isImage() = str("type") == "file" && str("mediaType").startsWith("image/")

/** What the person or the assistant wrote, without attached files. */
fun Message.prose(): String = parts.filter { it.str("type") == "text" && !it.isAttachment() }.joinToString("\n\n") { it.str("text") }.trim()

private fun Message.changePart(match: (JsonObject) -> Boolean, change: (JsonObject) -> JsonObject): Message {
    val at = parts.indexOfLast(match)
    return if (at < 0) this else with("parts" to parts.mapIndexed { i, p -> if (i == at) change(p) else p })
}

/** Applies one event of the reply stream. */
fun Message.apply(event: JsonObject): Message {
    val type = event.str("type")
    fun tool(change: (JsonObject) -> JsonObject) = changePart({ it.str("toolCallId") == event.str("toolCallId") }, change)
    fun append(kind: String) = changePart({ it.str("type") == kind }) { it.with("text" to it.str("text") + event.str("delta")) }
    return when (type) {
        "start" -> with("id" to event.str("messageId").ifEmpty { id }, "metadata" to JsonObject(meta + (event.obj("messageMetadata") ?: emptyMap())))
        "finish" -> with("metadata" to JsonObject(meta + (event.obj("messageMetadata") ?: emptyMap())))
        "start-step" -> with("parts" to parts + obj("type" to "step-start"))
        "text-start", "reasoning-start" -> with("parts" to parts + obj("type" to type.substringBefore('-'), "text" to "", "state" to "streaming"))
        "text-delta" -> append("text")
        "reasoning-delta" -> append("reasoning")
        "text-end", "reasoning-end" -> changePart({ it.str("type") == type.substringBefore('-') }) { it.with("state" to "done") }
        "tool-input-available" -> {
            val part = JsonObject(
                obj("type" to "tool-${event.str("toolName")}", "toolCallId" to event.str("toolCallId"), "state" to "input-available", "input" to event["input"]) +
                    (event["providerMetadata"]?.let { mapOf("callProviderMetadata" to it) } ?: emptyMap()),
            )
            if (parts.any { it.str("toolCallId") == event.str("toolCallId") }) tool { JsonObject(it + part) } else with("parts" to parts + part)
        }
        "tool-approval-request" -> tool { it.with("state" to "approval-requested", "approval" to obj("id" to event.str("approvalId"))) }
        "tool-output-available" -> tool { it.with("state" to "output-available", "output" to event["output"]) }
        "tool-output-error" -> tool { it.with("state" to "output-error", "errorText" to event.str("errorText")) }
        "tool-output-denied" -> tool { it.with("state" to "output-denied") }
        else -> this
    }
}

fun Message.answerApproval(approvalId: String, approved: Boolean): Message =
    changePart({ it.obj("approval")?.str("id") == approvalId }) {
        it.with("state" to "approval-responded", "approval" to obj("id" to approvalId, "approved" to approved))
    }

/** True when every question has an answer, so the reply can go on. */
fun Message.readyToContinue(): Boolean =
    parts.any { it.str("state") == "approval-responded" } && parts.none { it.str("state") == "approval-requested" }

class Session(val title: String, val messages: List<Message>) { val id get() = messages.first().id }

/** Each question starts an entry in the history list, newest first (as in JARVIS). */
fun sessions(all: List<Message>): List<Session> {
    val out = mutableListOf<MutableList<Message>>()
    for (m in all) {
        if (m.isUser) out.add(mutableListOf())
        out.lastOrNull()?.add(m)
    }
    return out.map { Session(it.first().prose().replace('\n', ' ').take(60).ifEmpty { "Attachment" }, it) }.reversed()
}

fun merge(history: List<Message>, now: List<Message>): List<Message> {
    val byId = now.associateBy { it.id }
    val known = history.map { it.id }.toSet()
    return history.map { byId[it.id] ?: it } + now.filter { it.id !in known }
}

/** Keeps the old answer beside the new one after "Regenerate". */
fun addVersion(old: Message, new: Message): Message {
    fun meta(m: Message) = JsonObject(m.meta.filterKeys { it == "gen" || it == "personaName" })
    val before = old.meta.objects("versions").ifEmpty { listOf(obj("parts" to old.parts, "metadata" to meta(old))) }
    val versions = before + obj("parts" to new.parts, "metadata" to meta(new))
    return new.with("metadata" to new.meta.with("versions" to versions, "versionIndex" to versions.lastIndex))
}

fun Message.showVersion(index: Int): Message {
    val versions = meta.objects("versions")
    val v = versions.getOrNull(index) ?: return this
    val shared = JsonObject(meta + (v.obj("metadata") ?: emptyMap()))
    return with("parts" to v.objects("parts"), "metadata" to shared.with("versions" to versions, "versionIndex" to index))
}

class Quiz(val title: String, val questions: List<Question>)
class Question(val text: String, val options: List<String>, val answer: Int, val why: String)

fun readQuiz(output: JsonObject?): Quiz? {
    val q = output?.obj("quiz") ?: return null
    val questions = q.objects("questions").mapNotNull {
        val options = it.strings("options")
        val answer = it.int("answerIndex") ?: return@mapNotNull null
        if (answer in options.indices && it.str("question").isNotBlank()) Question(it.str("question"), options, answer, it.str("explanation")) else null
    }
    return if (questions.isEmpty()) null else Quiz(q.str("title"), questions)
}

class Source(val title: String, val url: String)

private val LINK = Regex("""https?://[^\s"<>\\)\]]+""")

/** Web pages that the tools of this answer used. */
fun Message.sources(): List<Source> {
    val found = LinkedHashMap<String, Source>()
    fun walk(e: JsonElement) {
        when (e) {
            is JsonObject -> {
                val url = e.str("url").ifEmpty { e.str("link") }
                if (LINK.matches(url)) found.getOrPut(url) { Source(e.str("title").ifEmpty { hostOf(url) }, url) }
                e.values.forEach(::walk)
            }
            is JsonArray -> e.forEach(::walk)
            else -> Unit
        }
    }
    parts.filter { it.str("type") in setOf("tool-web_search", "tool-get_news", "tool-read_web_page") }.forEach { p ->
        p["output"]?.let(::walk)
        p.obj("input")?.str("url")?.takeIf(LINK::matches)?.let { found.getOrPut(it) { Source(hostOf(it), it) } }
    }
    return found.values.toList()
}

fun hostOf(url: String) = url.substringAfter("://").substringBefore('/').removePrefix("www.")

private val LABELS = mapOf(
    "get_news" to "News", "web_search" to "Search", "read_web_page" to "Read", "get_weather" to "Weather", "add_note" to "Note",
    "search_notes" to "Notes", "add_todo" to "To-do", "complete_todo" to "To-do", "list_todos" to "To-dos", "add_event" to "Event",
    "list_events" to "Schedule", "list_recent_emails" to "Inbox", "read_email" to "Email", "create_email_draft" to "Draft",
    "make_quiz" to "Quiz", "remember" to "Memory", "search_memory" to "Memory", "list_calendar_events" to "Calendar",
    "search_calendar_events" to "Calendar", "create_calendar_event" to "Event", "list_tasks" to "Tasks", "add_task" to "Task",
    "search_documents" to "Docs", "generate_image" to "Image", "generate_video" to "Video", "check_video" to "Video",
    "set_reminder" to "Reminder", "create_schedule" to "Schedule", "search_history" to "History", "send_email" to "Send email", "make_film" to "Film",
)

fun toolLabel(name: String) = LABELS[name] ?: name.replace('_', ' ').replaceFirstChar(Char::uppercase)

/** Cuts finished sentences off a growing answer, so speech can start early. */
class Sentences {
    private var rest = ""
    private val end = Regex("""(?<=[.!?।])\s+|\n+""")

    fun add(text: String): List<String> {
        rest += text
        val pieces = rest.split(end)
        rest = pieces.last()
        return pieces.dropLast(1).map(::speakable).filter { it.isNotBlank() }
    }

    fun finish(): List<String> = listOf(speakable(rest)).filter { it.isNotBlank() }.also { rest = "" }
}

private val CODE = Regex("```[\\s\\S]*?(```|$)")
private val MD_LINK = Regex("""!?\[([^\]]*)]\([^)]*\)""")

/** Markdown without its marks. */
fun speakable(text: String): String =
    text.replace(CODE, " ").replace(MD_LINK, "$1").replace(Regex("[*_`#>|]"), "").replace(LINK, "").trim()
