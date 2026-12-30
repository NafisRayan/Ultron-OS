package app

import org.jetbrains.skia.*

actual fun shrink(bytes: ByteArray): ByteArray = runCatching {
    val image = Image.makeFromEncoded(bytes)
    val scale = minOf(1f, LARGEST_SIDE / maxOf(image.width, image.height).toFloat())
    if (scale == 1f && bytes.size < 1_500_000) return bytes
    val surface = Surface.makeRasterN32Premul((image.width * scale).toInt().coerceAtLeast(1), (image.height * scale).toInt().coerceAtLeast(1))
    surface.canvas.clear(Color.WHITE)
    surface.canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(surface.width.toFloat(), surface.height.toFloat()), SamplingMode.LINEAR, null, true)
    surface.makeImageSnapshot().encodeToData(EncodedImageFormat.JPEG, 85)!!.bytes
}.getOrDefault(bytes)
