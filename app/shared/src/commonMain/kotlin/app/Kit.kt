package app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

/** Controls are one step lighter than the surface they stand on: the page itself, or a card. */
class Layer(val control: Color, val hover: Color)
val OnPage = Layer(C.card, C.raised)
val OnCard = Layer(C.raised, C.hover)
val LocalLayer = compositionLocalOf { OnPage }

@Composable
fun Raised(content: @Composable () -> Unit) = CompositionLocalProvider(LocalLayer provides OnCard, content = content)

@Composable
fun Txt(text: String, modifier: Modifier = Modifier, style: TextStyle = T.body, color: Color = C.ink, lines: Int = Int.MAX_VALUE) =
    Text(text, modifier, color = color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Txt(text, modifier, T.body, C.muted)

/** Dates, counts and other facts about a row. */
@Composable
fun Meta(text: String, modifier: Modifier = Modifier) = Txt(text, modifier, T.small, C.muted)

@Composable
fun Ico(icon: ImageVector, size: Dp = 16.dp, color: Color = C.ink, modifier: Modifier = Modifier) = Icon(icon, null, modifier.size(size), color)

/** A press makes a button a little smaller. */
@Composable
fun Modifier.press(touch: MutableInteractionSource, enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier {
    val down by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down && enabled) .96f else 1f, tween(200))
    return graphicsLayer { scaleX = scale; scaleY = scale }.clickable(touch, null, enabled, role = role, onClick = onClick)
}

enum class Look { MAIN, QUIET, PLAIN, DANGER, GLASS }

@Composable
fun Btn(text: String, icon: ImageVector? = null, look: Look = Look.QUIET, enabled: Boolean = true, modifier: Modifier = Modifier, small: Boolean = false, start: Boolean = false, tail: ImageVector? = null, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    val on = LocalLayer.current
    val back by animateColorAsState(
        when (look) {
            Look.MAIN -> if (hover) C.ink.copy(alpha = .9f) else C.ink
            Look.QUIET, Look.DANGER -> if (hover) on.hover else on.control
            Look.PLAIN -> if (hover) C.raised else Color.Transparent
            Look.GLASS -> if (hover) C.raised else C.raised.copy(alpha = .8f)
        }, tween(200),
    )
    val ink = when (look) { Look.MAIN -> Color.Black; Look.DANGER -> C.bad; else -> C.ink }
    Row(
        modifier.press(touch, enabled, onClick = onClick).alpha(if (enabled) 1f else .4f).clip(CircleShape).background(back)
            .height(if (small) 36.dp else 44.dp).padding(horizontal = if (small) 14.dp else 15.dp),
        Arrangement.spacedBy(if (small) 6.dp else 8.dp, if (start) Alignment.Start else Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Ico(icon, 16.dp, ink)
        Txt(text, Modifier.weight(1f, false), T.button, ink, 1)
        if (tail != null) Ico(tail, 16.dp, ink)
    }
}

/** A round button with a name that shows when the mouse rests on it. Full-size ones have a background, small ones do not. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IconBtn(
    icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = if (onPhone) 44.dp else 40.dp, back: Color = Color.Unspecified, color: Color = C.ink,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    val on = LocalLayer.current
    val base = if (back.isSpecified) back else if (size >= 40.dp) on.control else Color.Transparent
    val over = when (base) { Color.Transparent -> C.raised; C.ink -> C.ink.copy(alpha = .9f); on.control -> on.hover; else -> base }
    val shown by animateColorAsState(if (hover && enabled) over else base, tween(200))
    // TooltipBox does not hand its modifier to the parent layout, so "align" needs a box of its own.
    Box(modifier) {
        TooltipBox(
            TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above, 6.dp),
            { Box(Modifier.clip(RoundedCornerShape(6.dp)).background(C.raised).padding(10.dp, 8.dp)) { Txt(label, style = T.small.copy(fontWeight = FontWeight.Medium)) } },
            rememberTooltipState(), focusable = false,
        ) {
            Box(
                Modifier.press(touch, enabled, onClick = onClick).alpha(if (enabled) 1f else .4f).size(size).clip(CircleShape).background(shown).semantics { contentDescription = label },
                Alignment.Center,
            ) { Ico(icon, if (size < 28.dp) 12.dp else 16.dp, color) }
        }
    }
}

@Composable
fun Section(title: String, hint: String = "", modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val pad = if (LocalWindow.current < 640.dp) 20.dp else 24.dp
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.card).padding(pad), Arrangement.spacedBy(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                Txt(title, Modifier.semantics { heading() }, T.title)
                if (hint.isNotEmpty()) Hint(hint)
            }
            if (action != null) Raised(action)
        }
        Raised { Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(gap), content = content) }
    }
}

/** A coloured card. At most one or two on a page. */
@Composable
fun Spotlight(tone: Tone, title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(tone.brush).padding(30.dp), Arrangement.spacedBy(20.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Txt(title, Modifier.weight(1f).semantics { heading() }, T.heading)
        action?.invoke()
    }
    content()
}

@Composable
fun Label(text: String) = Txt(text, style = T.row.copy(fontWeight = FontWeight.Medium))

@Composable
fun Field(
    value: String, onChange: (String) -> Unit, label: String = "", placeholder: String = "", modifier: Modifier = Modifier, secret: Boolean = false,
    lines: Int = 1, number: Boolean = false, help: String = "", onEnter: (() -> Unit)? = null, name: String = "",
) = Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    if (label.isNotEmpty()) Label(label)
    val touch = remember { MutableInteractionSource() }
    val focus by touch.collectIsFocusedAsState()
    val edge by animateColorAsState(if (focus) C.link else C.line, tween(150))
    val shape = RoundedCornerShape(10.dp)
    val back = LocalLayer.current.control
    BasicTextField(
        value, onChange,
        Modifier.fillMaxWidth().semantics { contentDescription = name.ifEmpty { label.ifEmpty { placeholder } } },
        textStyle = T.body.copy(fontSize = if (onPhone) 16.sp else 15.sp), singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 14, interactionSource = touch,
        cursorBrush = SolidColor(C.ink), visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else if (number) KeyboardType.Number else KeyboardType.Text,
            imeAction = if (onEnter != null) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = KeyboardActions(onDone = { onEnter?.invoke() }),
        decorationBox = { inner ->
            Box(
                Modifier.clip(shape).background(back).border(1.dp, edge, shape).defaultMinSize(minHeight = if (lines == 1) 44.dp else 80.dp).padding(14.dp, 10.dp),
                if (lines == 1) Alignment.CenterStart else Alignment.TopStart,
            ) { if (value.isEmpty()) Txt(placeholder, color = C.muted, lines = lines); inner() }
        },
    )
    if (help.isNotEmpty()) Hint(help)
}

@Composable
fun Knob(on: Boolean, small: Boolean = false) {
    val w = if (small) 24.dp else 40.dp
    val h = if (small) 14.dp else 24.dp
    val thumb = if (small) 12.dp else 20.dp
    val move by animateDpAsState(if (on) w - thumb - (h - thumb) / 2 else (h - thumb) / 2, tween(200))
    val track by animateColorAsState(if (on) C.ink else C.line, tween(200))
    Box(Modifier.size(w, h).clip(CircleShape).background(track), Alignment.CenterStart) {
        Box(Modifier.offset(x = move).size(thumb).clip(CircleShape).background(if (on) Color.Black else C.muted))
    }
}

/** Only the switch, for rows that have their own text. */
@Composable
fun KnobBtn(label: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Box(
    Modifier.alpha(if (enabled) 1f else .4f).clip(CircleShape).clickable(enabled, role = Role.Switch) { onChange(!on) }.semantics { contentDescription = label; toggleableState = androidx.compose.ui.state.ToggleableState(on) },
) { Knob(on) }

@Composable
fun Toggle(label: String, on: Boolean, hint: String = "", enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().alpha(if (enabled) 1f else .4f).clickable(remember { MutableInteractionSource() }, null, enabled, role = Role.Switch) { onChange(!on) }
        .semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) },
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { Txt(label); if (hint.isNotEmpty()) Hint(hint) }
    Knob(on)
}

@Composable
fun CheckLine(label: String, on: Boolean, hint: String = "", onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, role = Role.Checkbox) { onChange(!on) }.semantics { toggleableState = androidx.compose.ui.state.ToggleableState(on) },
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    CheckMark(on)
    Column(Modifier.weight(1f)) { Txt(label, color = C.ink); if (hint.isNotEmpty()) Hint(hint) }
}

@Composable
fun CheckMark(on: Boolean, size: Dp = 20.dp) = Box(
    Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(if (on) C.ink else LocalLayer.current.control).border(1.dp, if (on) C.ink else C.muted.copy(alpha = .6f), RoundedCornerShape(4.dp)), Alignment.Center,
) { if (on) Ico(Icons.Check, 14.dp, Color.Black) }

@Composable
fun RadioMark(on: Boolean) = Box(Modifier.size(20.dp).clip(CircleShape).background(LocalLayer.current.control).border(1.dp, C.muted.copy(alpha = .6f), CircleShape), Alignment.Center) {
    if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(C.ink))
}

@Composable
fun <K> Pick(value: K, options: List<Pair<K, String>>, label: String = "", modifier: Modifier = Modifier, small: Boolean = false, name: String = label, onPick: (K) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val touch = remember { MutableInteractionSource() }
    val hover by touch.collectIsHoveredAsState()
    val on = LocalLayer.current
    val shape = RoundedCornerShape(10.dp)
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        if (label.isNotEmpty()) Label(label)
        Box {
            Row(
                Modifier.fillMaxWidth().clip(shape).background(if (hover) on.hover else on.control).border(1.dp, C.line, shape)
                    .clickable(touch, null, role = Role.DropdownList) { open = true }.semantics { if (name.isNotEmpty()) contentDescription = name }.height(if (small) 36.dp else 44.dp).padding(horizontal = 14.dp),
                Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                Txt(options.firstOrNull { it.first == value }?.second ?: value?.toString().orEmpty(), Modifier.weight(1f), if (small) T.row else T.body, lines = 1)
                Ico(Icons.Down, 16.dp, C.ink.copy(alpha = .5f))
            }
            Menu(open, { open = false }, options.map { (k, text) -> MenuItem(text, chosen = k == value) { onPick(k) } })
        }
    }
}

class MenuItem(val text: String, val icon: ImageVector? = null, val bad: Boolean = false, val chosen: Boolean = false, val action: () -> Unit)

@Composable
fun Menu(open: Boolean, close: () -> Unit, items: List<MenuItem>) = Drop(open, close, 180.dp) {
    items.forEach { i ->
        val touch = remember { MutableInteractionSource() }
        val hover by touch.collectIsHoveredAsState()
        val ink = if (i.bad) C.bad else C.ink
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(10.dp)).background(if (hover) C.raised else Color.Transparent)
                .clickable(touch, null, role = Role.Button) { close(); i.action() }.padding(10.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            if (i.icon != null) Ico(i.icon, 16.dp, if (i.bad) C.bad else C.muted)
            Txt(i.text, Modifier.weight(1f), color = ink)
            if (i.chosen) Ico(Icons.Check, 16.dp)
        }
    }
}

/** A small floating panel that belongs to the button above or below it. */
@Composable
fun Drop(open: Boolean, close: () -> Unit, width: Dp = 288.dp, content: @Composable ColumnScope.() -> Unit) = DropdownMenu(
    open, close, Modifier.widthIn(min = width).heightIn(max = 420.dp), offset = DpOffset(0.dp, 6.dp), shape = RoundedCornerShape(15.dp), containerColor = C.card,
    border = BorderStroke(1.dp, C.hover), shadowElevation = 12.dp,
) { Raised { content() } }

/** Buttons side by side where one is chosen. */
@Composable
fun <K> Tabs(items: List<Pair<K, String>>, active: K, modifier: Modifier = Modifier, tight: Boolean = false, onPick: (K) -> Unit) = Row(
    modifier.clip(CircleShape).background(if (LocalLayer.current === OnCard) C.canvas else C.card).horizontalScroll(rememberScrollState()).padding(4.dp), Arrangement.spacedBy(2.dp),
) {
    items.forEach { (k, name) ->
        val on = k == active
        val back by animateColorAsState(if (on) (if (LocalLayer.current === OnCard) C.raised else C.hover) else Color.Transparent, tween(200))
        Box(
            Modifier.height(if (tight) 34.dp else 40.dp).clip(CircleShape).background(back).clickable(role = Role.Tab) { onPick(k) }.semantics { selected = on }.padding(horizontal = if (tight) 10.dp else 15.dp),
            Alignment.Center,
        ) { Txt(name, style = if (tight) T.small.copy(fontWeight = FontWeight.Medium) else T.button, color = if (on) C.ink else C.muted, lines = 1) }
    }
}

enum class Mark { MAIN, QUIET, BAD, OUTLINE }

@Composable
fun Badge(text: String, mark: Mark = Mark.QUIET, icon: ImageVector? = null, busy: Boolean = false, onClick: (() -> Unit)? = null, close: (() -> Unit)? = null) {
    val ink = when (mark) { Mark.MAIN -> Color.Black; Mark.BAD -> C.bad; Mark.OUTLINE -> C.muted; else -> C.ink }
    val control = if (LocalLayer.current === OnCard) C.raised else C.card
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(if (mark == Mark.MAIN) C.ink else control).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(8.dp, 4.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
    ) {
        if (busy) Busy(12.dp)
        if (icon != null) Ico(icon, 12.dp, ink)
        Txt(text, Modifier.weight(1f, false), T.small.copy(fontWeight = FontWeight.Medium), ink, 1)
        if (close != null) IconBtn(Icons.Close, "Remove $text", size = 24.dp, onClick = close)
    }
}

@Composable
fun Chip(text: String, icon: ImageVector? = null, color: Color = C.ink, onClick: (() -> Unit)? = null) = Row(
    Modifier.clip(CircleShape).background(LocalLayer.current.control).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        .heightIn(min = 36.dp).padding(horizontal = 14.dp, vertical = 8.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) { if (icon != null) Ico(icon, 14.dp, color); Txt(text, style = T.button, color = color, lines = 1) }

/** A line in a list: text at the left, buttons at the right. */
@Composable
fun Line(title: String, hint: String = "", onClick: (() -> Unit)? = null, lead: (@Composable () -> Unit)? = null, tail: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 4.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    lead?.invoke()
    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { Txt(title, style = T.row, lines = 3); if (hint.isNotEmpty()) Meta(hint) }
    tail()
}

/** A bordered list that scrolls by itself when it is long. */
@Composable
fun <V> Rows(items: List<V>, empty: String = "", row: @Composable (V) -> Unit) {
    if (items.isEmpty()) { if (empty.isNotEmpty()) Hint(empty); return }
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, C.line, shape).heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
        items.forEachIndexed { i, v ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(C.soft))
            row(v)
        }
    }
}

/** One row of [Rows]. */
@Composable
fun DataRow(modifier: Modifier = Modifier, tail: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) = Row(
    modifier.fillMaxWidth().padding(15.dp, 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) { Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp), content = content); tail() }

/** A small round delete button without a question: use it where the deletion can be undone. */
@Composable
fun DeleteBtn(label: String, icon: ImageVector = Icons.Trash, enabled: Boolean = true, action: () -> Unit) =
    IconBtn(icon, label, size = 36.dp, back = Color.Transparent, enabled = enabled, onClick = action)

@Composable
fun Busy(size: Dp = 16.dp) = CircularProgressIndicator(Modifier.size(size), C.ink, 2.dp)

/** Grey bars where text will come. */
@Composable
fun Skeleton(rows: Int = 3) {
    val glow by rememberInfiniteTransition().animateFloat(1f, .5f, infiniteRepeatable(tween(1000), RepeatMode.Reverse))
    Column(Modifier.semantics { contentDescription = "Loading" }, Arrangement.spacedBy(8.dp)) {
        repeat(rows) { Box(Modifier.fillMaxWidth().height(40.dp).graphicsLayer { alpha = glow }.clip(RoundedCornerShape(10.dp)).background(LocalLayer.current.control)) }
    }
}

@Composable
fun Progress(part: Float) {
    val shown by animateFloatAsState(part.coerceIn(0f, 1f), tween(500, easing = EASE))
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(C.ink.copy(alpha = .2f))) { Box(Modifier.fillMaxWidth(shown).fillMaxHeight().clip(CircleShape).background(C.ink)) }
}

/** What went wrong, in a box. */
@Composable
fun Notice(title: String, text: String = "", buttons: (@Composable RowScope.() -> Unit)? = null, close: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(LocalLayer.current.control).padding(15.dp, 12.dp).semantics { liveRegion = LiveRegionMode.Assertive },
    Arrangement.spacedBy(8.dp), if (text.isEmpty() && buttons == null) Alignment.CenterVertically else Alignment.Top,
) {
    Raised {
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Txt(title, style = if (text.isEmpty()) T.body else T.strong, color = C.bad)
            if (text.isNotEmpty()) Txt(text, color = C.bad)
            if (buttons != null) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(8.dp), content = buttons)
        }
        if (close != null) IconBtn(Icons.Close, "Dismiss notice", size = 32.dp, onClick = close)
    }
}

/** A dialog. Without [close] it stays until its own buttons end it. */
@Composable
fun Sheet(title: String, close: (() -> Unit)?, hint: String = "", width: Dp = 512.dp, small: String = "", footer: (@Composable RowScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Dialog({ close?.invoke() }, DialogProperties(dismissOnBackPress = close != null, dismissOnClickOutside = close != null, usePlatformDefaultWidth = false)) {
        val narrow = LocalWindow.current < 640.dp
        Box(Modifier.padding(16.dp).widthIn(max = width).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.card)) {
            Raised {
                Column(Modifier.padding(if (narrow) 20.dp else 30.dp), Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.padding(end = if (close != null) 40.dp else 0.dp), Arrangement.spacedBy(8.dp)) {
                        if (small.isNotEmpty()) Meta(small)
                        Txt(title, Modifier.semantics { heading() }, T.heading)
                        if (hint.isNotEmpty()) Hint(hint)
                    }
                    Column(Modifier.weight(1f, false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(gap), content = content)
                    if (footer != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically, footer)
                }
                if (close != null) Box(Modifier.align(Alignment.TopEnd).padding(14.dp)) { IconBtn(Icons.Close, "Close", size = 40.dp, onClick = close) }
            }
        }
    }

/** Asks once more. For things that cannot be brought back. */
@Composable
fun Confirm(title: String, text: String, yes: String, close: () -> Unit, action: () -> Unit) = Sheet(title, close, text, footer = {
    Btn("Cancel", onClick = close)
    Btn(yes, look = Look.DANGER) { close(); action() }
}) {}

/** Deletes only after a second press. */
@Composable
fun ConfirmDelete(what: String, action: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    DeleteBtn("Delete $what") { ask = true }
    if (ask) Confirm("Delete $what?", "This can't be undone.", "Delete", { ask = false }, action)
}

/** Cards in one or two columns, filled from top to bottom like a newspaper. */
@Composable
fun Masonry(two: Boolean, space: Dp = 20.dp, sections: List<@Composable () -> Unit>) = Layout({ sections.forEach { Box { it() } } }) { all, limits ->
    val gapPx = space.roundToPx()
    val width = if (two) (limits.maxWidth - gapPx) / 2 else limits.maxWidth
    val cards = all.map { it.measure(Constraints.fixedWidth(width)) }
    val high = cards.map { if (it.height == 0) 0 else it.height + gapPx }
    val total = high.sum()
    // The split that makes the taller column as short as it can be.
    var cut = cards.size
    if (two) {
        var best = Int.MAX_VALUE
        // The left column is never empty.
        val first = high.indexOfFirst { it > 0 } + 1
        var top = high.take(first).sum()
        for (i in first..cards.size) {
            val worst = maxOf(top, total - top)
            if (worst < best) { best = worst; cut = i }
            if (i < cards.size) top += high[i]
        }
    }
    val height = maxOf(high.take(cut).sum(), high.drop(cut).sum()) - gapPx
    layout(limits.maxWidth, height.coerceAtLeast(0)) {
        var y = 0
        cards.forEachIndexed { i, c -> if (i == cut) y = 0; c.placeRelative(if (i < cut) 0 else width + gapPx, y); y += high[i] }
    }
}

/** Data that a screen loads, with its error and a way to load it again. */
@Stable
class Loaded<V>(private val scope: CoroutineScope, private val app: AppState, private val read: suspend () -> V) {
    var value by mutableStateOf<V?>(null)
    var error by mutableStateOf("")
    var busy by mutableStateOf(false)

    suspend fun load() {
        try { value = read(); error = "" } catch (e: ApiError) { error = e.message.orEmpty() }
    }

    /** Does something, then loads again. Shows what went wrong, or a button that takes it back. */
    fun act(done: String = "", undo: (suspend () -> Unit)? = null, work: suspend () -> Unit): Job = scope.launch {
        busy = true
        try {
            work()
            if (done.isNotEmpty()) app.toast(done, undo?.let { back -> { act { back() }; Unit } })
        } catch (e: ApiError) { app.toast(e.message.orEmpty(), bad = true) } finally { busy = false }
        load()
    }
}

@Composable
fun <V> rememberLoaded(app: AppState, vararg keys: Any?, read: suspend () -> V): Loaded<V> {
    val scope = rememberCoroutineScope()
    val state = remember(app.epoch, *keys) { Loaded(scope, app, read) }
    LaunchedEffect(state) { state.load() }
    return state
}

@Composable
fun <V : Any> Show(state: Loaded<V>, content: @Composable (V) -> Unit) {
    val v = state.value
    if (state.error.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val scope = rememberCoroutineScope()
        Txt(state.error, Modifier.weight(1f), color = C.bad)
        Btn("Try again", small = true) { scope.launch { state.load() } }
    }
    if (v != null) content(v) else if (state.error.isEmpty()) Skeleton()
}
