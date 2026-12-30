@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app

import androidx.compose.runtime.Composable
import com.russhwolf.settings.ExperimentalSettingsImplementation
import com.russhwolf.settings.KeychainSettings
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.write
import kotlinx.cinterop.*
import kotlinx.coroutines.*
import platform.AVFAudio.*
import platform.CoreAudioTypes.kAudioFormatLinearPCM
import platform.Foundation.*
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.math.pow

actual object Platform {
    @OptIn(ExperimentalSettingsImplementation::class)
    private val keychain by lazy { KeychainSettings(service = "app.assistant") }
    actual val device = Device.IOS
    actual val defaultBase = ""
    actual fun openedLink() = ""
    actual fun loadSecret(name: String) = keychain.getString(name, "")
    actual fun saveSecret(name: String, value: String) = if (value.isEmpty()) keychain.remove(name) else keychain.putString(name, value)
}

private fun NSData.copied(): ByteArray = ByteArray(length.toInt()).also { out -> if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) } }
private fun ByteArray.data(): NSData = if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

actual class Recorder {
    private var recorder: AVAudioRecorder? = null
    private var meter: Job? = null
    private val file = NSURL.fileURLWithPath(NSTemporaryDirectory() + "speech.wav")

    actual suspend fun start(onLevel: (Float) -> Unit) {
        stop()
        val session = AVAudioSession.sharedInstance()
        val allowed = suspendCancellableCoroutine { c -> session.requestRecordPermission { c.resume(it) } }
        check(allowed) { "Allow the microphone in Settings to speak." }
        session.setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionCategoryOptionDefaultToSpeaker, null)
        session.setActive(true, null)
        val format = mapOf<Any?, Any>(
            AVFormatIDKey to kAudioFormatLinearPCM.toInt(), AVSampleRateKey to RATE.toDouble(), AVNumberOfChannelsKey to 1,
            AVLinearPCMBitDepthKey to 16, AVLinearPCMIsFloatKey to false, AVLinearPCMIsBigEndianKey to false,
        )
        val r = AVAudioRecorder(file, format, null)
        r.meteringEnabled = true
        check(r.record()) { "The microphone did not start." }
        recorder = r
        meter = MainScope().launch {
            while (isActive) {
                r.updateMeters()
                onLevel((10f.pow(r.averagePowerForChannel(0u) / 20) * 5).coerceIn(0f, 1f))
                delay(100)
            }
        }
    }

    actual suspend fun stop(): Recording? {
        val r = recorder ?: return null
        recorder = null
        meter?.cancel()
        r.stop()
        val sound = NSData.dataWithContentsOfURL(file)?.copied()
        NSFileManager.defaultManager.removeItemAtURL(file, null)
        return sound?.let { Recording(it, "speech.wav", "audio/wav") }
    }
}

actual class Player {
    private var player: AVAudioPlayer? = null

    actual suspend fun play(wav: ByteArray) {
        AVAudioSession.sharedInstance().setCategory(AVAudioSessionCategoryPlayAndRecord, AVAudioSessionCategoryOptionDefaultToSpeaker, null)
        val p = AVAudioPlayer(wav.data(), null)
        player = p
        p.play()
        try { while (p.playing) delay(50) } finally { p.stop() }
    }

    actual fun stop() { player?.stop() }
}

/** iOS has no Back button; the menu at the bottom is always there. */
@Composable
actual fun OnBack(enabled: Boolean, action: () -> Unit) = Unit

@Composable
actual fun MicrophonePermission() = Unit

actual suspend fun saveBytes(bytes: ByteArray, name: String, extension: String) {
    FileKit.openFileSaver(suggestedName = name, extension = extension)?.write(bytes)
}
