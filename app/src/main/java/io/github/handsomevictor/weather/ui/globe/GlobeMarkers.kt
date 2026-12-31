package io.github.handsomevictor.weather.ui.globe

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobeView
import io.github.handsomevictor.weather.ui.components.formatPrecipitation
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import java.time.Instant

/**
 * What is marked on the globe, with its name and its weather:
 * - The places of the user: a large dot for each, and a label with a frame in the colour of the dot.
 * - A few cities of the world, with small dots and without a frame. They make room for the places of the user.
 *
 * @param texts of the places. Null when they have no labels.
 */
internal class GlobeMarkers(
    private val markers: List<Marker>, private val colors: AppColors, private val density: Density, private val texts: GlobeLabelTexts? = null,
    private val cities: Cities? = null,
) {
    /** @param name can be empty. @param number the one of the weather page. Null when only the picture knows it. */
    class Marker(val place: GlobePlace, val name: String, val number: String?) {
        val text get() = listOfNotNull(name.ifEmpty { null }, number).joinToString(" ")
    }

    class Cities(val all: List<GlobeCity>, val texts: GlobeLabelTexts, val colors: GlobeColors, private val isChinese: Boolean) {
        fun nameOf(city: GlobeCity): String = if (isChinese) city.city.chinese else city.city.english
    }

    /** [visibility] of the dot goes down to 0 at the edge of the globe. */
    private class Spot(val marker: Marker, val dot: Offset, val visibility: Float, val label: LabelSpot)
    private class CitySpot(val city: GlobeCity, val dot: Offset, val visibility: Float, val label: LabelSpot)

    private val gap = with(density) { 4.dp.toPx() }
    private val lead = with(density) { 8.dp.toPx() }

    val keys: Set<Any> = markers.mapTo(mutableSetOf()) { it.place.key }

    /** @param ring the place that the user has tapped, see [drawChosenPoint]. Only its own label is next to it, and no other one is in it. */
    private fun spots(view: GlobeView, ring: GeoPoint?): List<Spot> = with(density) {
        val chosen = ringArea(view, ring)
        markers.mapNotNull { marker ->
            val position = view.positionOf(marker.place.point)
            if (position.height <= 0) return@mapNotNull null
            val dot = Offset(position.x.toFloat(), position.y.toFloat())
            val visibility = ((position.height - HIDDEN) / (VISIBLE - HIDDEN)).toFloat().coerceIn(0f, 1f)
            val isChosen = marker.place.point == ring
            val radius = if (isChosen) RING else marker.place.radius
            // A dot that is not complete any more has no label.
            val size = texts?.sizeOf(marker.name)?.let { Size(it.width + 2 * PADDING.toPx(), it.height + 2.dp.toPx()) }.takeIf { visibility == 1f }
            val label = LabelSpot(marker.place.key, dot, Rect(dot, radius.toPx()), size, maxOf(DOT + 5.dp, radius + 2.dp).toPx(), chosen.takeUnless { isChosen }.orEmpty())
            Spot(marker, dot, visibility, label)
        }
    }

    /** With the room for the widest number. */
    private fun GlobeLabelTexts.sizeOf(name: String): Size {
        val text = measure(name).size
        return Size(startOfNumber(name) + widestNumber, text.height.toFloat())
    }

    private fun GlobeLabelTexts.startOfNumber(name: String): Float =
        if (name.isEmpty()) 0f else measure(name).size.width + with(density) { NAME_GAP.toPx() }

    /** Those in the free part of the page. Below the dot of a place of the user there is none, and no label lies on such a dot. */
    private fun citySpots(view: GlobeView, room: LabelRoom, places: List<Spot>, ring: GeoPoint?): List<CitySpot> = with(density) {
        val cities = cities ?: return emptyList()
        val dots = places.map { it.label.mark }
        val dotsAndRing = dots + ringArea(view, ring).orEmpty()
        val spots = mutableListOf<CitySpot>()
        for (city in cities.all) {
            val position = view.positionOf(city.direction)
            if (position.height <= HIDDEN) continue
            val dot = Offset(position.x.toFloat(), position.y.toFloat())
            if (dot !in room.page) continue
            val mark = Rect(dot, CITY_RING.toPx())
            val free = (dots.minOfOrNull(mark::distanceTo) ?: gap) / gap
            val visibility = minOf(((position.height - HIDDEN) / (VISIBLE - HIDDEN)).toFloat(), free).coerceIn(0f, 1f)
            if (visibility == 0f) continue
            val size = if (visibility < 1f) null else cities.texts.sizeOf(cities.nameOf(city))
            val label = if (city.point == ring) {
                LabelSpot(city, dot, Rect(dot, RING.toPx()), size, (RING + 2.dp).toPx(), dots)
            } else {
                LabelSpot(city, dot, mark, size, CITY_DISTANCE.toPx(), dotsAndRing)
            }
            // The one that was tapped chooses its side first.
            spots.add(if (city.point == ring) 0 else spots.size, CitySpot(city, dot, visibility, label))
        }
        spots
    }

    /** Null when it cannot be seen. */
    private fun ringArea(view: GlobeView, ring: GeoPoint?): List<Rect>? {
        val position = view.positionOf(ring ?: return null)
        return if (position.height <= 0) null else listOf(Rect(Offset(position.x.toFloat(), position.y.toFloat()), with(density) { RING.toPx() }))
    }

    /** Where the labels belong when the globe stays like this, for [LabelFades]. See [labelSides]. */
    fun sides(view: GlobeView, before: Map<Any, LabelSide?>, room: LabelRoom, ring: GeoPoint?): Map<Any, LabelSide> {
        val spots = spots(view, ring)
        val cities = citySpots(view, room, spots, ring)
        return labelSides(spots.map { it.label } + cities.map { it.label }, room, before, gap, lead)
    }

    /** The labels that can be seen now. */
    private fun shown(spots: List<Spot>, cities: List<CitySpot>, fades: LabelFades, room: LabelRoom): List<ShownLabel> {
        val first by lazy(LazyThreadSafetyMode.NONE) { labelSides(spots.map { it.label }, room, emptyMap(), gap, lead) }
        val taken = mutableListOf<Rect>()
        fun textOf(key: Any) = if (key is GlobeCity) this.cities!!.nameOf(key) else spots.first { it.label.key == key }.marker.text
        // Those that go come last, because they have to make room. The palest is the very last: it is gone first, so none comes back.
        val order = compareByDescending<LabelSpot> { fades.stays(it.key) }.thenByDescending { fades.alphaOf(it.key) ?: 1f }
        return (spots.map { it.label } + cities.map { it.label }).filter { it.size != null }.sortedWith(order).mapNotNull { spot ->
            val key = spot.key
            val fade = fades.alphaOf(key)
            // A place is there from the first frame on. A city comes softly.
            val side = (if (fade == null) first[key] else fades.sideOf(key)) ?: return@mapNotNull null
            val area = spot.areaAt(side)
            // It is gone before anything cuts it, however quickly the globe turns. While it rests, there is always more room than that.
            val distance = minOf(spot.spaceAround(area, room), taken.minOfOrNull(area::distanceTo) ?: Float.POSITIVE_INFINITY)
            if (fades.stays(key) || fade != 0f) taken += area
            // Not quite the whole gap, because the last digits of two calculations may differ.
            val alpha = (fade ?: 1f) * (distance / (gap * 0.99f)).coerceIn(0f, 1f)
            if (alpha == 0f) null else ShownLabel(key, textOf(key), area, alpha, side)
        }
    }

    fun shown(view: GlobeView, fades: LabelFades, room: LabelRoom, ring: GeoPoint?): List<ShownLabel> {
        val spots = spots(view, ring)
        return shown(spots, citySpots(view, room, spots, ring), fades, room)
    }

    /** @param numberAt what the colour of a place stands for. Null when there is none. */
    fun DrawScope.draw(
        view: GlobeView, fades: LabelFades, room: LabelRoom = LabelRoom.Endless, ring: GeoPoint? = null, numberAt: (GeoPoint) -> String? = { null },
    ) {
        val spots = spots(view, ring)
        val cities = citySpots(view, room, spots, ring)
        val labels = shown(spots, cities, fades, room)
        // First all dots, so that none of them covers a number. The place where the phone is comes first in the list, and lies on top.
        for (spot in cities) drawDot(spot, spot.visibility * (1 - spot.coveredBy(labels)))
        for (spot in spots.asReversed()) drawDot(spot)
        for (label in labels) {
            if (label.key is GlobeCity) drawCity(label, numberAt(label.key.point)) else {
                val marker = spots.first { it.label.key == label.key }.marker
                drawPlace(label, marker, marker.number ?: numberAt(marker.place.point))
            }
        }
    }

    private fun DrawScope.drawPlace(label: ShownLabel, marker: Marker, number: String?) {
        val line = Line(texts ?: return, marker.name, number)
        if (line.width == 0f) return
        val area = label.tight(line.width + 2 * PADDING.toPx())
        val corners = CornerRadius(area.height / 2)
        val frame = FRAME.toPx()
        drawRoundRect(colors.surface, area.topLeft, area.size, corners, alpha = label.alpha)
        val inside = area.deflate(frame / 2)
        drawRoundRect(marker.place.color, inside.topLeft, inside.size, CornerRadius(inside.height / 2), Stroke(frame), label.alpha)
        line.draw(this, area.topLeft + Offset(PADDING.toPx(), 1.dp.toPx()), colors.textPrimary, label.alpha)
    }

    private fun DrawScope.drawCity(label: ShownLabel, number: String?) {
        val cities = cities ?: return
        val line = Line(cities.texts, label.text, number)
        val start = label.tight(line.width).topLeft
        line.draw(this, start, cities.colors.halo, label.alpha, Stroke(2.5.dp.toPx(), join = StrokeJoin.Round))
        line.draw(this, start, cities.colors.line, label.alpha)
    }

    /** The room is for the widest number. What is left of it is away from the dot. */
    private fun ShownLabel.tight(width: Float): Rect {
        val rest = area.width - width
        val left = area.left + when (side) {
            LabelSide.Right -> 0f
            LabelSide.Left -> rest
            LabelSide.Above, LabelSide.Below -> rest / 2
        }
        return Rect(left, area.top, left + width, area.bottom)
    }

    /** A name with its number. */
    private inner class Line(texts: GlobeLabelTexts, name: String, number: String?) {
        private val first = texts.measure(name)
        private val second = number?.let(texts::measure)
        private val start = texts.startOfNumber(name)
        val width = if (second == null) first.size.width.toFloat() else start + second.size.width

        fun draw(scope: DrawScope, at: Offset, color: Color, alpha: Float, style: DrawStyle = Fill) = with(scope) {
            drawText(first, color, at, alpha, drawStyle = style)
            // Chinese letters come from another font, which is higher.
            if (second != null) drawText(second, color, at + Offset(start, first.firstBaseline - second.firstBaseline), alpha, drawStyle = style)
        }
    }

    /** From 0 to 1, how much the label of another place lies on this dot. Half of a dot between two letters looks like a mistake, so it goes. */
    private fun CitySpot.coveredBy(labels: List<ShownLabel>): Float =
        labels.filter { it.key !== city && it.area.overlaps(Rect(dot, with(density) { CITY_RING.toPx() })) }.maxOfOrNull { it.alpha } ?: 0f

    private fun DrawScope.drawDot(spot: CitySpot, alpha: Float) {
        val colors = cities!!.colors
        drawCircle(colors.halo, CITY_RING.toPx(), spot.dot, alpha)
        drawCircle(colors.city, CITY_DOT.toPx(), spot.dot, alpha)
    }

    private fun DrawScope.drawDot(spot: Spot) {
        val place = spot.marker.place
        drawCircle(colors.surface, place.radius.toPx(), spot.dot, spot.visibility)
        drawCircle(place.color, DOT.toPx(), spot.dot, spot.visibility)
    }

    private val GlobePlace.color get() = if (isCurrentLocation) colors.rain else colors.temperature

    /** With its ring. The place where the phone is has a wide one. */
    private val GlobePlace.radius get() = if (isCurrentLocation) DOT + 3.dp else DOT + 1.5.dp

    /** @param reach how far away a finger can be and still mean it. */
    private class Candidate(val target: GlobeTarget, val distance: Float, val reach: Float)

    /**
     * What a finger means: the place of the user or the city of the world whose dot or label is the nearest. A city must be close: next
     * to it, the user means the place that is there. Null then, and when there is nothing at all.
     *
     * @param labels those that can be seen.
     */
    fun targetAt(position: Offset, view: GlobeView, room: LabelRoom, labels: List<ShownLabel> = emptyList()): GlobeTarget? = with(density) {
        val areas = labels.associate { it.key to it.area }
        fun toLabel(key: Any) = areas[key]?.let { maxOf(it.distanceTo(Rect(position, position)), 0f) } ?: Float.POSITIVE_INFINITY
        fun toDot(dot: Offset) = (dot - position).getDistance()
        val spots = spots(view, ring = null)
        val places = spots.filter { it.visibility > 0 }.map {
            Candidate(GlobeTarget(it.marker.place.point, saved = it.marker.place), minOf(toDot(it.dot), toLabel(it.label.key)), FINGER.toPx())
        }
        val cities = citySpots(view, room, spots, ring = null).flatMap {
            val target = GlobeTarget(it.city.point, city = it.city)
            listOfNotNull(
                Candidate(target, toLabel(it.city), CITY_LABEL_FINGER.toPx()),
                Candidate(target, toDot(it.dot), CITY_FINGER.toPx()).takeIf { _ -> it.visibility * (1 - it.coveredBy(labels)) > 0.5f },
            )
        }
        (places + cities).minByOrNull { it.distance }?.takeIf { it.distance < it.reach }?.target
    }

    private companion object {
        val DOT = 4.dp

        /** Of a city of the world. */
        val CITY_DOT = 2.dp
        val CITY_RING = 3.dp
        val CITY_DISTANCE = 5.dp
        val CITY_FINGER = 14.dp
        val CITY_LABEL_FINGER = 4.dp

        /** Between the name and the number. It grows with the letters. */
        val NAME_GAP = 4.sp

        /** Of the label of a place: around the text, and the line around everything. */
        val PADDING = 7.dp
        val FRAME = 1.5.dp

        /** Around the place that the user has tapped. */
        val RING = 13.5.dp

        /** Half of what a finger covers. */
        val FINGER = 26.dp

        /** Close to the edge of the globe a place is seen from the side. There its marker fades. */
        const val HIDDEN = 0.05
        const val VISIBLE = 0.2
    }
}

/** What the user has tapped: a place of their own, a city of the world, or any other point. */
@Immutable
internal class GlobeTarget(val point: GeoPoint, val saved: GlobePlace? = null, val city: GlobeCity? = null)

/** The same place, also when its name or its temperature changes. */
private val GlobePlace.key: Any get() = point to isCurrentLocation

/** @param time of the picture on the screen, null when it is the one for now. @param cities of the world, see [globeCities]. */
@Composable
internal fun rememberGlobeMarkers(
    places: List<GlobePlace>, layer: GlobeLayer, time: Instant?, units: Units, cities: List<GlobeCity> = emptyList(),
): GlobeMarkers {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val style = MaterialTheme.typography.labelMedium
    val (colors, globeColors) = AppTheme.colors to globeColors()
    val density = LocalDensity.current
    val resources = LocalResources.current
    // In another language, the resources are still the same object.
    val locale = LocalConfiguration.current.locales[0]
    val here = stringResource(R.string.weather_my_location)
    val (own, world) = remember(measurer, style, density, layer, units, resources, locale) {
        val widest = resources.widestNumbers(layer, units)
        fun texts(style: TextStyle) = GlobeLabelTexts(measurer, style, density, widest)
        texts(style.copy(fontWeight = FontWeight.SemiBold)) to texts(style.copy(fontWeight = FontWeight.Medium))
    }
    return remember(places, time, own, world, cities, colors, globeColors, here) {
        val markers = places.map { place ->
            // The weather page has no sum of these three hours.
            val temperature = if (layer == GlobeLayer.Temperature) place.temperatureAt(time) else null
            GlobeMarkers.Marker(place, place.name.ifEmpty { if (place.isCurrentLocation) here else "" }, temperature?.let { resources.globeNumber(layer, it, units) })
        }
        GlobeMarkers(markers, colors, density, own, GlobeMarkers.Cities(cities, world, globeColors, isChinese = locale.language == "zh"))
    }
}

/** What stands behind a name: "7°" or "1.2 mm". */
internal fun Resources.globeNumber(layer: GlobeLayer, value: Double, units: Units): String = when (layer) {
    GlobeLayer.Temperature -> formatTemperature(value, units.temperature)
    GlobeLayer.Precipitation -> formatPrecipitation(value, units.precipitation)
}

/** In Celsius and in mm. All other numbers have as many digits as one of them, or fewer. */
private fun Resources.widestNumbers(layer: GlobeLayer, units: Units): List<String> = when (layer) {
    GlobeLayer.Temperature -> listOf(-48.0, 48.0)
    GlobeLayer.Precipitation -> listOf(0.0, 0.8, 8.8, 48.8)
}.map { globeNumber(layer, it, units) }

/** Where the user has tapped. */
internal fun DrawScope.drawChosenPoint(view: GlobeView, point: GeoPoint, colors: GlobeColors, accent: Color) {
    val position = view.positionOf(point)
    if (position.height <= 0) return
    val center = Offset(position.x.toFloat(), position.y.toFloat())
    drawCircle(colors.halo, 11.dp.toPx(), center, alpha = 0.6f, style = Stroke(5.dp.toPx()))
    drawCircle(colors.line, 11.dp.toPx(), center, style = Stroke(2.5.dp.toPx()))
    drawCircle(colors.halo, 4.5.dp.toPx(), center)
    drawCircle(accent, 3.dp.toPx(), center)
}
