package io.github.handsomevictor.weather.ui.globe

import android.content.res.Resources
import android.icu.text.NumberFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.PrecipitationUnit
import io.github.handsomevictor.weather.core.TemperatureUnit
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.domain.globe.GlobeLayer
import io.github.handsomevictor.weather.domain.globe.GlobeScale
import io.github.handsomevictor.weather.ui.components.describePrecipitation
import io.github.handsomevictor.weather.ui.components.label
import io.github.handsomevictor.weather.ui.components.textLocale
import io.github.handsomevictor.weather.ui.theme.AppTheme

/** @param position from the left end of the bar, from 0 to 1. */
@Immutable
internal data class LegendTick(val text: String, val position: Float)

/** Round numbers in the unit of the user, at the place of their colour. */
internal fun legendTicks(layer: GlobeLayer, units: Units, resources: Resources): List<LegendTick> = when (layer) {
    GlobeLayer.Temperature -> {
        val values = if (units.temperature == TemperatureUnit.Celsius) listOf(-40, -20, 0, 20, 40) else listOf(-40, 0, 40, 80)
        values.map { LegendTick("$it°", LEGEND_TEMPERATURES.partOf(units.temperature.toCelsius(it.toDouble()))) }
    }
    GlobeLayer.Precipitation -> {
        val values = when (units.precipitation) {
            PrecipitationUnit.Millimeters -> listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0)
            PrecipitationUnit.Inches -> listOf(0.05, 0.1, 0.2, 0.5, 1.0)
        }
        val format = NumberFormat.getInstance(resources.textLocale)
        values.map { LegendTick(format.format(it), PRECIPITATION.shareOf(units.precipitation.toMillimeters(it)).toFloat()) }
    }
}

/** "°C", or "mm / 3 h". */
internal fun legendUnit(layer: GlobeLayer, units: Units, resources: Resources): String = when (layer) {
    GlobeLayer.Temperature -> resources.getString(units.temperature.label)
    GlobeLayer.Precipitation -> resources.getString(R.string.globe_unit_amount, resources.getString(units.precipitation.label))
}

/** The same for a screen reader, in one sentence. It would spell "mm / 3 h". */
internal fun describeLegend(layer: GlobeLayer, units: Units, resources: Resources): String {
    val ticks = legendTicks(layer, units, resources)
    if (layer == GlobeLayer.Temperature) return resources.getString(R.string.globe_legend, ticks.first().text, ticks.last().text)
    fun amount(tick: LegendTick) = resources.describePrecipitation(PRECIPITATION.valueAt(tick.position.toDouble()), units.precipitation)
    return resources.getString(R.string.globe_legend_amount, amount(ticks.first()), amount(ticks.last()))
}

/** Which colour means what. */
@Composable
internal fun GlobeLegend(layer: GlobeLayer, colors: GlobeColors, units: Units, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    // In another language, the resources are still the same object.
    val configuration = LocalConfiguration.current
    val ticks = remember(layer, units, resources, configuration) { legendTicks(layer, units, resources) }
    val unit = remember(layer, units, resources, configuration) { legendUnit(layer, units, resources) }
    val description = remember(layer, units, resources, configuration) { describeLegend(layer, units, resources) }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val texts = remember(ticks, measurer, style) { ticks.map { measurer.measure(it.text, style, softWrap = false, maxLines = 1) } }
    val textColor = AppTheme.colors.textSecondary
    val height = with(LocalDensity.current) { BAR + 4.dp + texts.maxOf { it.size.height }.toDp() }

    Row(modifier.clearAndSetSemantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(
            Modifier.weight(1f).height(height).drawWithCache {
                val bar = Size(size.width, BAR.toPx())
                val brush = Brush.horizontalGradient(List(STEPS + 1) { colors.legendColor(layer, it / STEPS.toFloat()) })
                val corner = CornerRadius(bar.height / 2)
                val centers = ticks.map { it.position * size.width }
                val places = legendPositions(centers, texts.map { it.size.width.toFloat() }, size.width, gap = 6.dp.toPx())
                val textTop = bar.height + 4.dp.toPx()
                onDrawBehind {
                    // Little rain lets the ground shine through, also here.
                    drawRoundRect(colors.land, size = bar, cornerRadius = corner)
                    drawRoundRect(brush, size = bar, cornerRadius = corner)
                    places.forEachIndexed { index, left -> if (left != null) drawText(texts[index], textColor, Offset(left, textTop)) }
                }
            },
        )
        Text(unit, color = textColor, style = style, softWrap = false)
    }
}

/**
 * Where the texts begin, in pixels. They are centred below their colour, but not outside of the bar. One that would touch the one
 * before is left out.
 */
internal fun legendPositions(centers: List<Float>, widths: List<Float>, room: Float, gap: Float): List<Float?> {
    var end = Float.NEGATIVE_INFINITY
    return centers.zip(widths) { center, width ->
        val left = (center - width / 2).coerceIn(0f, maxOf(0f, room - width))
        if (left < end + gap) null else left.also { end = it + width }
    }
}

private fun GlobeColors.legendColor(layer: GlobeLayer, position: Float) = when (layer) {
    GlobeLayer.Temperature -> {
        val scale = GlobeScale(LEGEND_TEMPERATURES.start, LEGEND_TEMPERATURES.endInclusive, isLogarithmic = false)
        ramp(layer, scale).colorAt(position.toDouble())
    }
    GlobeLayer.Precipitation -> ramp(layer, PRECIPITATION).colorAt(position.toDouble())
}

private fun ClosedFloatingPointRange<Double>.partOf(value: Double) = ((value - start) / (endInclusive - start)).toFloat()

/** In Celsius. Only the poles in winter and a few deserts are outside. */
private val LEGEND_TEMPERATURES = -50.0..50.0

/** The same scale as that of the pictures. */
private val PRECIPITATION = GlobeScale(0.0, 50.0, isLogarithmic = true)
private val BAR = 10.dp
private const val STEPS = 40
