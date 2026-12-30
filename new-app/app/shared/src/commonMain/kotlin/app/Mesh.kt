package app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope

/** A picture that is ready to be drawn on a bent surface, smooth at every size. */
expect class Texture(image: ImageBitmap)

/** Draws triangles. [points] are places on the screen and [coords] the matching places in the picture, both as x, y, x, y… */
expect fun DrawScope.drawMesh(texture: Texture, points: FloatArray, coords: FloatArray, corners: ShortArray)

expect fun ImageBitmap.png(): ByteArray
