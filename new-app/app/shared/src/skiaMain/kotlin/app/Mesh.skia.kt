package app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.skiaCanvas
import org.jetbrains.skia.*

actual class Texture actual constructor(image: ImageBitmap) {
    val paint = Paint().apply {
        isAntiAlias = true
        shader = Image.makeFromBitmap(image.asSkiaBitmap()).makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null)
    }
}

actual fun DrawScope.drawMesh(texture: Texture, points: FloatArray, coords: FloatArray, corners: ShortArray) {
    drawContext.canvas.skiaCanvas.drawVertices(VertexMode.TRIANGLES, points, null, coords, corners, BlendMode.SRC_OVER, texture.paint)
}

actual fun ImageBitmap.png(): ByteArray = Image.makeFromBitmap(asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
