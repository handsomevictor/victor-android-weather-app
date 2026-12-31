package io.github.handsomevictor.weather.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.widget.TextView
import androidx.core.graphics.createBitmap
import io.github.handsomevictor.weather.R
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Not a test: draws the images that Android 14 shows in the list of widgets. Run it after the look of the widgets has changed:
 *
 * `VAW_WIDGET_PREVIEWS=1 ./gradlew :app:testDebugUnitTest --tests '*WidgetPreviewImages'`
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xhdpi")
class WidgetPreviewImages {
    @Test
    fun draw() {
        assumeTrue(System.getenv("VAW_WIDGET_PREVIEWS") != null)
        for ((language, folder) in listOf("en" to "drawable-nodpi", "zh" to "drawable-zh-nodpi")) for (kind in WidgetKind.entries) {
            val context = widgetContext(language)
            val root = showWidget(kind, kind.initial, sampleContent(place = context.getString(R.string.widget_sample_place)), context)
            // The clock runs only on a phone.
            root.findViewById<TextView>(R.id.widget_time)?.text = "13:05"
            for (id in listOf(R.id.widget_date_clock, R.id.widget_date_text)) root.findViewById<TextView>(id).text = if (language == "zh") "12月23日 周三" else "Wed, Dec 23"
            root.measure(context, kind.initial)

            val image = createBitmap(root.width, root.height)
            val round = 28 * context.resources.displayMetrics.density
            Canvas(image).run {
                clipPath(Path().apply { addRoundRect(0f, 0f, root.width.toFloat(), root.height.toFloat(), round, round, Path.Direction.CW) })
                root.draw(this)
            }
            val file = File("src/main/res/$folder/widget_preview_${kind.name.lowercase()}.webp")
            file.parentFile!!.mkdirs()
            file.outputStream().use { image.compress(Bitmap.CompressFormat.WEBP_LOSSY, 85, it) }
        }
    }
}
