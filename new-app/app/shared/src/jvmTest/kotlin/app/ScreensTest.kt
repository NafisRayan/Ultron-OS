package app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.LayoutDirection
import com.russhwolf.settings.MapSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.HttpTimeout
import io.ktor.http.*
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

private fun sse(vararg events: Any) = events.joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n"

/** Shows the whole app against a made-up PC. Pictures go to build/screens. */
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    private val calls = mutableListOf<Pair<String, String>>()
    private var reachable = true
    private var wizard = false
    private var chat: (String) -> String = { sse() }

    /** Everything runs on the thread of the test, as it does on the thread of the screen in the real app. */
    private fun DesktopComposeUiTest.show(): AppState {
        lateinit var s: AppState
        setContent { val scope = rememberCoroutineScope(); s = remember { state(scope) }; App(s) }
        return s
    }

    private fun state(scope: CoroutineScope): AppState {
        val config = MockEngineConfig().apply { dispatcher = Dispatchers.Unconfined }
        config.addHandler { request ->
            val path = request.url.encodedPath
            val body = (request.body as? TextContent)?.text.orEmpty()
            synchronized(calls) { calls += "${request.method.value} $path" to body }
            if (!reachable) return@addHandler respond("""{"error":"no"}""", HttpStatusCode.Forbidden)
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            // A real answer takes a moment. The window that asked may be closed by then.
            if (path == "/api/setup" && request.method == HttpMethod.Post) kotlinx.coroutines.delay(200)
            when (path) {
                "/api/chat" -> if (request.method == HttpMethod.Post) respond(chat(body), headers = headersOf(HttpHeaders.ContentType, "text/event-stream")) else respond("""{"ok":true}""", headers = json)
                "/api/bootstrap" -> respond("""{"messages":[{"id":"o1","role":"user","parts":[{"type":"text","text":"Older chat"}]}]}""", headers = json)
                "/api/setup" -> respond("""{"showWizard":$wizard,"progress":25,"checklist":[{"id":"provider","label":"Connect an AI provider","done":true},{"id":"google","label":"Connect Gmail or Google","done":false}]}""", headers = json)
                "/api/models" -> respond("""{"models":["llama","mixtral"]}""", headers = json)
                "/api/providers" -> respond("""{"providers":[{"id":1,"name":"Groq","kind":"groq","model":"llama"}],"activeId":1,"active":{"id":1,"model":"llama"}}""", headers = json)
                "/api/data/todos" -> respond("""{"todos":[{"id":1,"text":"Buy milk","done":false}]}""", headers = json)
                "/api/followups" -> respond("""{"suggestions":["Tell me more"]}""", headers = json)
                "/v1/ultron/tools" -> respond("""[{"name":"web_search","description":"Searches","group":"Web","on":true}]""", headers = json)
                "/v1/ultron/events" -> respond("""{"pilot_on":false,"vision_on":false,"look":"orb"}""", headers = json)
                else -> respond("{}", headers = json)
            }
        }
        val store = MapSettings("address" to "http://127.0.0.1:1", "sound" to false)
        return AppState(scope, store, Api(Link(store), HttpClient(MockEngine(config)) { install(HttpTimeout) }))
    }

    private fun DesktopComposeUiTest.picture(name: String) {
        val file = File("build/screens/$name.png").apply { parentFile.mkdirs() }
        ImageIO.write(captureToImage().toAwtImage(), "png", file)
    }

    private fun sent(path: String) = synchronized(calls) { calls.filter { it.first == path }.map { it.second } }

    @Test
    fun everyScreenOpensOnAPhoneAndOnADesktop() {
        for ((size, w, h) in listOf(Triple("phone", 390, 844), Triple("desktop", 1280, 800))) runDesktopComposeUiTest(w, h) {
            val s = show()
            waitUntil(timeoutMillis = 5000) { s.reached == true }
            for (v in View.entries) {
                s.go(v)
                mainClock.advanceTimeBy(1500)
                waitForIdle()
                picture("$size-${v.name.lowercase()}")
            }
            // The pill at the bottom moves between the views.
            onNode(hasText("Tools") and hasClickAction() and isSelectable()).performClick()
            waitForIdle()
            assertEquals(View.TOOLS, s.view)
            s.toolList = true
            mainClock.advanceTimeBy(1500)
            waitForIdle()
            picture("$size-toollist")
        }
    }

    @Test
    fun everySettingsPageOpens() = runDesktopComposeUiTest(1280, 800) {
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true }
        for (t in listOf("model", "knowledge", "channels", "automation", "system", "device")) {
            s.go(View.SETTINGS, t)
            mainClock.advanceTimeBy(1500)
            waitForIdle()
            picture("settings-$t")
        }
    }

    @Test
    fun theWizardConnectsAProviderAndEndsTheSetup() = runDesktopComposeUiTest(1280, 800) {
        wizard = true
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true }
        s.go(View.CHAT)
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Connect an AI provider").fetchSemanticsNodes().isNotEmpty() }
        picture("wizard-1")
        onNodeWithText("Test").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Connected — 2 models available.").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Pick a model").performClick()
        onNodeWithText("mixtral").performClick()
        onNodeWithText("Continue").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("What will you use?").fetchSemanticsNodes().isNotEmpty() }
        picture("wizard-2")
        assertEquals("mixtral", parseObj(sent("POST /api/providers").single())!!.str("model"))
        onNodeWithText("🔎 Research & news").performClick()
        onNodeWithText("Continue").performClick()
        val before = sent("GET /api/providers").size
        onNodeWithText("Done").performClick()
        waitUntil(timeoutMillis = 5000) { sent("POST /api/setup").isNotEmpty() }
        // The chat header asks again, so that it shows the model that was just chosen.
        waitUntil(timeoutMillis = 5000) { sent("GET /api/providers").size > before }
        assertEquals(obj("picks" to listOf("research"), "done" to true), parseObj(sent("POST /api/setup").single()))
    }

    @Test
    fun theChatHeaderAndBoxOpenTheirMenus() = runDesktopComposeUiTest(1280, 800) {
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true }
        s.go(View.CHAT)
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("llama").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("llama").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("mixtral").fetchSemanticsNodes().isNotEmpty() }
        picture("menu-models")
        onNodeWithText("mixtral").performClick()
        waitUntil(timeoutMillis = 5000) { sent("PATCH /api/models").isNotEmpty() }
        assertEquals("mixtral", parseObj(sent("PATCH /api/models").single())!!.str("model"))
        onNodeWithContentDescription("Generation settings").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Top-p").fetchSemanticsNodes().isNotEmpty() }
        picture("menu-generation")
        onNodeWithContentDescription("Temperature").performTouchInput { click(centerRight) }
        waitUntil(timeoutMillis = 5000) { sent("PATCH /api/providers").isNotEmpty() }
        assertEquals(2.0, parseObj(sent("PATCH /api/providers").last())!!.obj("params")!!.num("temperature")!!, .11)
    }

    @Test
    fun theGuideOpens() = runDesktopComposeUiTest(1280, 800) {
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true }
        s.go(View.CHAT)
        mainClock.advanceTimeBy(1500)
        onNodeWithContentDescription("Guide").performClick()
        onNodeWithText("🧠 Memory").assertExists()
        picture("guide")
    }

    @Test
    fun inArabicTheWhitePillIsBehindTheChosenItem() = runDesktopComposeUiTest(1280, 800) {
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true }
        try {
            language = "ar"
            s.go(View.VOICE)
            mainClock.advanceTimeBy(2000)
            s.go(View.CONTROL)
            mainClock.advanceTimeBy(2000)
            picture("arabic")
            val chosen = onAllNodes(isSelected() and hasText("Control")).onFirst().captureToImage().toPixelMap()
            assertTrue(chosen[chosen.width / 2, 4].red > .9f, "the chosen item is not on white")
        } finally { language = "en" }
    }

    @Test
    fun inArabicASliderGrowsToTheLeft() = runDesktopComposeUiTest(400, 100) {
        var value = .5f
        setContent { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Dragger(value, 0f..1f, .1f, "Heat", { value = it }) {} } }
        onNodeWithContentDescription("Heat").performTouchInput { click(percentOffset(.1f, .5f)) }
        assertEquals(.9f, value, .02f)
    }

    @Test
    fun aDeletedToDoCanBeBroughtBack() = runDesktopComposeUiTest(1280, 800) {
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true }
        s.go(View.DATA)
        waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription("Delete to-do").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Delete to-do").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, sent("DELETE /api/data/todos").size)
        onNodeWithText("Undo").performClick()
        waitUntil(timeoutMillis = 5000) { sent("POST /api/data/todos").isNotEmpty() }
        assertEquals("Buy milk", parseObj(sent("POST /api/data/todos").single())!!.str("text"))
    }

    @Test
    fun anEmptyApprovalListMeansEveryToolAsks() {
        assertEquals(listOf("*"), approvalList("  , "))
        assertEquals(listOf("send", "remove"), approvalList("send, remove"))
    }

    @Test
    fun rewrittenTextShowsWhatChanged() {
        val words = diffWords("I has a cat", "I have a black cat")
        assertEquals("I have a black cat", words.filter { it.change >= 0 }.joinToString("") { it.text })
        assertEquals("I has a cat", words.filter { it.change <= 0 }.joinToString("") { it.text })
    }

    @Test
    fun aQuestionGetsAStreamedAnswer() = runDesktopComposeUiTest(390, 844) {
        chat = { sse(obj("type" to "start", "messageId" to "a1"), obj("type" to "text-start"), obj("type" to "text-delta", "delta" to "Good "), obj("type" to "text-delta", "delta" to "evening."), obj("type" to "finish")) }
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true && s.chat.loaded }
        s.go(View.CHAT)
        onNodeWithContentDescription("Message").performTextInput("Hello")
        onNodeWithContentDescription("Send").performClick()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Good evening.", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Tell me more").fetchSemanticsNodes().isNotEmpty() }
        picture("conversation")
        assertEquals("Hello", parseObj(sent("POST /api/chat").single())!!.objects("messages").single().prose())
        // Another session's messages are never claimed, so a save cannot remove them.
        assertFalse("o1" in sent("POST /api/chat").single())
    }

    @Test
    fun nothingIsApprovedWithoutAPress() = runDesktopComposeUiTest(900, 800) {
        chat = { body ->
            if ("approval-responded" in body) sse(obj("type" to "tool-output-denied", "toolCallId" to "t"), obj("type" to "text-start"), obj("type" to "text-delta", "delta" to "Not sent."))
            else sse(obj("type" to "start", "messageId" to "a1"), obj("type" to "tool-input-available", "toolCallId" to "t", "toolName" to "send_email", "input" to obj("to" to "nobody@example.invalid")), obj("type" to "tool-approval-request", "approvalId" to "p", "toolCallId" to "t"))
        }
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == true && s.chat.loaded }
        s.go(View.CHAT)
        s.chat.send("mail")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Approval needed").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("nobody@example.invalid").assertExists()
        assertEquals(1, sent("POST /api/chat").size)
        picture("approval")
        onNodeWithText("Deny").performClick()
        waitUntil(timeoutMillis = 5000) { sent("POST /api/chat").size == 2 && !s.chat.streaming }
        val answered = parseObj(sent("POST /api/chat")[1])!!.objects("messages").last().parts.first()
        assertEquals(false, answered.obj("approval")!!.flag("approved"))
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Not sent.", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun anUnreachablePcOffersToConnect() = runDesktopComposeUiTest(390, 844) {
        reachable = false
        val s = show()
        waitUntil(timeoutMillis = 5000) { s.reached == false }
        onNodeWithText("Connect").assertExists()
        picture("connect")
    }
}
