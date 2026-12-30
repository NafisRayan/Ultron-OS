package app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

/** The views, stacked. Tools and Chat stay alive in the background; the others load again when you come back. */
@Composable
fun Shell(state: AppState) = Box(Modifier.fillMaxSize()) {
    val narrow = LocalWindow.current < 768.dp
    val page = Modifier.fillMaxSize()
    Stage(state.view == View.TOOLS, true, 40.dp, (-30).dp) { ToolsScreen(state, state.view == View.TOOLS, page) }
    Stage(state.view == View.CHAT, true, 40.dp, (-30).dp) { ChatScreen(state, narrow, page) }
    Stage(state.view == View.VOICE, false, 40.dp, (-30).dp) { VoiceScreen(state, narrow, page) }
    Stage(state.view == View.CONTROL, false, 30.dp, (-24).dp) { ControlScreen(state, narrow, page) }
    Stage(state.view == View.DATA, false, 30.dp, (-24).dp) { DataScreen(state, narrow, page) }
    Stage(state.view == View.SETTINGS, false, 30.dp, (-24).dp) { SettingsScreen(state, narrow, page) }
    Nav(state)
}

/** One view. It fades and slides in from the upper right. While hidden it is not placed, so nothing in it can be pressed or read aloud. */
@Composable
private fun Stage(active: Boolean, keep: Boolean, dx: Dp, dy: Dp, content: @Composable () -> Unit) {
    val shown = remember { Animatable(if (active) 1f else 0f) }
    var seen by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (active) seen = true
        shown.animateTo(if (active) 1f else 0f, tween(450, easing = EASE))
        if (!active && !keep) seen = false
    }
    if (!seen && !active) return
    val hidden by remember { derivedStateOf { shown.value == 0f } }
    Box(
        Modifier.zIndex(if (active) 1f else 0f).fillMaxSize().layout { inner, limits ->
            val p = inner.measure(limits)
            layout(p.width, p.height) { if (active || !hidden) p.place(0, 0) }
        }.graphicsLayer {
            alpha = shown.value
            translationX = dx.toPx() * (1 - shown.value)
            translationY = dy.toPx() * (1 - shown.value)
        },
    ) { content() }
}

/** A row where a white pill slides behind the chosen item. */
@Composable
private fun <K> SlidingPill(items: List<Pair<K, String>>, active: K?, pad: Dp, item: Dp, high: Dp, font: TextUnit, back: Color, modifier: Modifier = Modifier, onPick: (K) -> Unit) {
    val places = remember { mutableStateMapOf<Int, IntRect>() }
    val at = items.indexOfFirst { it.first == active }
    val target = places[at]
    val density = LocalDensityNow()
    val left by animateDpAsState(with(density) { (target?.left ?: 0).toDp() }, tween(400, easing = EASE))
    val width by animateDpAsState(with(density) { (target?.width ?: 0).toDp() }, tween(400, easing = EASE))
    Box(modifier.clip(CircleShape).background(back).padding(pad)) {
        // Measured from the left, also in Arabic, where a plain offset counts from the right.
        if (target != null) Box(Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset(x = left).width(width).height(high).clip(CircleShape).background(C.ink))
        Row {
            items.forEachIndexed { i, (k, name) ->
                val on = i == at
                val touch = remember { MutableInteractionSource() }
                val color by animateColorAsState(if (on) Color.Black else C.ink, tween(300))
                Box(
                    Modifier.onPlaced { places[i] = IntRect(it.positionInParent().round(), it.size) }.height(high).clip(CircleShape)
                        .clickable(touch, null, role = Role.Tab) { onPick(k) }.semantics { selected = on }.padding(horizontal = item),
                    Alignment.Center,
                ) { Txt(name, style = T.body.copy(fontSize = font, fontWeight = FontWeight.Medium), color = color, lines = 1) }
            }
        }
    }
}

@Composable
private fun LocalDensityNow() = androidx.compose.ui.platform.LocalDensity.current

private fun Float.between(low: Float, high: Float) = coerceIn(low, high)

/** The floating menu: bottom centre, or at the foot of the chat list. On Data and Settings a second one takes its place, top right. */
@Composable
private fun Nav(state: AppState) = Box(Modifier.zIndex(3f).fillMaxSize().safeDrawingPadding()) {
    val window = LocalWindow.current
    val vw = window.value / 100
    val side = state.view == View.DATA || state.view == View.SETTINGS
    val docked = state.view == View.CHAT && state.sidebar && window >= 1024.dp
    val dock by animateFloatAsState(if (docked) 1f else 0f, tween(500, easing = EASE))
    val gone by animateFloatAsState(if (side || state.view == View.TOOLS && state.toolList) 1f else 0f, tween(500, easing = EASE))
    val hidden by remember { derivedStateOf { gone == 1f } }
    val low = if (window < 640.dp) 16f else 38f
    if (!hidden) SlidingPill(
        listOf(View.TOOLS, View.CHAT, View.VOICE, View.CONTROL).map { it to it.label }, state.view, if (docked) 4.dp else (vw * .5f).between(3f, 6f).dp,
        if (docked) 14.dp else (vw * 2).between(10f, 26f).dp, if (docked) 34.dp else (vw * 3.6f).between(34f, 52f).dp, if (docked) 12.sp else (vw * 1.4f).between(12f, 16f).sp,
        if (state.view == View.TOOLS) Color(0xD9303030) else C.pill,
        Modifier.layout { inner, limits ->
            val p = inner.measure(limits.copy(minWidth = 0, minHeight = 0))
            layout(limits.maxWidth, limits.maxHeight) {
                val middle = (limits.maxWidth - p.width) / 2f
                val x = middle + (18.dp.toPx() - middle) * dock
                p.place(x.roundToInt(), (limits.maxHeight - p.height - (low + (16 - low) * dock).dp.toPx()).roundToInt())
            }
        }.graphicsLayer { alpha = 1 - gone },
    ) { state.go(it) }
    if (side) SidePill(state, true, Modifier.align(Alignment.TopEnd).padding(top = if (window < 768.dp) 24.dp else 32.dp, end = if (window < 768.dp) 20.dp else 44.dp))
}

/** Data and Settings, reached from the top right corner. */
@Composable
fun SidePill(state: AppState, alone: Boolean, modifier: Modifier = Modifier) {
    val window = LocalWindow.current
    val views = listOfNotNull(View.TOOLS.takeIf { alone }, View.DATA, View.SETTINGS)
    val (font, high) = when { window >= 1536.dp -> 16.sp to 52.dp; window >= 640.dp -> 15.sp to 44.dp; else -> 13.sp to 38.dp }
    val pad = when { window >= 1536.dp -> 24.dp; window >= 640.dp -> 20.dp; alone -> 16.dp; else -> 10.dp }
    Row(modifier.clip(CircleShape).background(if (alone) C.pill else Color(0xD9303030)).padding(4.dp)) {
        views.forEach { v ->
            val on = v == state.view
            val touch = remember { MutableInteractionSource() }
            val hover by touch.collectIsHoveredAsState()
            val lit = on || hover
            val back by animateColorAsState(if (lit) C.ink else Color.Transparent, tween(250))
            Box(Modifier.height(high).clip(CircleShape).background(back).clickable(touch, null, role = Role.Tab) { state.go(v) }.semantics { selected = on }.padding(horizontal = pad), Alignment.Center) {
                Txt(v.label, style = T.body.copy(fontSize = font, fontWeight = FontWeight.Medium), color = if (lit) Color.Black else C.ink, lines = 1)
            }
        }
    }
}

@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) = Txt(text, modifier.semantics { heading() }, T.pageTitle(LocalWindow.current))

/** A scrolling page with a poster-sized title. On wide windows the sections stand in two columns. */
@Composable
fun Page(title: String, narrow: Boolean, modifier: Modifier, head: (@Composable () -> Unit)? = null, space: Dp = 30.dp, foot: (@Composable () -> Unit)? = null, sections: List<@Composable () -> Unit>) {
    val window = LocalWindow.current
    val phone = window < 640.dp
    val topPill = title == "Data" || title == "Settings"
    Column(
        modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(horizontal = if (phone) 15.dp else 30.dp)
            .padding(top = if (phone) (if (topPill) 88.dp else 40.dp) else 40.dp, bottom = 120.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 1199.dp).fillMaxWidth(), Arrangement.spacedBy(space)) {
            PageTitle(title)
            head?.invoke()
            key(title, sections.size) { Masonry(window >= 810.dp, sections = sections) }
            foot?.invoke()
        }
    }
}

/** A short message in the corner, sometimes with a way back. */
@Composable
fun Toast(state: AppState, modifier: Modifier) {
    val phone = LocalWindow.current < 640.dp
    AnimatedVisibility(state.message.isNotEmpty(), modifier.safeDrawingPadding().padding(if (phone) 16.dp else 24.dp).padding(bottom = if (phone) 60.dp else 0.dp), slideInVertically(tween(400, easing = EASE)) { it } + fadeIn(), slideOutVertically(tween(300)) { it } + fadeOut()) {
        // The last words stay while the box leaves.
        var words by remember { mutableStateOf(state.message) }
        if (state.message.isNotEmpty()) words = state.message
        Row(
            Modifier.widthIn(max = 356.dp).then(if (phone) Modifier.fillMaxWidth() else Modifier.width(356.dp)).shadow(12.dp, RoundedCornerShape(15.dp)).clip(RoundedCornerShape(15.dp)).background(C.card)
                .border(1.dp, C.hover, RoundedCornerShape(15.dp)).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Ico(if (state.messageBad) Icons.Alert else Icons.Check, 16.dp)
            Txt(words, Modifier.weight(1f), T.small.copy(fontWeight = FontWeight.Medium))
            state.undo?.let { back -> Btn("Undo", look = Look.MAIN, small = true) { state.clearToast(); back() } }
        }
    }
}
