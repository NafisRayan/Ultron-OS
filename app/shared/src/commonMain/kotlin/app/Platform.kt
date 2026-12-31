package app

import androidx.compose.runtime.Composable

enum class Device { DESKTOP, WEB, ANDROID, IOS }

/** The few things that each system does in its own way. */
expect object Platform {
    val device: Device

    /** Where the engine is when nobody chose an address. Empty: the server this page came from. */
    val defaultBase: String

    /** The web page's own address, so a pairing link can be read from it. Empty elsewhere. */
    fun openedLink(): String

    /** For keys. Encrypted by the system on phones; plain on desktop and in browsers. */
    fun loadSecret(name: String): String
    fun saveSecret(name: String, value: String)
}

val onPhone: Boolean get() = Platform.device == Device.ANDROID || Platform.device == Device.IOS

class Recording(val bytes: ByteArray, val fileName: String, val mime: String)

/** The microphone. */
expect class Recorder() {
    /** Asks for permission if needed. Throws with a message for the user. [onLevel] gets 0..1 while recording. */
    suspend fun start(onLevel: (Float) -> Unit)
    suspend fun stop(): Recording?
}

/** Plays WAV sound. */
expect class Player() {
    /** Returns when the sound ends or [stop] is called. */
    suspend fun play(wav: ByteArray)
    fun stop()
}

/** The system's Back gesture, on Android. */
@Composable
expect fun OnBack(enabled: Boolean, action: () -> Unit)

/** Asks for the microphone on systems that need a screen for that. */
@Composable
expect fun MicrophonePermission()

/** Makes a photo small enough to send: at most 1568 pixels wide or high, as JPEG. Returns [bytes] itself when it can't. */
expect fun shrink(bytes: ByteArray): ByteArray

/** Lets the person choose where to save a file. In a browser it is downloaded. */
expect suspend fun saveBytes(bytes: ByteArray, name: String, extension: String)

const val LARGEST_SIDE = 1568

/** 16-bit mono sound as a WAV file. */
fun wav(pcm: ByteArray, rate: Int): ByteArray {
    fun le(n: Int, size: Int) = ByteArray(size) { (n shr (8 * it)).toByte() }
    return "RIFF".encodeToByteArray() + le(36 + pcm.size, 4) + "WAVEfmt ".encodeToByteArray() + le(16, 4) + le(1, 2) + le(1, 2) +
        le(rate, 4) + le(rate * 2, 4) + le(2, 2) + le(16, 2) + "data".encodeToByteArray() + le(pcm.size, 4) + pcm
}

/** Loudness from 0 to 1 of 16-bit sound. Normal speech near a microphone gives 0.1 to 0.6. */
fun loudness(pcm: ByteArray, size: Int): Float {
    if (size < 2) return 0f
    var sum = 0.0
    for (i in 0 until size - 1 step 2) {
        val v = ((pcm[i + 1].toInt() shl 8) or (pcm[i].toInt() and 0xFF)) / 32768.0
        sum += v * v
    }
    return (kotlin.math.sqrt(sum / (size / 2)) * 5).toFloat().coerceAtMost(1f)
}

const val RATE = 16_000
