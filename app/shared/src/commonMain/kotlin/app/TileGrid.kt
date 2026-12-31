package app

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import io.ktor.client.request.get
import io.ktor.client.statement.*
import io.ktor.http.isSuccess
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.math.*

/* The endless wall of tools, drawn with the same numbers as JARVIS's WebGL grid (infinite-grid.ts):
 * a camera in front of a flat lattice, then a bend of the whole picture. */

private const val TILE = 2f
private const val PITCH = TILE * 1.3f
private const val BEND = .22f * 3f
private const val LINE_REACH = 3.4f
private const val LINE_HALF = .0125f
private const val CELLS = 8
private val TAN = tan(22.5 * PI / 180).toFloat()

/** Where the bend puts a point that is [s] away from the middle. It solves s = r(1 - BEND·r²). */
internal fun bent(s: Float): Float {
    val limit = sqrt(1 / (3 * BEND))
    val far = limit * (1 - BEND * limit * limit)
    if (s >= far) return limit + (s - far) * 4
    return 2 * sqrt(1 / (3 * BEND)) * cos((acos((-1.5f * s * sqrt(3 * BEND)).coerceIn(-1f, 1f)) - 2 * PI.toFloat()) / 3)
}

private class Wall(val cols: Int, val rows: Int) {
    var w = 1f; var h = 1f
    var x = 0f; var y = 0f; var z = 11f; var zGoal = 11f
    var vx = 0f; var vy = 0f
    var px = 0f; var py = 0f; var pxGoal = 0f; var pyGoal = 0f
    var glow = 0f
    var mouse = Offset.Unspecified
    var dragging = false
    val wake = Channel<Unit>(Channel.CONFLATED)

    val base get() = 11 * (1.78f / (w / h)).coerceIn(1f, 2.1f)
    val halfH get() = TAN * z
    val halfW get() = halfH * w / h
    val cx get() = x + px * .55f
    val cy get() = y + py * .4f

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        val first = w == 1f
        w = width; h = height
        zGoal = base
        if (first) z = base
        wake.trySend(Unit)
    }

    fun step(dt: Float) {
        if (!dragging) {
            x += vx * dt; y += vy * dt
            val decay = exp(-2.4f * dt)
            vx *= decay; vy *= decay
        }
        x = x.mod(PITCH * cols); y = y.mod(PITCH * rows)
        z += (zGoal - z) * min(1f, dt * 5)
        px += (pxGoal - px) * min(1f, dt * 2.2f)
        py += (pyGoal - py) * min(1f, dt * 2.2f)
        val goal = if (mouse.isSpecified) 1f else 0f
        glow += (goal - glow) * min(1f, dt * if (goal > glow) 9f else 3.2f)
    }

    /** True when nothing moves any more. */
    val still get() = !dragging && abs(vx) + abs(vy) < .01f && abs(zGoal - z) < .002f && abs(pxGoal - px) + abs(pyGoal - py) < .001f && abs((if (mouse.isSpecified) 1f else 0f) - glow) < .003f

    /** From the lattice to the screen, with the bend. */
    fun toScreen(wx: Float, wy: Float): Offset {
        val sx = (wx - cx) / halfW / 2
        val sy = -(wy - cy) / halfH / 2
        val s = sqrt(sx * sx + sy * sy)
        val k = if (s < 1e-5f) 1f else bent(s) / s
        return Offset((sx * k + .5f) * w, (sy * k + .5f) * h)
    }

    /** From the screen back to the lattice. */
    fun toWall(at: Offset): Offset {
        val ux = at.x / w - .5f
        val uy = at.y / h - .5f
        val k = 1 - (ux * ux + uy * uy) * BEND
        return Offset(cx + ux * k * 2 * halfW, cy - uy * k * 2 * halfH)
    }

    fun toolAt(at: Offset): Tool? {
        val p = toWall(at)
        val n = (p.x / PITCH).roundToInt()
        val m = (p.y / PITCH).roundToInt()
        return if (abs(p.x - n * PITCH) < TILE / 2 && abs(p.y - m * PITCH) < TILE / 2) tool(n, m) else null
    }

    fun index(n: Int, m: Int) = (m.mod(rows) * cols + n.mod(cols)) % TOOLS.size
    fun tool(n: Int, m: Int) = TOOLS[index(n, m)]
}

/** Drag to look around, turn the wheel to come closer, press a tile to use it. */
@Composable
fun TileGrid(state: AppState, active: Boolean, open: (Tool) -> Unit) = BoxWithConstraints(
    Modifier.fillMaxSize().clipToBounds().semantics { contentDescription = "Tools. Drag to see more, or use the list view." },
) {
    val tall = maxHeight > maxWidth
    val cols = if (tall) 3 else 6
    // JARVIS stops at 24 (or 15) places. More rows here, so that every tool has a place on the wall.
    val wall = remember(tall) { Wall(cols, (TOOLS.size + cols - 1) / cols) }
    val textures = rememberTextures(state)
    var frame by remember { mutableIntStateOf(0) }
    var pointing by remember { mutableStateOf(false) }
    val go by rememberUpdatedState(open)
    val density = androidx.compose.ui.platform.LocalDensity.current.density

    LaunchedEffect(wall, active) {
        while (active) {
            var last = 0L
            while (last == 0L || !wall.still) withFrameNanos {
                if (last != 0L) wall.step(min((it - last) / 1e9f, .05f))
                last = it
                frame++
            }
            wall.wake.receive()
        }
    }
    val mesh = remember { Lattice() }
    Canvas(
        Modifier.fillMaxSize().pointerHoverIcon(if (pointing) PointerIcon.Hand else PointerIcon.Default).pointerInput(wall) {
            awaitPointerEventScope {
                var from = Offset.Zero
                var last = Offset.Zero
                var lastTime = 0L
                var moved = 0f
                while (true) {
                    val e = awaitPointerEvent()
                    val p = e.changes.first()
                    when (e.type) {
                        PointerEventType.Press -> { wall.dragging = true; wall.vx = 0f; wall.vy = 0f; from = p.position; last = from; lastTime = p.uptimeMillis; moved = 0f }
                        PointerEventType.Move, PointerEventType.Enter -> {
                            wall.pxGoal = (p.position.x / wall.w - .5f) * 2
                            wall.pyGoal = (p.position.y / wall.h - .5f) * 2
                            wall.mouse = p.position
                            if (!wall.dragging) pointing = wall.toolAt(p.position) != null else {
                                val dt = max((p.uptimeMillis - lastTime) / 1000f, .008f)
                                val by = (p.position - last) / density
                                moved = max(moved, (p.position - from).getDistance() / density)
                                val k = TILE * .0045f
                                wall.x -= by.x * k; wall.y += by.y * k
                                wall.vx = -by.x * k / dt; wall.vy = by.y * k / dt
                                last = p.position; lastTime = p.uptimeMillis
                                p.consume()
                            }
                        }
                        PointerEventType.Release -> {
                            if (wall.dragging && moved <= 6) wall.toolAt(p.position)?.let { go(it) }
                            // A finger that rested before it left does not throw the wall.
                            if (p.uptimeMillis - lastTime > 80) { wall.vx = 0f; wall.vy = 0f }
                            wall.dragging = false
                            if (p.type == PointerType.Touch) { wall.pxGoal = 0f; wall.pyGoal = 0f; wall.mouse = Offset.Unspecified }
                        }
                        PointerEventType.Exit -> { wall.pxGoal = 0f; wall.pyGoal = 0f; wall.mouse = Offset.Unspecified; pointing = false }
                        PointerEventType.Scroll -> {
                            // One notch of a mouse wheel is about 100 pixels in a browser.
                            val turn = p.scrollDelta.y * if (Platform.device == Device.WEB) 1f else 100f
                            wall.zGoal = (wall.zGoal + turn * .006f).coerceIn(wall.base * .5f, wall.base * 1.9f)
                            p.consume()
                        }
                    }
                    wall.wake.trySend(Unit)
                }
            }
        },
    ) {
        frame
        wall.resize(size.width, size.height)
        val n0 = floor((wall.cx - wall.halfW) / PITCH).toInt() - 1
        val n1 = ceil((wall.cx + wall.halfW) / PITCH).toInt() + 1
        val m0 = floor((wall.cy - wall.halfH) / PITCH).toInt() - 1
        val m1 = ceil((wall.cy + wall.halfH) / PITCH).toInt() + 1
        for (m in m0..m1) for (n in n0..n1) textures[wall.index(n, m)]?.let { drawMesh(it, mesh.bend(wall, n * PITCH, m * PITCH), mesh.coords, mesh.corners) }
        if (wall.glow > .003f) lines(wall, n0..n1, m0..m1)
        // The corners are a little darker.
        withTransform({ scale(size.width, size.height, Offset.Zero) }) {
            drawRect(
                Brush.radialGradient(
                    0f to Color.Transparent, .22f to Color.Transparent, .45f to Color.Black.copy(alpha = .06f), .7f to Color.Black.copy(alpha = .17f), 1f to Color.Black.copy(alpha = .225f),
                    center = Offset(.5f, .5f), radius = .707f,
                ), size = Size(1f, 1f),
            )
        }
    }
    if (textures.all { it == null }) {
        val pulse by rememberInfiniteTransition().animateFloat(1f, .4f, infiniteRepeatable(tween(700, easing = EaseInOut), RepeatMode.Reverse))
        Hint("Loading tiles…", Modifier.align(Alignment.Center).graphicsLayer { alpha = pulse })
    }
}

/** A tile cut into small squares, so that it can follow the bend. */
private class Lattice {
    private val side = CELLS + 1
    private val points = FloatArray(side * side * 2)
    val coords = FloatArray(side * side * 2) { i -> (if (i % 2 == 0) (i / 2) % side else (i / 2) / side) * SIDE.toFloat() / CELLS }
    val corners = ShortArray(CELLS * CELLS * 6).also { out ->
        var k = 0
        for (r in 0 until CELLS) for (c in 0 until CELLS) {
            val a = r * side + c
            for (v in intArrayOf(a, a + 1, a + side, a + 1, a + side + 1, a + side)) out[k++] = v.toShort()
        }
    }

    fun bend(wall: Wall, x: Float, y: Float): FloatArray {
        var k = 0
        for (r in 0 until side) for (c in 0 until side) {
            val p = wall.toScreen(x + TILE * (c.toFloat() / CELLS - .5f), y - TILE * (r.toFloat() / CELLS - .5f))
            points[k++] = p.x; points[k++] = p.y
        }
        return points
    }
}

/** Thin lines in the gaps, only near the mouse. */
private fun DrawScope.lines(wall: Wall, across: IntRange, down: IntRange) {
    val mouse = wall.toWall(if (wall.mouse.isSpecified) wall.mouse else center)
    fun line(x: Float, y: Float, upright: Boolean) {
        val far = abs(x - mouse.x) + abs(y - mouse.y)
        if (far >= LINE_REACH) return
        val path = Path()
        val half = PITCH * .96f
        for (i in 0..6) {
            val at = half * (i / 3f - 1)
            val p = if (upright) wall.toScreen(x, y + at) else wall.toScreen(x + at, y)
            if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        drawPath(path, C.ink.copy(alpha = (1 - far / LINE_REACH) * wall.glow * .425f), style = Stroke(LINE_HALF * 2 / wall.halfH * size.height / 2))
    }
    for (m in down) for (n in across) {
        line((n + .5f) * PITCH, m * PITCH, true)
        line(n * PITCH, (m + .5f) * PITCH, false)
    }
}

private const val SIDE = 512

/** One place for each tool from the start: the wall is drawn before the first picture is ready. */
private val BAKED = mutableStateListOf<Texture?>().apply { addAll(arrayOfNulls<Texture>(TOOLS.size)) }

/** The pictures of all tools. They are loaded once and stay until the app closes. */
@Composable
private fun rememberTextures(state: AppState): List<Texture?> {
    val pen = rememberTextMeasurer(8)
    val type = T
    LaunchedEffect(Unit) {
        val left = TOOLS.indices.filter { BAKED[it] == null }
        val ready = Channel<Pair<Int, ImageBitmap?>>(Channel.UNLIMITED)
        for (i in left) launch { ready.send(i to if (TOOLS[i].photo.isEmpty()) null else loadPhoto(state, TOOLS[i].photo)) }
        // One tile per frame, inside the frame: text can only be drawn on the thread of the screen.
        repeat(left.size) {
            val (i, photo) = ready.receive()
            withFrameNanos { BAKED[i] = Texture(bake(TOOLS[i], photo, pen, type)) }
        }
    }
    return BAKED
}

private suspend fun loadPhoto(state: AppState, name: String): ImageBitmap? = try {
    withTimeoutOrNull(8000) {
        val answer = state.api.http.get("https://images.unsplash.com/photo-$name?w=${SIDE}&h=${SIDE}&fit=crop&q=80")
        if (answer.status.isSuccess()) answer.readRawBytes().decodeToImageBitmap() else null
    }
} catch (e: CancellationException) { throw e } catch (e: Throwable) { null }

/** One tile: picture, group at the top, title and tags at the bottom. */
private fun bake(tool: Tool, photo: ImageBitmap?, pen: TextMeasurer, type: Type): ImageBitmap {
    val out = ImageBitmap(SIDE, SIDE)
    val side = SIDE.toFloat()
    val one = Density(1f)
    CanvasDrawScope().draw(one, LayoutDirection.Ltr, Canvas(out), Size(side, side)) {
        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, side, side, CornerRadius(40f))) }
        clipPath(shape) {
            if (photo != null) {
                val s = max(side / photo.width, side / photo.height)
                val w = (photo.width * s).roundToInt()
                val h = (photo.height * s).roundToInt()
                drawImage(photo, dstOffset = IntOffset((SIDE - w) / 2, (SIDE - h) / 2), dstSize = IntSize(w, h), filterQuality = FilterQuality.High)
            } else paint(tool)
            val dark = Color(0xFF030303)
            drawRect(Brush.verticalGradient(listOf(dark.copy(alpha = .4f), dark.copy(alpha = 0f)), 0f, side * .26f), size = Size(side, side * .26f))
            drawRect(Brush.verticalGradient(listOf(dark.copy(alpha = 0f), dark.copy(alpha = .7f)), side * .62f, side), Offset(0f, side * .62f), Size(side, side * .38f))
            val small = type.body.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 15.sp, letterSpacing = 0.sp)
            fun write(text: String, style: TextStyle, width: Int = SIDE) = pen.measure(text, style, constraints = Constraints(maxWidth = width), density = one)
            drawText(write(tool.group, small.copy(fontSize = 20.sp, lineHeight = 20.sp)), topLeft = Offset(30f, 26f))
            val title = write(tool.title, type.hero.copy(fontSize = 36.sp, lineHeight = 38.sp, letterSpacing = (-1.1).sp), SIDE - 70)
            drawText(title, topLeft = Offset(30f, 362f - (title.lineCount - 1) * 38))
            var x = 30f
            for (tag in tool.tagList) {
                val words = write(tag, small)
                drawRoundRect(Color(0xD91C1C1C), Offset(x, side - 62), Size(words.size.width + 24f, 32f), CornerRadius(12f))
                drawText(words, topLeft = Offset(x + 12, side - 62 + (32 - words.size.height) / 2f))
                x += words.size.width + 36
            }
            val live = write("LIVE", small)
            drawText(live, topLeft = Offset(side - 30 - live.size.width, side - 62 + (32 - live.size.height) / 2f))
        }
    }
    return out
}

/** Ribbons of light in the tool's colour, for tools without a photo or when the photo cannot be loaded. */
fun DrawScope.paint(tool: Tool) {
    var seed = tool.title.uppercase().fold(7u) { a, c -> a * 31u + c.code.toUInt() }
    fun rnd(): Float { seed = seed * 1664525u + 1013904223u; return seed.toFloat() / 4294967296f }
    fun hsl(h: Float, s: Float, l: Float, a: Float = 1f) = Color.hsl(((h % 360) + 360) % 360, s, l.coerceIn(0f, 1f), a)
    val hue = tool.hue.toFloat()
    val side = size.width
    val k = side / 512f
    drawRect(hsl(hue, .45f, .09f))
    repeat(3) {
        val at = Offset(rnd() * side, rnd() * side * .8f)
        val r = side * (.45f + rnd() * .35f)
        drawRect(Brush.radialGradient(listOf(hsl(hue + (rnd() - .5f) * 70, .85f, .55f, .55f), hsl(hue, .8f, .3f, 0f)), at, r))
    }
    val phase = rnd() * 6
    val bend = 50 + rnd() * 90
    val freq = .006f + rnd() * .008f
    for (r in 0 until 34) {
        val path = Path()
        var px = -10f
        while (px <= 522f) {
            val y = 512 * .18f + r * 9 + sin(px * freq + phase + r * .09f) * bend + cos(px * freq * 2.3f + r * .05f) * 22
            if (px < 0) path.moveTo(px * k, y * k) else path.lineTo(px * k, y * k)
            px += 12
        }
        drawPath(path, hsl(hue + r * 1.6f, .9f, (58 + (r % 5) * 5) / 100f, .05f + .3f * sin(r / 34f * PI.toFloat())), style = Stroke(1.4f), blendMode = BlendMode.Screen)
    }
}
