package app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource
import kotlin.time.Clock

/** [photo] is the name of a picture on Unsplash, the same ones as in JARVIS. */
class Tool(
    val group: String, val title: String, val tags: String, val seed: String, val hue: Int, val to: View? = null, val tab: String = "", val research: Boolean = false, val photo: String = "",
) { val tagList get() = tags.split(", ") }

/** The same catalog as JARVIS, plus Ultron's own screens. */
val TOOLS = listOf(
    Tool("RESEARCH", "NEWS HEADLINES", "RSS, LIVE", "Give me the latest news headlines.", 205, photo = "1504711434969-e33886168f5c"),
    Tool("RESEARCH", "WEB SEARCH", "FREE, SOURCES", "Search the web for ", 220, photo = "1553484771-371a605b060b"),
    Tool("RESEARCH", "DEEP RESEARCH", "MULTI-STEP, CITED", "Do deep research on ", 235, research = true, photo = "1481627834876-b7833e8f5570"),
    Tool("RESEARCH", "READ ANY PAGE", "URL, TEXT", "Read this page and summarize it: ", 190, photo = "1544716278-ca5e3f4abd8c"),
    Tool("GENERATE", "IMAGE GENERATION", "FREE ART, MODEL", "Generate an image of ", 290, photo = "1541701494587-cb58502866ab"),
    Tool("GENERATE", "VIDEO GENERATION", "NEEDS PROVIDER", "Generate a short video of ", 310, photo = "1492691527719-9d1e07e534b4"),
    Tool("GENERATE", "FILM MAKER", "SCENES, NEEDS PROVIDER", "Make a short film about ", 325),
    Tool("GENERATE", "QUIZ ME", "PLAYABLE", "Make me a quiz about ", 270, photo = "1517048676732-d65bc937f952"),
    Tool("GENERATE", "WRITING PAD", "IMPROVE, TRANSLATE", "", 255, View.DATA),
    Tool("KNOWLEDGE", "LONG-TERM MEMORY", "PRIVATE", "What do you remember about me?", 160, photo = "1543286386-713bdd548da4"),
    Tool("KNOWLEDGE", "DOCUMENT SEARCH", "YOUR FILES", "Search my documents for ", 145, photo = "1455390582262-044cdead277a"),
    Tool("KNOWLEDGE", "SKILLS", "INSTALLABLE", "List your installed skills.", 130, photo = "1522202176988-66273c2fd55f"),
    Tool("LIFE", "TO-DOS & NOTES", "SAVED", "What's on my todo list?", 40, photo = "1499750310107-5fef28a66643"),
    Tool("LIFE", "REMINDERS", "ON TIME", "Remind me to ", 28, photo = "1454165804606-c3d57bc86b40"),
    Tool("LIFE", "SCHEDULED AGENTS", "DAILY", "Schedule a daily digest at 9am.", 16, photo = "1519389950473-47ba0277781c"),
    Tool("LIFE", "AUTOMATIONS", "WHEN/THEN", "Create an automation that ", 4, photo = "1550745165-9bc0b252726f"),
    Tool("CONNECT", "GMAIL", "READ, ASKS TO SEND", "Check my recent email.", 350, photo = "1563986768609-322da13575f3"),
    Tool("CONNECT", "CALENDAR", "READ, CREATE", "What's on my calendar?", 215, photo = "1434626881859-194d67b2b86f"),
    Tool("CONNECT", "TASKS", "LIST, ADD", "What tasks do I have?", 200, photo = "1531482615713-2afd69097998"),
    Tool("CONNECT", "CONNECTIONS", "TELEGRAM, SERVICES", "", 175, View.CONTROL, "connections"),
    Tool("PC", "VOICE & PILOT", "HANDS-FREE", "", 0, View.VOICE),
    Tool("PC", "AGENTS", "BACKGROUND", "", 330, View.CONTROL, "agents"),
    Tool("PC", "DASHBOARD", "ENERGY, COST", "", 95, View.CONTROL, "dashboard"),
    Tool("SYSTEM", "WEATHER", "OPEN-METEO", "What's the weather?", 195, photo = "1506905925346-21bda4d32df4"),
    Tool("SYSTEM", "BACKUP & USAGE", "JSON, 30-DAY", "", 240, View.SETTINGS, "system", photo = "1451188502541-13943edb6acb"),
)

fun findTools(query: String) = query.trim().let { q -> TOOLS.filter { q.isEmpty() || listOf(it.title, it.group, it.tags).any { s -> s.contains(q, true) } } }

@Composable
fun ToolsScreen(state: AppState, active: Boolean, modifier: Modifier) {
    val open = { t: Tool ->
        state.toolList = false
        if (t.to != null) state.go(t.to, t.tab) else { state.chat.fresh(); state.chat.start(t.seed, t.research); state.go(View.CHAT) }
    }
    val phone = LocalWindow.current < 640.dp
    Box(modifier.background(C.canvas)) {
        TileGrid(state, active && !state.toolList, open)
        Header(state)
        val shown by animateFloatAsState(if (state.toolList) 1f else 0f, tween(450, easing = EASE))
        if (state.toolList || shown > 0f) ToolList(state, Modifier.graphicsLayer { alpha = shown; translationY = size.height * .03f * (1 - shown) }, open)
        ViewButtons(state, Modifier.align(Alignment.BottomStart).safeDrawingPadding().padding(start = if (phone) 12.dp else 18.dp, bottom = if (phone) 84.dp else 38.dp))
    }
}

/** Grid or list, bottom left. */
@Composable
private fun ViewButtons(state: AppState, modifier: Modifier) {
    val phone = LocalWindow.current < 640.dp
    val size = if (phone) 44.dp else 54.dp
    val x by animateDpAsState(if (state.toolList) size else 0.dp, tween(350, easing = EASE))
    Box(modifier.clip(CircleShape).background(C.chrome).padding(if (phone) 2.dp else 3.dp)) {
        Box(Modifier.offset(x = x).size(size).clip(CircleShape).background(C.ink))
        Row {
            listOf(false to "Grid view", true to "List view").forEach { (list, name) ->
                Box(
                    Modifier.size(size).clip(CircleShape).clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { state.toolList = list }
                        .semantics { contentDescription = name; selected = state.toolList == list },
                    Alignment.Center,
                ) { Ico(if (list) Icons.List else Icons.Grid, if (phone) 16.dp else 20.dp, if (state.toolList == list) Color.Black else C.muted) }
            }
        }
    }
}

/** Logo, sound, what it is, two clocks, and the ways to Data, Settings and a talk. */
@Composable
private fun Header(state: AppState) {
    val w = LocalWindow.current
    val phone = w < 640.dp
    val big = w >= 1536.dp
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(260.dp).background(Brush.verticalGradient(listOf(C.canvas.copy(alpha = .8f), C.canvas.copy(alpha = .4f), Color.Transparent))))
        Row(
            Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = if (big) 44.dp else if (phone) 12.dp else 24.dp).padding(top = if (big) 28.dp else if (phone) 14.dp else 16.dp),
            Arrangement.spacedBy(if (phone) 8.dp else 22.dp), Alignment.CenterVertically,
        ) {
            val high = if (big) 104.dp else if (phone) 60.dp else 72.dp
            Box(Modifier.height(high), Alignment.Center) { Image(painterResource(Res.drawable.logo), PRODUCT, Modifier.size(high * .58f)) }
            SoundButton(state)
            if (w >= 1280.dp) Txt("$PRODUCT IS A PERSONAL AI THAT LISTENS, RESEARCHES AND ACTS FOR YOU.", Modifier.width(230.dp), T.small.copy(fontWeight = FontWeight.Medium, lineHeight = 17.sp))
            Spacer(Modifier.weight(1f))
            if (w >= 1024.dp) Clocks()
            SidePill(state, false)
            val touch = remember { MutableInteractionSource() }
            Box(
                Modifier.press(touch) { state.go(View.CHAT); state.chat.talk++ }.clip(CircleShape).background(C.ink)
                    .semantics { contentDescription = "Let's Talk" }
                    .padding(horizontal = if (big) 30.dp else if (phone) 14.dp else 24.dp, vertical = if (big) 21.dp else if (phone) 12.dp else 14.dp),
            ) { Txt(if (w < 360.dp) "Talk" else "Let's Talk", style = T.button.copy(fontSize = if (big) 17.sp else if (phone) 14.sp else 15.sp, lineHeight = if (big) 24.sp else if (phone) 20.sp else 21.sp), color = Color.Black, lines = 1) }
        }
    }
}

@Composable
private fun SoundButton(state: AppState) {
    val on = state.sound
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    val base = Modifier.clickable(touch, null, role = Role.Switch) { state.toggleSound() }.semantics { contentDescription = "Sound"; selected = on }
    if (LocalWindow.current < 640.dp) {
        Box(base.size(40.dp), Alignment.Center) { Ico(if (on) Icons.Speaker else Icons.Mute, 20.dp, if (on) C.ink else C.muted) }
        return
    }
    Row(base, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // The bars move only while there is a voice to hear, so a quiet page costs no power.
            val moving = on && state.speaking
            repeat(4) { i ->
                val glow = if (moving) rememberInfiniteTransition().animateFloat(.25f, 1f, infiniteRepeatable(tween(450, easing = EaseInOut), RepeatMode.Reverse, StartOffset(i * 150))).value else if (on) 1f else .5f
                Box(Modifier.size(3.dp).graphicsLayer { alpha = glow }.clip(RoundedCornerShape(1.dp)).background(C.muted))
            }
        }
        Txt("SOUND [${if (on) "ON" else "OFF"}]", style = T.small, color = if (hover) C.ink else C.muted, lines = 1)
    }
}

@Composable
private fun Clocks() {
    val now by produceState(Clock.System.now().toEpochMilliseconds()) { while (true) { delay(10_000); value = Clock.System.now().toEpochMilliseconds() } }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf(Triple("LONDON, UK", londonOffset(now), C.ink), Triple("AUCKLAND, NZ", aucklandOffset(now), C.muted)).forEach { (city, hours, color) ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(17.dp)) { Box(Modifier.size(7.dp).clip(CircleShape).background(color)) }
                Txt(city, Modifier.width(108.dp), T.small, color, 1)
                Txt(clockAt(now, hours), Modifier.width(64.dp), T.small.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "\"tnum\""), color, 1)
                Txt(if (hours == 0) "GMT" else "GMT+$hours", Modifier.width(56.dp), T.small, color, 1)
            }
        }
    }
}

/** Every tool on one page, in groups, with a search field. */
@Composable
private fun ToolList(state: AppState, modifier: Modifier, open: (Tool) -> Unit) = Box(modifier.fillMaxSize().background(C.canvas)) {
    var query by remember { mutableStateOf("") }
    val w = LocalWindow.current
    val phone = w < 640.dp
    val wide = w >= 768.dp
    val found = findTools(query)
    Box(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).safeDrawingPadding().padding(horizontal = if (w >= 1024.dp) 44.dp else if (phone) 20.dp else 24.dp)
            .padding(top = if (w >= 1024.dp) 150.dp else if (phone) 96.dp else 130.dp, bottom = if (w >= 1024.dp) 120.dp else 160.dp),
        Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = 1199.dp).fillMaxWidth()) {
            val count = @Composable { m: Modifier -> Txt("${found.size} tool${if (found.size == 1) "" else "s"}", m, T.large, C.muted) }
            val search = @Composable { m: Modifier -> Field(query, { query = it }, placeholder = "Search tools", modifier = m) }
            if (phone) Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                PageTitle("All tools"); count(Modifier); search(Modifier)
            } else Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                PageTitle("All tools", Modifier.alignByBaseline()); count(Modifier.alignByBaseline().weight(1f)); search(Modifier.width(280.dp).align(Alignment.Bottom))
            }
            Spacer(Modifier.height(if (w >= 1024.dp) 54.dp else 40.dp))
            Rule()
            if (found.isEmpty()) Txt("No tools match.", Modifier.padding(vertical = 16.dp), T.large)
            found.groupBy { it.group }.forEach { (group, tools) ->
                Txt(group, Modifier.padding(top = if (wide) 78.dp else 48.dp, bottom = if (wide) 26.dp else 18.dp).semantics { heading() }, T.group)
                tools.forEach { ToolRow(it, wide, open); Rule() }
            }
        }
    }
    IconBtn(Icons.Close, "Close tools list", Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(if (phone) 16.dp else 24.dp), 40.dp) { state.toolList = false }
}

@Composable
private fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(C.soft))

@Composable
private fun ToolRow(tool: Tool, wide: Boolean, open: (Tool) -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    val row = Modifier.fillMaxWidth().background(if (hover) C.raised else Color.Transparent).clickable(touch, null, role = Role.Button) { open(tool) }.padding(10.dp, 14.dp)
    val tags = @Composable { m: Modifier -> FlowRow(m, Arrangement.spacedBy(6.dp), Arrangement.spacedBy(6.dp)) { tool.tagList.forEach { Badge(it, Mark.OUTLINE) } } }
    if (wide) Row(row, verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(.196f))
        Txt(tool.title, Modifier.weight(.215f), T.strong, lines = 1)
        tags(Modifier.weight(.449f))
        Box(Modifier.weight(.14f), Alignment.CenterEnd) { Txt(PRODUCT, style = T.row, color = C.muted, lines = 1) }
    } else Column(row, Arrangement.spacedBy(10.dp)) {
        Txt(tool.title, style = T.strong)
        Row(verticalAlignment = Alignment.Bottom) { tags(Modifier.weight(1f)); Txt(PRODUCT, style = T.row, color = C.muted, lines = 1) }
    }
}
