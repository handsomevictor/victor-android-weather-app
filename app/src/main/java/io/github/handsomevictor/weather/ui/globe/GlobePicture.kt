package io.github.handsomevictor.weather.ui.globe

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.ImageDecoder
import android.graphics.Shader.TileMode
import androidx.core.graphics.alpha
import androidx.core.graphics.get
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import java.io.IOException
import kotlin.math.floor

/**
 * A picture of the whole Earth in the memory. Its pixels are numbers from 0 to 255 and no colours, see docs/api-notes.md. The left
 * edge is 180 degrees west, the upper edge is the North Pole.
 */
internal class GlobePicture(private val bitmap: Bitmap) {
    init {
        // The first drawing then does not have to wait for the graphics memory.
        bitmap.prepareToDraw()
    }

    /** Mixes the values of neighbouring pixels. */
    val smooth by lazy { shader(BitmapShader.FILTER_MODE_LINEAR) }

    /** For pictures in which a pixel is more than one number. */
    val exact by lazy { shader(BitmapShader.FILTER_MODE_NEAREST) }

    /** The picture continues over 180 degrees, because both sides belong together there. The poles are an edge. */
    private fun shader(mode: Int) = BitmapShader(bitmap, TileMode.REPEAT, TileMode.CLAMP).apply { filterMode = mode }

    /** The value at a place, from 0 to 1, between the 4 nearest pixels. */
    fun shareAt(place: GeoPoint): Double {
        val x = (place.longitude + 180) / 360 * bitmap.width - 0.5
        val y = (90 - place.latitude) / 180 * bitmap.height - 0.5
        val left = floor(x)
        val top = floor(y)
        fun row(y: Int) = shareOf(left.toInt(), y) * (1 - (x - left)) + shareOf(left.toInt() + 1, y) * (x - left)
        return row(top.toInt()) * (1 - (y - top)) + row(top.toInt() + 1) * (y - top)
    }

    private fun shareOf(x: Int, y: Int) =
        bitmap[x.mod(bitmap.width), y.coerceIn(0, bitmap.height - 1)].alpha / 255.0

    companion object {
        /** Blocks for some milliseconds. Throws an IOException when it is no picture of this size. */
        fun decode(source: ImageDecoder.Source, width: Int, height: Int): GlobePicture {
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                if (info.size.width != width || info.size.height != height) throw IOException("The picture has another size")
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // One byte for each pixel instead of four.
                decoder.isDecodeAsAlphaMaskEnabled = true
            }
            if (bitmap.config != Bitmap.Config.ALPHA_8) throw IOException("The picture is not grey")
            return GlobePicture(bitmap)
        }

        const val VALUES_WIDTH = 1440
        const val VALUES_HEIGHT = 720
        const val DETAILED_WIDTH = 3600
        const val DETAILED_HEIGHT = 1800
        const val LINES_WIDTH = 2880
        const val LINES_HEIGHT = 1440
    }
}
