package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Stable
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.handsomevictor.weather.data.local.City
import io.github.handsomevictor.weather.domain.globe.Direction
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.direction

/** A city of the world on the globe, to show where one is. The places of the user are something else, see [GlobePlace]. */
internal class GlobeCity(val city: City) {
    val point: GeoPoint get() = city.exact

    /** From the middle of the Earth. Calculated once, because the globe asks for all cities in every frame. */
    val direction: Direction = point.direction()
}

/**
 * The few cities that everybody knows, two or three for each part of the world. There are never more of them, also when the globe is
 * zoomed in: many names are hard to look at, and a tap shows the weather of any other point.
 */
internal fun globeCities(cities: List<City>): List<GlobeCity> {
    val numbered = cities.filter { it.geonamesId in FAMOUS }.associateBy { it.geonamesId }
    return FAMOUS.mapNotNull { numbered[it]?.let(::GlobeCity) }
}

/** The numbers of GeoNames. The first one gets its place first. */
private val FAMOUS = listOf(
    5128581L, // New York
    2643743L, // London
    1850147L, // Tokyo
    1796236L, // Shanghai
    2147714L, // Sydney
    3448439L, // São Paulo
    360630L, // Cairo
    1273294L, // Delhi
    5368361L, // Los Angeles
    524901L, // Moscow
    1880252L, // Singapore
    993800L, // Johannesburg
)

/** The names and the numbers beside the dots, ready to be drawn. Each one is measured when it is needed for the first time. */
@Stable
internal class GlobeLabelTexts(
    private val measurer: TextMeasurer, private val style: TextStyle, private val density: Density, private val widest: List<String>,
) {
    private val measured = mutableMapOf<String, TextLayoutResult>()

    /** A very long name ends with "…". */
    fun measure(text: String): TextLayoutResult = measured.getOrPut(text) {
        val most = Constraints(maxWidth = with(density) { minOf(LONGEST_NAME.toPx(), WIDEST_NAME.toPx()).toInt() })
        measurer.measure(text, style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = most, density = density)
    }

    /** No number is wider, so a label stays where it is when its number changes. */
    val widestNumber: Int by lazy { widest.maxOf { measure(it).size.width } }

    private companion object {
        val LONGEST_NAME = 100.sp

        /** With the largest letters. The name must leave room for its number on a narrow phone. */
        val WIDEST_NAME = 132.dp
    }
}
