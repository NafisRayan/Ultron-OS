package app

import androidx.compose.runtime.Composable
import com.russhwolf.settings.Settings
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.sound.sampled.*

actual object Platform {
    private val store by lazy { Settings() }
    actual val device = Device.DESKTOP

    /** `ASSISTANT_URL` is for trying the app against another port. */
    actual val defaultBase: String = System.getenv("ASSISTANT_URL") ?: "http://127.0.0.1:8000"
    actual fun openedLink() = ""
    actual fun loadSecret(name: String) = store.getString("secret.$name", "")
    actual fun saveSecret(name: String, value: String) = if (value.isEmpty()) store.remove("secret.$name") else store.putString("secret.$name", value)
}

actual class Recorder {
    private var line: TargetDataLine? = null
    private var reading: Deferred<ByteArray>? = null

    actual suspend fun start(onLevel: (Float) -> Unit) {
        stop()
        val open = withContext(Dispatchers.IO) {
            try {
                AudioSystem.getTargetDataLine(AudioFormat(RATE.toFloat(), 16, 1, true, false)).apply { open(); start() }
            } catch (e: Exception) { throw IllegalStateException("No microphone was found, or another program is using it.") }
        }
        line = open
        @OptIn(DelicateCoroutinesApi::class)
        reading = GlobalScope.async(Dispatchers.IO) {
            val all = ByteArrayOutputStream()
            val buffer = ByteArray(RATE / 5)
            while (open.isOpen) {
                val n = open.read(buffer, 0, buffer.size)
                if (n <= 0) break
                all.write(buffer, 0, n)
                onLevel(loudness(buffer, n))
            }
            all.toByteArray()
        }
    }

    actual suspend fun stop(): Recording? {
        val open = line ?: return null
        line = null
        withContext(Dispatchers.IO) { open.stop(); open.close() }
        return reading?.await()?.let { Recording(wav(it, RATE), "speech.wav", "audio/wav") }
    }
}

actual class Player {
    @Volatile private var clip: Clip? = null

    actual suspend fun play(wav: ByteArray) {
        withContext(Dispatchers.IO) {
            val done = CompletableDeferred<Unit>()
            val c = AudioSystem.getClip()
            c.addLineListener { if (it.type == LineEvent.Type.STOP || it.type == LineEvent.Type.CLOSE) done.complete(Unit) }
            c.open(AudioSystem.getAudioInputStream(ByteArrayInputStream(wav)))
            clip = c
            c.start()
            try { done.await() } finally { c.close(); clip = null }
        }
    }

    actual fun stop() { clip?.stop() }
}

@Composable
actual fun OnBack(enabled: Boolean, action: () -> Unit) = Unit

@Composable
actual fun MicrophonePermission() = Unit

actual suspend fun saveBytes(bytes: ByteArray, name: String, extension: String) {
    FileKit.openFileSaver(suggestedName = name, extension = extension)?.write(bytes)
}
