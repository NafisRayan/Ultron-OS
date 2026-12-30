@file:OptIn(ExperimentalWasmJsInterop::class)

package app

import androidx.compose.runtime.Composable
import com.russhwolf.settings.Settings
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.download
import kotlinx.coroutines.*
import kotlin.io.encoding.Base64
import kotlin.js.Promise

/* The browser's sound functions are in resources/audio.js. */
private fun micStart(): Promise<JsAny?> = js("window.assistantAudio.start()")
private fun micStop(): Promise<JsString> = js("window.assistantAudio.stop()")
private fun micLevel(): Double = js("window.assistantAudio.level()")
private fun micType(): String = js("window.assistantAudio.type()")
private fun soundPlay(base64: String): Promise<JsAny?> = js("window.assistantAudio.play(base64)")
private fun soundStop(): Unit = js("window.assistantAudio.silence()")
private fun origin(): String = js("window.location.origin")

/** The address, once: the pairing key must not stay in the address bar or the history. */
private fun takeLink(): String = js("(() => { const l = window.location.href; if (l.includes('#pair=')) history.replaceState(null, '', window.location.pathname); return l; })()")

actual object Platform {
    private val store by lazy { Settings() }
    private val link = takeLink()
    actual val device = Device.WEB
    actual val defaultBase = origin()
    actual fun openedLink() = link
    actual fun loadSecret(name: String) = store.getString("secret.$name", "")
    actual fun saveSecret(name: String, value: String) = if (value.isEmpty()) store.remove("secret.$name") else store.putString("secret.$name", value)
}

actual class Recorder {
    private var meter: Job? = null

    actual suspend fun start(onLevel: (Float) -> Unit) {
        try { micStart().await<JsAny?>() } catch (e: Throwable) { throw IllegalStateException("The browser did not give the microphone. Allow it for this page.") }
        meter = MainScope().launch { while (isActive) { onLevel(micLevel().toFloat()); delay(100) } }
    }

    actual suspend fun stop(): Recording? {
        if (meter == null) return null
        meter?.cancel()
        meter = null
        val type = micType()
        val sound = Base64.decode(micStop().await<JsString>().toString())
        return Recording(sound, if ("mp4" in type) "speech.mp4" else "speech.webm", type.substringBefore(';'))
    }
}

actual class Player {
    actual suspend fun play(wav: ByteArray) {
        try { soundPlay(Base64.encode(wav)).await<JsAny?>() } finally { soundStop() }
    }
    actual fun stop() = soundStop()
}

@Composable
actual fun OnBack(enabled: Boolean, action: () -> Unit) = Unit

@Composable
actual fun MicrophonePermission() = Unit

actual suspend fun saveBytes(bytes: ByteArray, name: String, extension: String) = FileKit.download(bytes, "$name.$extension")
