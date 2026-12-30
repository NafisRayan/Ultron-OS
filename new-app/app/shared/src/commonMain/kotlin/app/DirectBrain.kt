package app

import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/**
 * Chat without the PC: this device calls an OpenAI-compatible provider with your own key.
 * It can only talk. Tools, memory, documents and Pilot live on the PC.
 */
class DirectBrain(private val api: Api) : Brain {
    override val hasPc = false
    private val link = api.link

    override suspend fun reply(messages: List<Message>, options: JsonObject, onEvent: suspend (JsonObject) -> Unit) {
        if (link.aloneModel.isBlank()) throw ApiError("Choose a model first: Settings, This device.")
        val body = obj("model" to link.aloneModel, "stream" to true, "messages" to listOf(obj("role" to "system", "content" to PROMPT)) + messages.mapNotNull(::toModel))
        val started = now()
        onEvent(obj("type" to "start", "messageId" to newId(), "messageMetadata" to obj("createdAt" to started)))
        val reader = DeltaReader(onEvent)
        val sse = SseReader(reader::add)
        try {
            api.http.preparePost(link.aloneBase.trimEnd('/') + "/chat/completions") {
                if (link.aloneKey.isNotEmpty()) bearerAuth(link.aloneKey)
                timeout { requestTimeoutMillis = 600_000 }
                setBody(io.ktor.http.content.TextContent(body.toString(), ContentType.Application.Json))
            }.execute { r ->
                if (!r.status.isSuccess()) {
                    val why = parseObj(r.bodyAsText())?.obj("error")?.str("message").orEmpty()
                    throw ApiError(why.ifEmpty { "The AI provider refused (${r.status.value})." }, r.status.value)
                }
                r.bodyAsChannel().pieces(sse::add)
            }
        } catch (e: CancellationException) { throw e } catch (e: ApiError) { throw e } catch (e: Throwable) {
            throw ApiError("Can't reach the AI provider.")
        }
        reader.finish()
        onEvent(obj("type" to "finish", "messageMetadata" to obj("gen" to obj("ranOn" to "${hostOf(link.aloneBase)} (${link.aloneModel})"))))
    }

    private fun toModel(m: Message): JsonObject? {
        val text = m.parts.filter { it.str("type") == "text" }.joinToString("\n\n") { it.str("text") }
        val images = m.parts.filter { it.isImage() }.map { obj("type" to "image_url", "image_url" to obj("url" to it.str("url"))) }
        if (text.isBlank() && images.isEmpty()) return null
        return obj("role" to m.str("role"), "content" to if (images.isEmpty()) text else listOf(obj("type" to "text", "text" to text)) + images)
    }

    override suspend fun load() = obj("messages" to runCatching { json.parseToJsonElement(link.aloneChat) }.getOrNull())

    /** Keeps the last 200 messages on this device, without pictures. */
    override suspend fun save(messages: List<Message>, known: List<String>) {
        val old = load().objects("messages").filter { it.id !in known }
        link.aloneChat = JsonArray(merge(old, messages).takeLast(200).map { m -> m.with("parts" to m.parts.filterNot { it.isImage() }) }).toString()
    }

    override suspend fun followups(text: String) = emptyList<String>()
    override suspend fun greeting() = "You are away from your PC, so I can only chat. My tools come back when the PC is in reach."

    private companion object {
        const val PROMPT = "You are $PRODUCT, a personal assistant. Be brief and precise. You are running without tools: never claim that you did something or looked something up."
    }
}

/** Turns OpenAI-style chunks into this app's stream events. */
class DeltaReader(private val onEvent: suspend (JsonObject) -> Unit) {
    private var open = ""

    suspend fun add(chunk: JsonObject) {
        chunk.obj("error")?.let { throw ApiError(it.str("message").ifEmpty { "The AI provider stopped." }) }
        val delta = chunk.objects("choices").firstOrNull()?.obj("delta") ?: return
        piece("reasoning", delta.str("reasoning_content").ifEmpty { delta.str("reasoning") })
        piece("text", delta.str("content"))
    }

    private suspend fun piece(kind: String, text: String) {
        if (text.isEmpty()) return
        if (open != kind) { finish(); open = kind; onEvent(obj("type" to "$kind-start")) }
        onEvent(obj("type" to "$kind-delta", "delta" to text))
    }

    suspend fun finish() { if (open.isNotEmpty()) onEvent(obj("type" to "$open-end")); open = "" }
}
