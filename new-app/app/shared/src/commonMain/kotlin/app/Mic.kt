package app

import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** Listens, stops by itself when you go quiet, and turns the speech into text on the PC. */
@Stable
class Mic(private val scope: CoroutineScope, private val state: AppState, private val hear: (String) -> Unit) {
    var recording by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var level by mutableStateOf(0f); private set
    var error by mutableStateOf("")
    private val recorder = Recorder()
    private var watch: Job? = null

    /** Ultron's own ears also check whose voice it is, when Voice ID is on. */
    var ultronEars = false

    /** Set when a held button is let go before the recording has begun. */
    private var released = false

    fun release() { released = true; finish() }

    fun toggle() { if (recording) finish() else start() }

    fun start() {
        if (recording || busy) return
        error = ""
        released = false
        state.stopSpeaking()
        scope.launch {
            try {
                recorder.start { level = it }
                recording = true
                if (released) finish()
                else if (ultronEars || state.micMode == "auto" || state.micMode == "handsfree") watch = scope.launch { stopWhenQuiet() }
            } catch (e: CancellationException) { throw e } catch (e: Throwable) { error = e.message ?: "The microphone did not start." }
        }
    }

    private suspend fun stopWhenQuiet() {
        val quiet = Silence()
        while (true) {
            delay(100)
            when (quiet.step(level)) { Silence.Say.GO_ON -> Unit; Silence.Say.DONE -> return finish(); Silence.Say.NOTHING -> return cancel() }
        }
    }

    fun cancel() { scope.launch { watch?.cancel(); recorder.stop(); recording = false; level = 0f } }

    fun finish() {
        if (!recording || busy) return
        busy = true
        scope.launch {
            watch?.cancel()
            try {
                val sound = recorder.stop()
                recording = false
                level = 0f
                if (sound == null || sound.bytes.size < 2000) return@launch
                val r = if (ultronEars) state.api.upload("/v1/speech/transcribe", "file", sound) else state.api.upload("/api/stt", "audio", sound)
                val text = r.str("text").trim()
                if (text.isNotEmpty()) hear(text) else error = if (r.str("ignored").isNotEmpty()) "That was not the owner's voice." else "I did not catch that."
            } catch (e: ApiError) { error = e.message.orEmpty() } finally { recording = false; busy = false }
        }
    }
}

/** Decides when a person has stopped talking. Called ten times a second with the loudness. */
class Silence(private val floorTicks: Int = 3) {
    enum class Say { GO_ON, DONE, NOTHING }

    private var ticks = 0
    private var noise = 0f
    private var talked = 0
    private var still = 0

    fun step(level: Float): Say {
        ticks++
        if (ticks <= floorTicks) { noise = maxOf(noise, level.coerceAtMost(.08f)); return Say.GO_ON }
        val loud = level > maxOf(.045f, noise * 2.2f)
        if (loud) { talked++; still = 0 } else still++
        return when {
            talked >= 2 && still >= 13 -> Say.DONE
            talked < 2 && ticks >= 80 -> Say.NOTHING
            ticks >= 600 -> Say.DONE
            else -> Say.GO_ON
        }
    }
}

@Composable
fun rememberMic(state: AppState, hear: (String) -> Unit): Mic {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(hear)
    val mic = remember { Mic(scope, state) { now(it) } }
    DisposableEffect(mic) { onDispose { if (mic.recording) state.scope.launch { mic.cancel() } } }
    MicrophonePermission()
    return mic
}
