package app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.*
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.init
import io.github.vinceglb.filekit.dialogs.openFileSaver
import io.github.vinceglb.filekit.write
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private lateinit var context: Context
private var askMicrophone: (() -> Unit)? = null
private var link = ""

/** Called once by the activity. */
fun ComponentActivity.showApp() {
    context = applicationContext
    link = intent?.dataString.orEmpty()
    FileKit.init(this)
    enableEdgeToEdge()
    setContent { App() }
}

actual object Platform {
    private const val ALIAS = "assistant"
    private val prefs by lazy { context.getSharedPreferences("secrets", Context.MODE_PRIVATE) }
    actual val device = Device.ANDROID
    actual val defaultBase = ""
    actual fun openedLink() = link.also { link = "" }

    /** The key stays in the phone's secure hardware; only encrypted text is stored. */
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val made = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        made.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build(),
        )
        return made.generateKey()
    }

    actual fun loadSecret(name: String): String = runCatching {
        val data = Base64.decode(prefs.getString(name, null) ?: return "", Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        cipher.doFinal(data, 12, data.size - 12).decodeToString()
    }.getOrDefault("")

    actual fun saveSecret(name: String, value: String) {
        if (value.isEmpty()) { prefs.edit().remove(name).apply(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit().putString(name, Base64.encodeToString(cipher.iv + cipher.doFinal(value.encodeToByteArray()), Base64.NO_WRAP)).apply()
    }
}

actual class Recorder {
    private var source: AudioRecord? = null
    private var reading: Deferred<ByteArray>? = null

    @SuppressLint("MissingPermission")
    actual suspend fun start(onLevel: (Float) -> Unit) {
        stop()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askMicrophone?.invoke()
            throw IllegalStateException("Allow the microphone, then press again.")
        }
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5)
        val r = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
        check(r.state == AudioRecord.STATE_INITIALIZED) { "The microphone did not start." }
        r.startRecording()
        source = r
        @OptIn(DelicateCoroutinesApi::class)
        reading = GlobalScope.async(Dispatchers.IO) {
            val all = ByteArrayOutputStream()
            val buffer = ByteArray(RATE / 5)
            while (r.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val n = r.read(buffer, 0, buffer.size)
                if (n <= 0) break
                all.write(buffer, 0, n)
                onLevel(loudness(buffer, n))
            }
            all.toByteArray()
        }
    }

    actual suspend fun stop(): Recording? {
        val r = source ?: return null
        source = null
        r.stop()
        val sound = reading?.await()
        r.release()
        return sound?.let { Recording(wav(it, RATE), "speech.wav", "audio/wav") }
    }
}

actual class Player {
    private var player: MediaPlayer? = null
    private var done: CompletableDeferred<Unit>? = null

    actual suspend fun play(wav: ByteArray) {
        val end = CompletableDeferred<Unit>()
        val p = MediaPlayer()
        player = p
        done = end
        try {
            p.setDataSource(Sound(wav))
            p.setOnCompletionListener { end.complete(Unit) }
            p.setOnErrorListener { _, _, _ -> end.complete(Unit); true }
            withContext(Dispatchers.IO) { p.prepare() }
            p.start()
            end.await()
        } finally { player = null; p.release() }
    }

    actual fun stop() { done?.complete(Unit) }

    private class Sound(private val data: ByteArray) : MediaDataSource() {
        override fun getSize() = data.size.toLong()
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val n = minOf(size, data.size - position.toInt())
            data.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }
        override fun close() = Unit
    }
}

@Composable
actual fun OnBack(enabled: Boolean, action: () -> Unit) = BackHandler(enabled, action)

@Composable
actual fun MicrophonePermission() {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    DisposableEffect(launcher) {
        askMicrophone = { launcher.launch(Manifest.permission.RECORD_AUDIO) }
        onDispose { askMicrophone = null }
    }
}

actual fun shrink(bytes: ByteArray): ByteArray = runCatching {
    val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
    val scale = minOf(1f, LARGEST_SIDE / maxOf(image.width, image.height).toFloat())
    if (scale == 1f && bytes.size < 1_500_000) return bytes
    val small = Bitmap.createScaledBitmap(image, (image.width * scale).toInt().coerceAtLeast(1), (image.height * scale).toInt().coerceAtLeast(1), true)
    ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
}.getOrDefault(bytes)

actual suspend fun saveBytes(bytes: ByteArray, name: String, extension: String) {
    FileKit.openFileSaver(suggestedName = name, extension = extension)?.write(bytes)
}
