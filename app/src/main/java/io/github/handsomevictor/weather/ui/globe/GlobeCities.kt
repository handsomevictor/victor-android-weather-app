package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import io.github.handsomevictor.weather.data.local.City
import io.github.handsomevictor.weather.domain.globe.Direction
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.direction
import kotlin.math.acos

/**
 * A city of the world on the globe, to show where one is. The places of the user are something else, see [GlobePlace].
 *
 * @param zoom from which on there is room for it, when the whole globe is as large as on most phones. See [GlobeCity.USUAL_RADIUS].
 */
internal class GlobeCity(val city: City, val zoom: Double) {
    val point: GeoPoint get() = city.exact

    /** From the middle of the Earth. Calculated once, because the globe asks for all cities in every frame. */
    val direction: Direction = point.direction()

    companion object {
        /** Of the whole globe on a phone that is held upright. On a small screen the globe is smaller, so it has room for fewer cities. */
        val USUAL_RADIUS = 190.dp
    }
}

/**
 * Which city can be seen from which zoom on, those of the smallest zoom first. On the whole globe there are only the largest ones. And a
 * city waits until it is far enough from all larger ones, so there are about as many on the screen at every zoom.
 *
 * @param cities the largest one first.
 */
internal fun globeCities(cities: List<City>): List<GlobeCity> {
    val directions = cities.map { it.exact.direction() }
    return cities.mapIndexedNotNull { rank, city ->
        var nearest = -1.0
        for (larger in 0 until rank) nearest = maxOf(nearest, directions[larger] dot directions[rank])
        val apart = Math.toDegrees(acos(nearest.coerceIn(-1.0, 1.0)))
        val zoom = maxOf(APART / apart.coerceAtLeast(1e-6), LARGEST.entries.first { rank < it.key }.value)
        if (zoom > GlobeMotion.ZOOM.endInclusive) null else GlobeCity(city, minOf(zoom, LARGEST.values.last()))
    }.sortedBy { it.zoom }
}

/** In degrees, on the whole globe. */
private const val APART = 6.0

/**
 * So many of the largest cities are there from this zoom on. A double tap doubles the zoom, and the globe of a narrow phone is only three
 * quarters as large as [GlobeCity.USUAL_RADIUS]. So with 2, 4 and 8, all of them would stay half transparent and without a name there.
 */
private val LARGEST = mapOf(150 to 0.0, 600 to 1.5, 2_500 to 3.0, Int.MAX_VALUE to 6.0)

/** The names and the numbers of the cities, ready to be drawn. Each one is measured when it is needed for the first time. */
@Stable
internal class GlobeCityTexts(private val isChinese: Boolean, private val measurer: TextMeasurer, private val style: TextStyle, private val density: Density) {
    private val measured = mutableMapOf<String, TextLayoutResult>()

    fun nameOf(city: GlobeCity): String = if (isChinese) city.city.chinese else city.city.english
    fun measure(text: String): TextLayoutResult =
        measured.getOrPut(text) { measurer.measure(text, style, softWrap = false, maxLines = 1, density = density) }

    /** No temperature on Earth is wider, so a label stays where it is when its number changes. */
    val widestNumber: Int get() = measure("-88°").size.width
}

@Composable
internal fun rememberGlobeCityTexts(): GlobeCityTexts {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val style = MaterialTheme.typography.labelSmall
    val isChinese = LocalConfiguration.current.locales[0].language == "zh"
    val density = LocalDensity.current
    return remember(measurer, style, isChinese, density) { GlobeCityTexts(isChinese, measurer, style, density) }
}
