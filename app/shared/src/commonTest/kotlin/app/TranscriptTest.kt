package app

import kotlinx.coroutines.test.runTest
import kotlin.test.*

private fun user(id: String, text: String) = obj("id" to id, "role" to "user", "parts" to listOf(obj("type" to "text", "text" to text)))
private fun answer(id: String, text: String) = obj("id" to id, "role" to "assistant", "parts" to listOf(obj("type" to "text", "text" to text)))
private val EMPTY = obj("id" to "a", "role" to "assistant", "parts" to emptyList<Any>())

class TranscriptTest {
    @Test
    fun buildsAnAnswerFromTheStream() {
        val m = listOf(
            obj("type" to "start", "messageId" to "m1", "messageMetadata" to obj("createdAt" to 5)),
            obj("type" to "start-step"),
            obj("type" to "reasoning-start"), obj("type" to "reasoning-delta", "delta" to "hmm"), obj("type" to "reasoning-end"),
            obj("type" to "text-start"), obj("type" to "text-delta", "delta" to "Hel"), obj("type" to "text-delta", "delta" to "lo"), obj("type" to "text-end"),
            obj("type" to "finish", "messageMetadata" to obj("gen" to obj("ttftMs" to 12))),
        ).fold(EMPTY) { a, e -> a.apply(e) }
        assertEquals("m1", m.id)
        assertEquals("Hello", m.prose())
        assertEquals(listOf("step-start", "reasoning", "text"), m.parts.map { it.str("type") })
        assertEquals(12, m.meta.obj("gen")?.int("ttftMs"))
        assertEquals(5, m.meta.int("createdAt"))
    }

    @Test
    fun aToolWaitsForApprovalThenContinues() {
        var m = EMPTY
            .apply(obj("type" to "tool-input-available", "toolCallId" to "t", "toolName" to "send_email", "input" to obj("to" to "x"), "providerMetadata" to obj("k" to 1)))
            .apply(obj("type" to "tool-approval-request", "approvalId" to "p", "toolCallId" to "t"))
        assertEquals("approval-requested", m.parts[0].str("state"))
        assertEquals(1, m.parts[0].obj("callProviderMetadata")?.int("k"))
        assertFalse(m.readyToContinue())
        m = m.answerApproval("p", false)
        assertTrue(m.readyToContinue())
        assertEquals(false, m.parts[0].obj("approval")?.flag("approved"))
        assertEquals("output-denied", m.apply(obj("type" to "tool-output-denied", "toolCallId" to "t")).parts[0].str("state"))
    }

    @Test
    fun everyApprovalNeedsAnAnswer() {
        val m = listOf("1", "2").fold(EMPTY) { a, i ->
            a.apply(obj("type" to "tool-input-available", "toolCallId" to i, "toolName" to "add_task")).apply(obj("type" to "tool-approval-request", "approvalId" to "p$i", "toolCallId" to i))
        }
        assertFalse(m.answerApproval("p1", true).readyToContinue())
        assertTrue(m.answerApproval("p1", true).answerApproval("p2", false).readyToContinue())
    }

    @Test
    fun eachQuestionIsAnEntryNewestFirst() {
        val s = sessions(listOf(user("1", "first"), answer("2", "a"), user("3", "second\nline")))
        assertEquals(listOf("second line", "first"), s.map { it.title })
        assertEquals(listOf("1", "2"), s[1].messages.map { it.id })
    }

    @Test
    fun mergeKeepsHistoryAndNewerText() {
        val all = merge(listOf(user("1", "old"), answer("2", "a")), listOf(answer("2", "b"), user("3", "new")))
        assertEquals(listOf("old", "b", "new"), all.map { it.prose() })
    }

    @Test
    fun regeneratingKeepsTheOldAnswer() {
        val two = addVersion(answer("1", "old"), answer("2", "new"))
        assertEquals(1, two.meta.int("versionIndex"))
        assertEquals("old", two.showVersion(0).prose())
        assertEquals("new", two.showVersion(0).showVersion(1).prose())
        assertEquals(3, addVersion(two, answer("3", "newer")).meta.objects("versions").size)
        assertEquals(two, two.showVersion(9))
    }

    @Test
    fun aBrokenQuizQuestionIsDropped() {
        val quiz = readQuiz(obj("quiz" to obj("title" to "T", "questions" to listOf(
            obj("question" to "q", "options" to listOf("a", "b"), "answerIndex" to 1), obj("question" to "bad", "options" to listOf("a"), "answerIndex" to 4),
        ))))
        assertEquals(1, quiz?.questions?.size)
        assertNull(readQuiz(obj("quiz" to obj("questions" to emptyList<Any>()))))
    }

    @Test
    fun sourcesComeFromSearchResultsOnce() {
        val part = obj("type" to "tool-web_search", "output" to obj("results" to listOf(obj("title" to "A", "url" to "https://www.a.com/x"), obj("title" to "A2", "url" to "https://www.a.com/x"), obj("url" to "javascript:alert(1)"))))
        assertEquals(listOf("A"), obj("parts" to listOf(part)).sources().map { it.title })
        assertEquals("a.com", hostOf("https://www.a.com/x"))
    }

    @Test
    fun speechComesInWholeSentencesWithoutMarks() {
        val s = Sentences()
        assertEquals(emptyList(), s.add("Hello **wor"))
        assertEquals(listOf("Hello world."), s.add("ld**. See [this](https://a.b/c) "))
        assertEquals(listOf("See this"), s.finish())
        assertEquals("", speakable("```kotlin\ncode\n```"))
    }
}

class StreamTest {
    @Test
    fun joinsLettersCutInHalf() {
        val text = "আমি 🙂 é"
        val joiner = Utf8Joiner()
        assertEquals(text, text.encodeToByteArray().map { joiner.add(byteArrayOf(it)) }.joinToString(""))
    }

    @Test
    fun readsEventsCutAnywhere() = runTest {
        val seen = mutableListOf<String>()
        val r = SseReader { seen += it.str("type") }
        "data: {\"type\":\"a\"}\r\n\r\n: ping\ndata: {\"type\":\"b\"}\n\ndata: [DONE]\n\n".chunked(5).forEach { r.add(it) }
        assertEquals(listOf("a", "b"), seen)
    }

    @Test
    fun separatesFramesFromText() = runTest {
        val text = StringBuilder()
        val events = mutableListOf<String>()
        val r = FrameReader({ text.append(it) }, { events += it.str("name") })
        "Hi \u001e{\"type\":\"tool\",\"name\":\"open_app\"}\nthere".chunked(4).forEach { r.add(it) }
        assertEquals("Hi there", text.toString())
        assertEquals(listOf("open_app"), events)
    }

    @Test
    fun directChatGivesTheSameEvents() = runTest {
        var m = EMPTY
        val r = DeltaReader { m = m.apply(it) }
        fun chunk(vararg f: Pair<String, Any?>) = obj("choices" to listOf(obj("delta" to obj(*f))))
        r.add(chunk("reasoning_content" to "think")); r.add(chunk("content" to "Hi")); r.add(chunk("content" to "!")); r.finish()
        assertEquals("Hi!", m.prose())
        assertEquals("think", m.parts[0].str("text"))
        assertFailsWith<ApiError> { r.add(obj("error" to obj("message" to "quota"))) }
    }
}

class LinkTest {
    @Test
    fun readsAPairingLink() {
        assertEquals("https://pc.tail1.ts.net" to "a+b", readPairing(" https://pc.tail1.ts.net/#pair=a%2Bb "))
        assertEquals("https://pc.tail1.ts.net" to "", readPairing("pc.tail1.ts.net"))
        assertEquals("http://127.0.0.1:8765" to "", readPairing("http://127.0.0.1:8765/"))
    }

    @Test
    fun refusesToSendAKeyUnencrypted() {
        assertNull(readPairing("http://pc.tail1.ts.net/#pair=x"))
        assertNull(readPairing("ftp://pc/"))
        assertNull(readPairing("  "))
        assertNull(readPairing("http://127.0.0.1.evil.com"))
    }
}

class SoundTest {
    @Test
    fun stopsAfterSpeechAndGivesUpInSilence() {
        val s = Silence()
        repeat(3) { s.step(.01f) }
        repeat(5) { assertEquals(Silence.Say.GO_ON, s.step(.4f)) }
        val after = (1..20).first { s.step(.01f) == Silence.Say.DONE }
        assertEquals(13, after)
        val quiet = Silence()
        assertEquals(Silence.Say.NOTHING, (1..100).map { quiet.step(.01f) }.first { it != Silence.Say.GO_ON })
    }

    @Test
    fun writesAWavHeader() {
        val w = wav(ByteArray(4), RATE)
        assertEquals(48, w.size)
        assertEquals("RIFF", w.decodeToString(0, 4))
        assertEquals(40, w[4].toInt())
        assertEquals(0f, loudness(ByteArray(10), 10))
        assertTrue(loudness(ByteArray(100) { 60 }, 100) > .5f)
    }

    @Test
    fun readsTimes() {
        assertNull(readTime("tomorrow"))
        assertEquals("2026-12-31 09:00", showTime(readTime("2026-12-31 09:00")!!))
        assertEquals(16, localStamp().length)
    }
}
