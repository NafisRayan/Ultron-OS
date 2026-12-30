package app

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val GUIDE = listOf(
    "🎙️ Voice" to "Tap the mic and talk. The Voice page keeps listening after each reply.",
    "🧠 Memory" to "Say “remember that…” — $PRODUCT recalls it in every chat.",
    "📁 Projects" to "Give a set of chats their own instructions and documents.",
    "🎭 Personas" to "Different personalities with their own voice and memory.",
    "🔎 Deep research" to "Switch to Research mode for multi-step cited answers.",
    "✍️ Writing" to "Improve, shorten or translate text in Data → Write.",
    "🎨 Images" to "Ask for an image; open the gallery to restyle or download.",
    "📱 Devices" to "Pair your phone with a QR code and send clipboard between devices.",
    "⏰ Automations" to "Reminders, scheduled briefings and webhook-triggered rules.",
    "🔌 MCP" to "Connect MCP servers to give $PRODUCT new tools.",
)

/** What it can do, in ten short notes, and a place to ask. */
@Composable
fun Guide(state: AppState, close: () -> Unit) {
    Sheet(word("guide.title"), close, width = 672.dp) {
        val two = LocalWindow.current >= 640.dp
        GUIDE.chunked(if (two) 2 else 1).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { pair.forEach { (name, text) -> Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { Txt(name, style = T.large); Hint(text) } } }
        }
        var question by remember { mutableStateOf("") }
        var answer by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val ask = {
            if (question.isNotBlank() && !busy) scope.launch {
                busy = true
                answer = try { state.api.post("/api/guide", obj("question" to question.take(500))).str("answer") } catch (e: ApiError) { e.message.orEmpty() }
                busy = false
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(question, { question = it }, placeholder = word("guide.ask"), modifier = Modifier.weight(1f), onEnter = { ask() })
            Btn("Ask", look = Look.MAIN, enabled = question.isNotBlank() && !busy) { ask() }
        }
        if (busy) Busy()
        if (answer.isNotEmpty()) Md(answer)
    }
}
