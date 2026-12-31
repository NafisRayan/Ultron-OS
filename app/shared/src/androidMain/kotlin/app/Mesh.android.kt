package app

import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas

actual class Texture actual constructor(image: ImageBitmap) {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(image.asAndroidBitmap().apply { setHasMipMap(true) }, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
}

actual fun DrawScope.drawMesh(texture: Texture, points: FloatArray, coords: FloatArray, corners: ShortArray) {
    drawContext.canvas.nativeCanvas.drawVertices(Canvas.VertexMode.TRIANGLES, points.size, points, 0, coords, 0, null, 0, corners, 0, corners.size, texture.paint)
}

actual fun ImageBitmap.png(): ByteArray = java.io.ByteArrayOutputStream().also { asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
