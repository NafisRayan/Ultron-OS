package app

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlin.math.min

private const val WIDE = 1200
private const val EDGE = 72f

/** A question and its answer as a picture, with the sizes of JARVIS's share card. */
fun shareCard(question: String, answer: String, pen: TextMeasurer, type: Type): ByteArray {
    val one = Density(1f)
    fun write(text: String, style: TextStyle, lines: Int) =
        pen.measure(text, style, TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(maxWidth = WIDE - 2 * EDGE.toInt()), density = one)

    val plain = type.body.copy(letterSpacing = 0.sp)
    val name = write(PRODUCT.uppercase().split(' ').joinToString(" ") { word -> word.map { "$it." }.joinToString("") }, plain.copy(Color(0xFF9BE7FF), 26.sp, FontWeight.Bold, lineHeight = 32.sp), 1)
    val asked = write(question.trim(), plain.copy(Color.White, 34.sp, FontWeight.SemiBold, lineHeight = 46.sp), 4)
    val said = write(speakable(answer), plain.copy(Color.White.copy(alpha = .82f), 30.sp, lineHeight = 42.sp), 30)
    val high = min(1500f, 2 * EDGE + 70 + asked.size.height + 40 + said.size.height + 60)
    val out = ImageBitmap(WIDE, high.toInt())
    CanvasDrawScope().draw(one, LayoutDirection.Ltr, Canvas(out), Size(WIDE.toFloat(), high)) {
        drawRect(Color(0xFF0F0F0F))
        drawRect(Color.White.copy(alpha = .12f), Offset(24f, 24f), Size(WIDE - 48f, high - 48), style = Stroke(2f))
        drawText(name, topLeft = Offset(EDGE, EDGE))
        drawText(asked, topLeft = Offset(EDGE, EDGE + 70))
        drawText(said, topLeft = Offset(EDGE, EDGE + 70 + asked.size.height + 40))
    }
    return out.png()
}
