package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeView
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import java.time.Instant

/**
 * What is marked on the globe:
 * - The places of the user: a dot for each, and a small label with the temperature that the weather page has.
 * - The larger cities of the world, with small dots and without a frame. They make room for the places of the user.
 */
internal class GlobeMarkers(
    private val markers: List<Marker>, private val colors: AppColors, private val density: Density, private val cities: Cities? = null,
) {
    class Marker(val place: GlobePlace, val text: TextLayoutResult?)

    /** @param hasNumbers whether there is room for the temperature behind the name. */
    class Cities(val all: List<GlobeCity>, val texts: GlobeCityTexts, val colors: GlobeColors, val hasNumbers: Boolean)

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
            val size = marker.text?.size?.let { Size(it.width + 12.dp.toPx(), it.height + 2.dp.toPx()) }.takeIf { visibility == 1f }
            val label = LabelSpot(marker.place.key, dot, Rect(dot, radius.toPx()), size, maxOf(DOT + 5.dp, radius + 2.dp).toPx(), chosen.takeUnless { isChosen }.orEmpty())
            Spot(marker, dot, visibility, label)
        }
    }

    /** Those in the free part of the page. Below the dot of a place of the user there is none, and no label lies on such a dot. */
    private fun citySpots(view: GlobeView, room: LabelRoom, places: List<Spot>, ring: GeoPoint?): List<CitySpot> = with(density) {
        val cities = cities ?: return emptyList()
        val zoom = view.radius / GlobeCity.USUAL_RADIUS.toPx()
        val between = CITY_NAME_GAP.toPx()
        val dots = places.map { it.label.mark }
        val dotsAndRing = dots + ringArea(view, ring).orEmpty()
        val spots = mutableListOf<CitySpot>()
        for (city in cities.all) {
            val appearing = 1 - (city.zoom / zoom - 1) / APPEARING
            // All others need even more room.
            if (appearing <= 0) break
            val position = view.positionOf(city.direction)
            if (position.height <= HIDDEN) continue
            val dot = Offset(position.x.toFloat(), position.y.toFloat())
            if (dot !in room.page) continue
            val mark = Rect(dot, CITY_RING.toPx())
            val free = (dots.minOfOrNull(mark::distanceTo) ?: gap) / gap
            val visibility = minOf(((position.height - HIDDEN) / (VISIBLE - HIDDEN)).toFloat(), appearing.toFloat(), free).coerceIn(0f, 1f)
            if (visibility == 0f) continue
            val size = if (visibility < 1f) null else {
                val name = cities.texts.measure(cities.texts.nameOf(city)).size
                Size(name.width + if (cities.hasNumbers) between + cities.texts.widestNumber else 0f, name.height.toFloat())
            }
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
        fun textOf(key: Any) = if (key is GlobeCity) this.cities!!.texts.nameOf(key) else spots.first { it.label.key == key }.marker.text!!.layoutInput.text.text
        // Those that go come last, because they have to make room. The palest is the very last: it is gone first, so none comes back.
        val order = compareByDescending<LabelSpot> { fades.stays(it.key) }.thenByDescending { fades.alphaOf(it.key) ?: 1f }
        return (spots.map { it.label } + cities.map { it.label }).filter { it.size != null }.sortedWith(order).mapNotNull { spot ->
            val key = spot.key
            val fade = fades.alphaOf(key)
            // A place is there from the first frame on. A city comes softly, because the globe always finds new ones.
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

    /** @param numberAt the temperature that the colour of a place stands for. Null when there is none. */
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
            if (label.key is GlobeCity) drawCity(label, label.key, numberAt) else drawPlace(label, spots.first { it.label.key == label.key }.marker.text!!)
        }
    }

    private fun DrawScope.drawPlace(label: ShownLabel, text: TextLayoutResult) {
        val area = label.area
        drawRoundRect(colors.surface, area.topLeft, area.size, CornerRadius(area.height / 2), alpha = label.alpha)
        drawText(text, colors.textPrimary, area.topLeft + Offset(6.dp.toPx(), 1.dp.toPx()), label.alpha)
    }

    private fun DrawScope.drawCity(label: ShownLabel, city: GlobeCity, numberAt: (GeoPoint) -> String?) {
        val cities = cities ?: return
        val name = cities.texts.measure(label.text)
        val number = if (cities.hasNumbers) numberAt(city.point)?.let(cities.texts::measure) else null
        val start = name.size.width + CITY_NAME_GAP.toPx()
        val rest = label.area.width - if (number == null) name.size.width.toFloat() else start + number.size.width
        // The room is for the widest number. What is left of it is away from the dot.
        val left = label.area.left + when (label.side) {
            LabelSide.Right -> 0f
            LabelSide.Left -> rest
            LabelSide.Above, LabelSide.Below -> rest / 2
        }
        val outline = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round)
        // Chinese letters come from another font, which is higher.
        val lower = if (number == null) 0f else name.firstBaseline - number.firstBaseline
        for ((color, style) in listOf(cities.colors.halo to outline, cities.colors.line to Fill)) {
            drawText(name, color, Offset(left, label.area.top), label.alpha, drawStyle = style)
            if (number != null) drawText(number, color, Offset(left + start, label.area.top + lower), label.alpha, drawStyle = style)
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
        drawCircle(if (place.isCurrentLocation) colors.rain else colors.temperature, DOT.toPx(), spot.dot, spot.visibility)
    }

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
        val CITY_NAME_GAP = 3.sp

        /** The part of its zoom before a city is there completely. */
        const val APPEARING = 0.08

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

/** @param time of the picture on the screen, null when it is the one for now. */
@Composable
internal fun rememberGlobeMarkers(places: List<GlobePlace>, time: Instant?, units: Units, cities: GlobeMarkers.Cities? = null): GlobeMarkers {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val style: TextStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val colors = AppTheme.colors
    val density = LocalDensity.current
    return remember(places, time, units, cities, measurer, style, colors, density) {
        GlobeMarkers(
            places.map { place ->
                val text = place.temperatureAt(time)?.let { formatTemperature(it, units.temperature) }
                GlobeMarkers.Marker(place, text?.let { measurer.measure(it, style, softWrap = false, maxLines = 1, density = density) })
            },
            colors, density, cities,
        )
    }
}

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
