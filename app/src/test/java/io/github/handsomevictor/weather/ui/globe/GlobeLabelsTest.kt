package io.github.handsomevictor.weather.ui.globe

import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeCamera
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min

/**
 * The temperatures on the globe are texts like all others, so docs/05-design.md asks for a contrast of 4.5:1. Here the globe comes to
 * rest at every degree, and two places meet and part on the way.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h800dp-xhdpi")
class GlobeLabelsTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var motion: GlobeMotion
    private lateinit var fades: LabelFades
    private lateinit var markers: GlobeMarkers
    private val places = listOf(0.0, 16.0).map { GlobePlace("$it", isCurrentLocation = false, GeoPoint(0.0, it), 32.0, emptyMap()) }

    private fun show(isDark: Boolean) = compose.setContent {
        AppTheme(dark = isDark) {
            val scope = rememberCoroutineScope()
            motion = remember { GlobeMotion(GlobeCamera(0.0, 0.0), scope, snap()).apply { window = GlobeWindow(340.0, 340.0, 300.0) } }
            markers = rememberGlobeMarkers(places, GlobeLayer.Temperature, time = null, Units())
            fades = rememberLabelFades(motion, markers)
            // The colour behind the text of a complete label. So only the text can be seen, and a dot.
            val background = AppTheme.colors.surface
            Canvas(Modifier.requiredSize(340.dp).testTag("globe")) {
                drawRect(background)
                with(markers) { draw(motion.view!!, fades) }
            }
        }
    }

    /** The largest contrast between two pixels of an area. */
    private fun PixelMap.contrastIn(area: Rect): Double {
        val shades = (area.top.toInt() + 4..area.bottom.toInt() - 4).flatMap { row ->
            (area.left.toInt() + 12..area.right.toInt() - 12).map { this[it, row].luminance() }
        }
        return (max(shades.max(), shades.min()) + 0.05) / (min(shades.max(), shades.min()) + 0.05)
    }

    private fun check(isDark: Boolean) {
        show(isDark)
        val seen = mutableSetOf<Int>()
        for (longitude in -100..110) {
            compose.runOnUiThread { motion.moveTo(GlobeCamera(0.0, longitude.toDouble())) }
            compose.waitForIdle()
            val view = motion.view!!
            val image = compose.onNodeWithTag("globe").captureToImage().toPixelMap()
            val labels = places.count { place ->
                val position = view.positionOf(place.point)
                val alpha = fades.alphaOf(place.point to place.isCurrentLocation)
                assertTrue("seen from $longitude, the label of ${place.name} has $alpha", alpha == 0f || alpha == 1f)
                if (position.height <= 0 || alpha == 0f) return@count false
                val label = markers.shown(view, fades, LabelRoom.Endless, ring = null).single { it.key == place.point to place.isCurrentLocation }
                assertEquals("seen from $longitude, the label of ${place.name}", 1f, label.alpha)
                val contrast = image.contrastIn(label.area)
                assertTrue("seen from $longitude, the text of ${place.name} has $contrast", contrast >= 4.5)
                true
            }
            seen += labels
        }
        assertEquals("both, one behind the other, and both behind the globe", setOf(0, 1, 2), seen)
    }

    @Test
    fun `wherever the globe rests, a temperature can be read or is not there, in the light theme`() = check(isDark = false)

    @Test
    fun `wherever the globe rests, a temperature can be read or is not there, in the dark theme`() = check(isDark = true)

    /** Otherwise the test above would find a contrast wherever it looks. */
    @Test
    fun `without a label there is no contrast`() {
        show(isDark = false)
        compose.runOnUiThread { motion.moveTo(GlobeCamera(0.0, -88.0)) }
        compose.waitForIdle()
        val position = motion.view!!.positionOf(places[0].point)
        val above = LabelSide.Above.areaAt(Offset(position.x.toFloat(), position.y.toFloat()), Size(56f, 36f), distance = 18f)
        assertEquals(1.0, compose.onNodeWithTag("globe").captureToImage().toPixelMap().contrastIn(above), 0.01)
    }
}
