package app

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test

/**
 * Makes the pictures of README.md from the real screens. It runs only when README_PICTURES names a folder,
 * and needs the two servers of scripts/screenshots/demo.py.
 */
class ReadmePictures {
    private val out = System.getenv("README_PICTURES")?.let(::File)
    private val only = System.getenv("README_ONLY")?.split(",")

    private inner class Stage(val scene: ImageComposeScene, val s: AppState, val name: String) {
        suspend fun wait(ms: Long) { val end = System.nanoTime() + ms * 1_000_000; while (System.nanoTime() < end) { scene.render(System.nanoTime()).close(); delay(16) } }
        suspend fun until(what: String, ms: Long = 20_000, ready: () -> Boolean) {
            val end = System.nanoTime() + ms * 1_000_000
            while (!ready()) { check(System.nanoTime() < end) { "$name: no $what" }; wait(50) }
        }
        suspend fun click(x: Int, y: Int) {
            val at = Offset(x * 2f, y * 2f)
            scene.sendPointerEvent(PointerEventType.Move, at); wait(60)
            scene.sendPointerEvent(PointerEventType.Press, at); wait(60)
            scene.sendPointerEvent(PointerEventType.Release, at); wait(500)
        }
        suspend fun ask(text: String) {
            s.go(View.CHAT); s.chat.fresh(); wait(600)
            s.chat.send(text)
            until("answer") { !s.chat.streaming && s.chat.messages.size >= 2 }
            wait(2500)
        }
        fun save(as_: String = name) = scene.render(System.nanoTime()).use { File(out!!.apply { mkdirs() }, "$as_.png").writeBytes(it.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    private fun shot(name: String, w: Int = 1280, h: Int = 800, port: Int = 8766, act: suspend Stage.() -> Unit) {
        if (out == null || only != null && name !in only) return
        runBlocking {
            val job = SupervisorJob()
            val scope = CoroutineScope(coroutineContext[ContinuationInterceptor]!! + job)
            val store = MapSettings("address" to "http://127.0.0.1:$port", "sound" to false)
            val s = AppState(scope, store)
            val scene = ImageComposeScene(w * 2, h * 2, Density(2f), coroutineContext = scope.coroutineContext) { App(s) }
            val stage = Stage(scene, s, name)
            try {
                stage.until("server") { s.reached == true }
                stage.wait(1500)
                stage.act()
                stage.save()
                println("saved $name")
            } catch (e: Exception) { stage.save("$name-failed"); println("FAILED $name: $e") } finally { scene.close(); job.cancel(); language = "en" }
        }
    }

    private fun page(name: String, view: View, tab: String = "", h: Int = 800, w: Int = 1280) = shot(name, w, h) { s.go(view, tab); wait(3500) }

    @Test
    fun tools() {
        shot("tools-wall") { wait(9000) }
        shot("tools-list", h = 1500) { s.toolList = true; wait(2500) }
        shot("phone-tools", 390, 844) { wait(9000) }
    }

    @Test
    fun chat() {
        shot("chat-day") { ask("What does my day look like?") }
        shot("chat-code") { ask("Explain a cache, with an example") }
        shot("chat-research") { s.go(View.CHAT); s.chat.research = true; ask("How does Kotlin Multiplatform share code?") }
        shot("chat-quiz") { ask("Quiz me about the solar system") }
        shot("chat-image") { ask("Draw a lighthouse at dusk") }
        shot("chat-approval") { ask("Tell Sam I am ten minutes late") }
        shot("chat-models") { ask("What does my day look like?"); click(405, 34); wait(800) }
        shot("chat-guide") { s.go(View.CHAT); wait(1500); click(1192, 34); wait(800) }
        shot("phone-chat", 390, 844) { ask("What does my day look like?") }
    }

    @Test
    fun data() {
        page("data", View.DATA, h = 3500)
        page("phone-data", View.DATA, w = 390, h = 844)
    }

    @Test
    fun settings() {
        for (t in listOf("model", "knowledge", "channels", "automation", "system", "device")) page("settings-$t", View.SETTINGS, t, h = 1300)
        shot("arabic") { language = "ar"; s.go(View.DATA); wait(3500) }
    }

    @Test
    fun control() {
        shot("control-phone", h = 1000) { s.go(View.CONTROL, "phone"); wait(2500); click(133, 439); wait(1500) }
        for (t in listOf("pc", "agents", "connections", "safety", "dashboard")) page("control-$t", View.CONTROL, t, h = if (t == "dashboard" || t == "agents") 1150 else 860)
        shot("voice") { s.go(View.VOICE); wait(2500); click(725, 657); wait(2500) }
        page("phone-voice", View.VOICE, w = 390, h = 844)
        page("phone-control", View.CONTROL, w = 390, h = 844)
    }

    @Test
    fun setup() {
        shot("setup", port = 8767) { s.go(View.CHAT); wait(3000) }
    }
}
