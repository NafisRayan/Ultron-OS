package app

import com.russhwolf.settings.Settings
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*

/** [advice] is what the server suggests to do: {title, body, action: {label, switchToProviderId}}. */
class ApiError(message: String, val status: Int = 0, val advice: JsonObject? = null) : Exception(message)

/** How this device reaches the PC, and what it uses without one. */
class Link(private val store: Settings) {
    var address: String
        get() = store.getString("address", "")
        set(v) = store.putString("address", v)

    /** The pairing key made on the PC. Not needed on the PC itself. */
    var key: String
        get() = Platform.loadSecret("phone.key")
        set(v) = Platform.saveSecret("phone.key", v)

    /** Set while the owner lock is on, so this app counts as the owner. */
    var ownerKey: String
        get() = Platform.loadSecret("owner.key")
        set(v) = Platform.saveSecret("owner.key", v)

    var alone: Boolean
        get() = store.getBoolean("alone", false)
        set(v) = store.putBoolean("alone", v)
    var aloneBase: String
        get() = store.getString("alone.base", "https://openrouter.ai/api/v1")
        set(v) = store.putString("alone.base", v)
    var aloneModel: String
        get() = store.getString("alone.model", "")
        set(v) = store.putString("alone.model", v)
    var aloneKey: String
        get() = Platform.loadSecret("alone.key")
        set(v) = Platform.saveSecret("alone.key", v)
    var aloneChat: String
        get() = store.getString("alone.chat", "[]")
        set(v) = store.putString("alone.chat", v)

    var hideChecklist: Boolean
        get() = store.getBoolean("checklist.hidden", false)
        set(v) = store.putBoolean("checklist.hidden", v)

    var sound: Boolean
        get() = store.getBoolean("sound", true)
        set(v) = store.putBoolean("sound", v)

    val base: String get() = address.ifBlank { Platform.defaultBase }.trimEnd('/')
}

/** Reads `https://my-pc.tail1234.ts.net/#pair=KEY`, or an address alone. */
fun readPairing(text: String): Pair<String, String>? {
    val clean = text.trim()
    if (clean.isEmpty()) return null
    val key = clean.substringAfter("#pair=", "").substringBefore('&').decodeURLPart()
    var address = clean.substringBefore('#').trim()
    if ("://" !in address) address = "https://$address"
    val url = runCatching { Url(address) }.getOrNull() ?: return null
    if (url.host.isBlank() || url.host.any(Char::isWhitespace)) return null
    val local = url.host in setOf("localhost", "127.0.0.1", "10.0.2.2")
    // The key travels in a header: never send it unencrypted to another machine.
    if (url.protocol != URLProtocol.HTTPS && !(local && url.protocol == URLProtocol.HTTP)) return null
    val port = if (url.port == url.protocol.defaultPort) "" else ":${url.port}"
    return "${url.protocol.name}://${url.host}$port" to key
}

/** Joins text that arrives in pieces cut anywhere, also inside a letter. */
class Utf8Joiner {
    private var rest = ByteArray(0)

    fun add(bytes: ByteArray): String {
        val all = rest + bytes
        var end = all.size
        var back = 1
        while (back <= 3 && back <= all.size) {
            val b = all[all.size - back].toInt() and 0xFF
            if (b and 0xC0 == 0x80) { back++; continue }
            val need = when { b >= 0xF0 -> 4; b >= 0xE0 -> 3; b >= 0xC0 -> 2; else -> 1 }
            if (need > back) end = all.size - back
            break
        }
        rest = all.copyOfRange(end, all.size)
        return all.decodeToString(0, end)
    }
}

class Api(val link: Link, val http: HttpClient = HttpClient { install(HttpTimeout) }) {
    private fun HttpRequestBuilder.prepare(path: String, seconds: Long?) {
        url(link.base + path)
        if (link.key.isNotEmpty()) header("X-Ultron-Phone", link.key)
        if (link.ownerKey.isNotEmpty()) header("X-Ultron-Owner", link.ownerKey)
        timeout {
            connectTimeoutMillis = 10_000
            if (Platform.device != Device.WEB) socketTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
            requestTimeoutMillis = seconds?.times(1000) ?: HttpTimeoutConfig.INFINITE_TIMEOUT_MS
        }
    }

    private fun HttpRequestBuilder.json(body: JsonElement) =
        setBody(io.ktor.http.content.TextContent(body.toString(), ContentType.Application.Json))

    private suspend fun fail(r: HttpResponse): Nothing {
        val body = parseObj(r.bodyAsText())
        val advice = body?.obj("advice")
        val text = advice?.let { a -> listOf(a.str("title"), a.str("body")).filter { it.isNotBlank() }.joinToString(". ") { it.trimEnd('.') } }?.ifBlank { null }
            ?: body?.str("error")?.ifBlank { null }
            ?: body?.str("detail")?.ifBlank { null }
        throw ApiError(text ?: "The PC answered with an error (${r.status.value}).", r.status.value, advice)
    }

    /** Turns network failures into one sentence that a person can act on. */
    private suspend fun <T> guarded(work: suspend () -> T): T = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiError) {
        throw e
    } catch (e: Throwable) {
        throw ApiError("Can't reach the PC at ${link.base.ifEmpty { "this address" }}.")
    }

    suspend fun send(method: HttpMethod, path: String, body: JsonElement? = null, seconds: Long? = 120): JsonElement = guarded {
        val r = http.request {
            this.method = method
            prepare(path, seconds)
            if (body != null) json(body)
        }
        if (!r.status.isSuccess()) fail(r)
        val text = r.bodyAsText()
        runCatching { json.parseToJsonElement(text) }.getOrNull()
            ?: throw ApiError("The PC sent something unexpected. Is this the right address?")
    }

    suspend fun get(path: String) = send(HttpMethod.Get, path, seconds = 60) as? JsonObject ?: JsonObject(emptyMap())
    suspend fun post(path: String, body: JsonElement? = null, seconds: Long? = 300) =
        send(HttpMethod.Post, path, body ?: JsonObject(emptyMap()), seconds) as? JsonObject ?: JsonObject(emptyMap())
    suspend fun put(path: String, body: JsonElement) = send(HttpMethod.Put, path, body) as JsonObject
    suspend fun patch(path: String, body: JsonElement) = send(HttpMethod.Patch, path, body) as JsonObject
    suspend fun delete(path: String, body: JsonElement? = null) = send(HttpMethod.Delete, path, body)

    suspend fun bytes(path: String, body: JsonElement? = null): ByteArray = guarded {
        val r = http.request {
            method = if (body == null) HttpMethod.Get else HttpMethod.Post
            prepare(path, 600)
            if (body != null) json(body)
        }
        if (!r.status.isSuccess()) fail(r)
        r.readRawBytes()
    }

    suspend fun upload(path: String, files: List<Pair<String, Recording>>, fields: Map<String, String> = emptyMap()): JsonObject = guarded {
        val r = http.post {
            prepare(path, 600)
            setBody(MultiPartFormDataContent(formData {
                fields.forEach { (k, v) -> append(k, v) }
                files.forEach { (field, f) ->
                    append(field, f.bytes, Headers.build {
                        append(HttpHeaders.ContentType, f.mime)
                        append(HttpHeaders.ContentDisposition, "filename=\"${f.fileName.replace("\"", "'")}\"")
                    })
                }
            }))
        }
        if (!r.status.isSuccess()) fail(r)
        parseObj(r.bodyAsText()) ?: JsonObject(emptyMap())
    }

    suspend fun upload(path: String, field: String, file: Recording, fields: Map<String, String> = emptyMap()) =
        upload(path, listOf(field to file), fields)

    /** Text as it arrives. */
    suspend fun stream(path: String, body: JsonElement, onText: suspend (String) -> Unit) = guarded {
        http.preparePost {
            prepare(path, null)
            json(body)
        }.execute { r ->
            if (!r.status.isSuccess()) fail(r)
            r.bodyAsChannel().pieces(onText)
        }
    }
}

suspend fun ByteReadChannel.pieces(onText: suspend (String) -> Unit) {
    val joiner = Utf8Joiner()
    val buffer = ByteArray(8192)
    while (true) {
        val n = readAvailable(buffer, 0, buffer.size)
        if (n < 0) break
        if (n > 0) onText(joiner.add(buffer.copyOf(n)))
    }
}

/** Cuts a server-sent event stream into its `data:` objects. */
class SseReader(private val onData: suspend (JsonObject) -> Unit) {
    private var rest = ""

    suspend fun add(text: String) {
        rest += text
        while (true) {
            val end = rest.indexOf('\n')
            if (end < 0) return
            val line = rest.substring(0, end).trimEnd('\r')
            rest = rest.substring(end + 1)
            if (line.startsWith("data:")) parseObj(line.removePrefix("data:").trim())?.let { onData(it) }
        }
    }
}

/** Ultron's voice stream: plain text, with status frames (`\u001e{json}\n`) mixed in. */
class FrameReader(private val onText: suspend (String) -> Unit, private val onEvent: suspend (JsonObject) -> Unit) {
    private var frame: String? = null

    suspend fun add(text: String) {
        var left = text
        while (left.isNotEmpty()) {
            val open = frame
            if (open == null) {
                val mark = left.indexOf('\u001e')
                if (mark < 0) { onText(left); return }
                if (mark > 0) onText(left.substring(0, mark))
                frame = ""
                left = left.substring(mark + 1)
            } else {
                val end = left.indexOf('\n')
                if (end < 0) { frame = open + left; return }
                parseObj(open + left.substring(0, end))?.let { onEvent(it) }
                frame = null
                left = left.substring(end + 1)
            }
        }
    }
}
