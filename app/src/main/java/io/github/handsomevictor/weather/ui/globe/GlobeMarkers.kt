package io.github.handsomevictor.weather.ui.globe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.platform.LocalDensity
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.domain.globe.GeoPoint
import io.github.handsomevictor.weather.domain.globe.GlobeView
import io.github.handsomevictor.weather.ui.theme.AppColors
import io.github.handsomevictor.weather.ui.theme.AppTheme
import java.time.Instant

/** The places of the user on the globe: a dot for each, and a small label with the temperature. */
internal class GlobeMarkers(private val markers: List<Marker>, private val colors: AppColors, private val density: Density) {
    class Marker(val place: GlobePlace, val text: TextLayoutResult?)

    /** [visibility] of the dot goes down to 0 at the edge of the globe. */
    private class Spot(val marker: Marker, val dot: Offset, val visibility: Float, val label: LabelSpot)

    private val gap = with(density) { 4.dp.toPx() }
    private val lead = with(density) { 8.dp.toPx() }

    val keys: Set<Any> = markers.mapTo(mutableSetOf()) { it.place.key }

    /** @param ring the place that the user has tapped, see [drawChosenPoint]. */
    private fun spots(view: GlobeView, ring: GeoPoint?): List<Spot> = with(density) {
        markers.mapNotNull { marker ->
            val position = view.positionOf(marker.place.point)
            if (position.height <= 0) return@mapNotNull null
            val dot = Offset(position.x.toFloat(), position.y.toFloat())
            val visibility = ((position.height - HIDDEN) / (VISIBLE - HIDDEN)).toFloat().coerceIn(0f, 1f)
            val radius = if (marker.place.point == ring) RING else marker.place.radius
            // A dot that is not complete any more has no label.
            val size = marker.text?.size?.let { Size(it.width + 12.dp.toPx(), it.height + 2.dp.toPx()) }.takeIf { visibility == 1f }
            val label = LabelSpot(marker.place.key, dot, Rect(dot, radius.toPx()), size, maxOf(DOT + 5.dp, radius + 2.dp).toPx())
            Spot(marker, dot, visibility, label)
        }
    }

    /** The place that the user has tapped may be one of the markers. Then its own label moves out of the ring, and no other one is in it. */
    private fun ringArea(spots: List<Spot>, view: GlobeView, ring: GeoPoint?): Rect? {
        if (ring == null || spots.any { it.marker.place.point == ring }) return null
        val position = view.positionOf(ring)
        return if (position.height <= 0) null else Rect(Offset(position.x.toFloat(), position.y.toFloat()), with(density) { RING.toPx() })
    }

    /** Where the labels belong when the globe stays like this, for [LabelFades]. See [labelSides]. */
    fun sides(view: GlobeView, before: Map<Any, LabelSide?>, room: LabelRoom, ring: GeoPoint?): Map<Any, LabelSide> {
        val spots = spots(view, ring)
        return labelSides(spots.map { it.label }, room + ringArea(spots, view, ring), before, gap, lead)
    }

    /** The labels that can be seen now, each with the marker that it belongs to. */
    private fun shown(spots: List<Spot>, view: GlobeView, fades: LabelFades, room: LabelRoom, ring: GeoPoint?): List<Pair<Spot, ShownLabel>> {
        val free = room + ringArea(spots, view, ring)
        val first by lazy(LazyThreadSafetyMode.NONE) { labelSides(spots.map { it.label }, free, emptyMap(), gap, lead) }
        val taken = mutableListOf<Rect>()
        // Those that go come last, because they have to make room. The palest is the very last: it is gone first, so none comes back.
        val order = compareByDescending<Spot> { fades.stays(it.label.key) }.thenByDescending { fades.alphaOf(it.label.key) ?: 1f }
        return spots.filter { it.label.size != null }.sortedWith(order).mapNotNull { spot ->
            val key = spot.label.key
            val fade = fades.alphaOf(key)
            val area = spot.label.areaAt((if (fade == null) first[key] else fades.sideOf(key)) ?: return@mapNotNull null)
            // It is gone before anything cuts it, however quickly the globe turns. While it rests, there is always more room than that.
            val distance = minOf(free.around(area), taken.minOfOrNull(area::distanceTo) ?: Float.POSITIVE_INFINITY)
            if (fades.stays(key) || fade != 0f) taken += area
            // Not quite the whole gap, because the last digits of two calculations may differ.
            val alpha = (fade ?: 1f) * (distance / (gap * 0.99f)).coerceIn(0f, 1f)
            if (alpha == 0f) null else spot to ShownLabel(key, spot.marker.text!!.layoutInput.text.text, area, alpha)
        }
    }

    fun shown(view: GlobeView, fades: LabelFades, room: LabelRoom, ring: GeoPoint?): List<ShownLabel> =
        shown(spots(view, ring), view, fades, room, ring).map { (_, label) -> label }

    fun DrawScope.draw(view: GlobeView, fades: LabelFades, room: LabelRoom = LabelRoom.Endless, ring: GeoPoint? = null) {
        val spots = spots(view, ring)
        // First all dots, so that none of them covers a number.
        for (spot in spots) drawDot(spot)
        for ((spot, label) in shown(spots, view, fades, room, ring)) {
            val area = label.area
            drawRoundRect(colors.surface, area.topLeft, area.size, CornerRadius(area.height / 2), alpha = label.alpha)
            drawText(spot.marker.text!!, colors.textPrimary, area.topLeft + Offset(6.dp.toPx(), 1.dp.toPx()), label.alpha)
        }
    }

    private fun DrawScope.drawDot(spot: Spot) {
        val place = spot.marker.place
        drawCircle(colors.surface, place.radius.toPx(), spot.dot, spot.visibility)
        drawCircle(if (place.isCurrentLocation) colors.rain else colors.textPrimary, DOT.toPx(), spot.dot, spot.visibility)
    }

    /** With its ring. The place where the phone is has a wide one. */
    private val GlobePlace.radius get() = if (isCurrentLocation) DOT + 3.dp else DOT + 1.5.dp

    /** The saved place under a finger. @param labels those that can be seen. */
    fun placeAt(position: Offset, view: GlobeView, labels: List<ShownLabel> = emptyList()): GlobePlace? {
        fun Spot.distance(): Float {
            val label = labels.find { it.key == label.key }?.area?.center
            return minOf((dot - position).getDistance(), label?.let { (it - position).getDistance() } ?: Float.MAX_VALUE)
        }
        val finger = with(density) { FINGER.toPx() }
        return spots(view, ring = null).filter { it.visibility > 0 && it.distance() < finger }.minByOrNull { it.distance() }?.marker?.place
    }

    private companion object {
        val DOT = 4.dp

        /** Around the place that the user has tapped. */
        val RING = 13.5.dp

        /** Half of what a finger covers. */
        val FINGER = 26.dp

        /** Close to the edge of the globe a place is seen from the side. There its marker fades. */
        const val HIDDEN = 0.05
        const val VISIBLE = 0.2
    }
}

/** The same place, also when its name or its temperature changes. */
private val GlobePlace.key: Any get() = point to isCurrentLocation

/** @param time of the picture on the screen, null when it is the one for now. */
@Composable
internal fun rememberGlobeMarkers(places: List<GlobePlace>, time: Instant?, units: Units): GlobeMarkers {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val style: TextStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
    val colors = AppTheme.colors
    val density = LocalDensity.current
    return remember(places, time, units, measurer, style, colors, density) {
        GlobeMarkers(
            places.map { place ->
                val text = place.temperatureAt(time)?.let { formatTemperature(it, units.temperature) }
                GlobeMarkers.Marker(place, text?.let { measurer.measure(it, style, softWrap = false, maxLines = 1, density = density) })
            },
            colors, density,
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
