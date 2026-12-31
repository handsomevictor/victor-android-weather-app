package io.github.handsomevictor.weather.widget

import android.app.PendingIntent
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.LocaleSpan
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.ColorInt
import androidx.core.graphics.createBitmap
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.formatTemperature
import io.github.handsomevictor.weather.core.speaksLikePhone
import io.github.handsomevictor.weather.domain.ChartHour
import io.github.handsomevictor.weather.domain.DayForecast
import io.github.handsomevictor.weather.domain.HoursGeometry
import io.github.handsomevictor.weather.domain.WeatherCondition
import io.github.handsomevictor.weather.domain.hoursGeometry
import io.github.handsomevictor.weather.ui.components.describe
import io.github.handsomevictor.weather.ui.components.hourLabel
import io.github.handsomevictor.weather.ui.components.widestHourLabel
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Builds the views of one widget. The launcher shows them in its own process, so all texts are resolved here, in the language of the app, and
 * every colour and picture is sent for both themes. [WidgetPlanner] decides where everything is.
 *
 * @param quality less than 1 draws the pictures with fewer pixels, to save memory.
 */
class WidgetViews(
    private val context: Context,
    private val palettes: WidgetPalettes,
    private val units: Units = Units(),
    private val quality: Float = 1f,
) {
    private val resources: Resources = context.resources
    private val density = resources.displayMetrics.density * quality
    private val language: Locale = Locale.forLanguageTag(resources.getString(R.string.widget_language))
    private val spokenDay = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(language, "EEEEMMMMd"), language)

    /** Small texts follow the font size of the phone, up to a limit. The widget does not get larger. */
    private val fontScale = resources.configuration.fontScale.coerceIn(1f, 1.3f)

    fun build(kind: WidgetKind, size: SizeF, content: WidgetContent, onClick: PendingIntent? = null): RemoteViews {
        val texts = texts(content)
        val plan = plan(kind, size, content, texts)
        // Old data has only one colour, and nothing in the background that speaks of the weather.
        val shown = if (content.state == WidgetState.Stale) WidgetPalettes(palettes.light.stale(), palettes.dark.stale(), palettes.skies) else palettes
        return Building(shown, plan, content, texts).views(onClick)
    }

    internal fun texts(content: WidgetContent) = WidgetTexts(resources, language, content, units)

    internal fun plan(kind: WidgetKind, size: SizeF, content: WidgetContent, texts: WidgetTexts = texts(content)) =
        WidgetPlanner(size, texts, content, fontScale, hourWidths(content)).plan(kind)

    /**
     * The picture for the list of widgets. The launcher draws it as large as its own cells, which are often narrower and higher than in the
     * design, and takes the largest one that fits.
     */
    fun preview(kind: WidgetKind): RemoteViews = RemoteViews(previewSizes(kind).associateWith { build(kind, it, sampleContent(place = resources.getString(R.string.widget_sample_place))) })

    /** The memory that all pictures need, for both themes. */
    fun pictureBytes(kind: WidgetKind, size: SizeF, content: WidgetContent): Long {
        val plan = plan(kind, size, content)
        val sky = if (palettes.skies == null) 0f else size.width * size.height * SkyPicture.FINE * SkyPicture.FINE * quality * quality
        val days = (plan.days?.count ?: 0) * (DAY_ICON * DAY_ICON + DAY_BAR * size.width / 2)
        val sharp = (listOfNotNull(plan.hours, plan.icon).map { it.width * it.height }.sum() + days) * density * density
        val themes = if (palettes.light == palettes.dark) 1 else 2
        // A little more, because every side is rounded to whole pixels.
        return (4 * 1.05 * (2 * sky + themes * sharp)).toLong()
    }

    private fun hourWidths(content: WidgetContent) = HourWidths(
        label = max(Type.width(resources.widestHourLabel(), HoursGeometry.LABEL * fontScale, Type.REGULAR), Type.width(resources.getString(R.string.chart_now), HoursGeometry.LABEL * fontScale, Type.MEDIUM)),
        // Always with room for this one, so that the number of hours does not change from day to day.
        number = (content.hours.mapNotNull { it.hour.temperature.format() } + "-10°").maxOf { Type.width(it, HoursGeometry.NUMBER * fontScale, Type.MEDIUM) },
        chance = (content.hours.mapNotNull { it.hour.probability } + 90)
            .maxOf { Type.width(resources.getString(R.string.metric_percent, it), HoursGeometry.CHANCE * fontScale, Type.MEDIUM) },
    )

    /** The next hours as they are drawn into [box]. */
    internal fun hours(content: WidgetContent, count: Int, box: Box): Pair<HoursGeometry, HourTexts> {
        val hours = content.hours.take(count).map { it.hour }.ifEmpty { skeleton(count, content.now) }
        val numbers = hours.map { it.temperature.format() }
        val chances = hours.map { hour -> hour.probability?.let { resources.getString(R.string.metric_percent, it) } }
        val widths = hourWidths(content)
        val geometry = hoursGeometry(
            hours, box.width, box.height,
            edge = widths.edge + WidgetPlan.AROUND_HOURS,
            textScale = fontScale,
            numberWidths = numbers.map { Type.width(it.orEmpty(), HoursGeometry.NUMBER * fontScale, Type.MEDIUM) },
            chanceWidths = chances.zip(hours) { text, hour -> Type.width(text.orEmpty(), HoursGeometry.CHANCE * fontScale, HoursPicture.faceOfChance(hour)) },
            dropWidth = HoursPicture.DROP * fontScale,
        )
        val labels = hours.mapIndexed { index, hour ->
            if (index == 0) resources.getString(R.string.chart_now) else resources.hourLabel(hour.time.atZone(content.zone))
        }
        return geometry to HourTexts(numbers, chances, labels)
    }

    /** Nobody sees these numbers. They only give the line a shape before the first weather has come. */
    private fun skeleton(count: Int, now: Instant) = List(count) { ChartHour(now + Duration.ofHours(it.toLong()), 10 + 1.4 * sin(it * 0.8), null) }

    private fun Double?.format(): String? = this?.let { formatTemperature(it, units.temperature) }

    /** The views of one widget while they are made. */
    private inner class Building(
        /** The colours of the weather. */
        private val palettes: WidgetPalettes,
        private val plan: WidgetPlan,
        private val content: WidgetContent,
        private val texts: WidgetTexts,
    ) {
        private val isPanel = plan.shape == WidgetPlan.Shape.Panel

        /** The time is never old. */
        private val clockColors = this@WidgetViews.palettes
        private val views = RemoteViews(context.packageName, if (isPanel) R.layout.widget_panel else R.layout.widget_start)

        fun views(onClick: PendingIntent?): RemoteViews {
            background()
            onClick?.let { views.setOnClickPendingIntent(android.R.id.background, it) }
            views.setViewLayoutWidth(R.id.widget_body, plan.size.width, COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(R.id.widget_body, plan.size.height, COMPLEX_UNIT_DIP)
            text(R.id.widget_time, null, plan.time, Type.LIGHT, colors = clockColors) { text }
            date()
            weather()
            facts()
            hours()
            if (isPanel) days()
            return views
        }

        private fun background() {
            views.setColorStateList(
                android.R.id.background, "setBackgroundTintList",
                ColorStateList.valueOf(palettes.light.surface), ColorStateList.valueOf(palettes.dark.surface),
            )
            val skies = palettes.skies
            views.setViewVisibility(R.id.widget_sky, if (skies == null) View.GONE else View.VISIBLE)
            if (skies == null) return
            val letters = plan.textBoxes(texts, plan.hours?.let { hours(content, plan.hourCount, it) })
            fun picture(sky: SkyPicture) = sky.draw(content.sky, plan.size.width, plan.size.height, SkyPicture.FINE * quality, letters)
            picture(R.id.widget_sky, picture(skies.first), picture(skies.second))
        }

        private fun date() {
            val byAndroid = context.speaksLikePhone()
            val pattern = resources.getString(R.string.widget_date_pattern)
            views.setCharSequence(R.id.widget_date_clock, "setFormat24Hour", pattern)
            views.setCharSequence(R.id.widget_date_clock, "setFormat12Hour", pattern)
            text(R.id.widget_date_clock, null, plan.date.takeIf { byAndroid }, colors = clockColors) { softText }
            text(R.id.widget_date_text, texts.date, plan.date.takeIf { !byAndroid }, colors = clockColors) { softText }
        }

        private fun weather() {
            val isLoading = content.state == WidgetState.Loading
            val words = texts.condition.takeIf { plan.saysWhatToDo }
            text(R.id.widget_temperature, words ?: texts.temperature, plan.temperature.takeIf { !isLoading }, Type.LIGHT, atEnd = isPanel) { text }
            text(R.id.widget_condition, texts.condition, plan.condition, Type.MEDIUM, atEnd = isPanel) { text }
            val range = texts.range?.let { SpannableString(it).apply { setSpan(LocaleSpan(Type.LANGUAGE), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE) } }
            text(R.id.widget_range, range, plan.range, atEnd = isPanel) { softText }
            val place = plan.place
            // Beside the name of the weather in the same colour, and otherwise like the date.
            text(R.id.widget_place, place?.text, place?.at, atEnd = true) { if (place?.isWithCondition == true) text else softText }
            val condition = content.condition
            val icon = plan.icon
            views.setViewVisibility(R.id.widget_icon, if (icon == null || condition == null) View.GONE else View.VISIBLE)
            views.setViewVisibility(R.id.widget_loading, if (isLoading) View.VISIBLE else View.GONE)
            if (isLoading) loading()
            views.setContentDescription(R.id.widget_temperature, texts.spoken)
            if (icon == null || condition == null) return
            place(R.id.widget_icon, icon, atEnd = isPanel)
            both(R.id.widget_icon) { WeatherIcons(it.icons).bitmap(condition, content.isDay, icon.width, density) }
        }

        /** A turning circle where the weather will be. */
        private fun loading() {
            val room = plan.weather
            val size = min(room.height, LARGEST_CIRCLE)
            place(R.id.widget_loading, Box(room.left, room.top + (room.height - size) / 2, size, size), atEnd = isPanel)
            views.setColorStateList(R.id.widget_loading, "setIndeterminateTintList", ColorStateList.valueOf(palettes.light.softText), ColorStateList.valueOf(palettes.dark.softText))
            views.setContentDescription(R.id.widget_loading, texts.condition)
        }

        private fun facts() {
            val place = plan.facts
            views.setViewVisibility(R.id.widget_facts, if (place == null) View.GONE else View.VISIBLE)
            views.removeAllViews(R.id.widget_facts)
            if (place == null) return
            place(R.id.widget_facts, place.box, atEnd = false)
            for (facts in place.rows) {
                val row = RemoteViews(context.packageName, R.layout.widget_fact_row)
                row.setViewLayoutHeight(R.id.widget_fact_row, place.lineHeight, COMPLEX_UNIT_DIP)
                for ((index, fact) in facts.withIndex()) {
                    if (index > 0) row.addView(R.id.widget_fact_row, RemoteViews(context.packageName, R.layout.widget_space))
                    row.addView(R.id.widget_fact_row, view(fact, place.size))
                }
                views.addView(R.id.widget_facts, row)
            }
        }

        private fun view(fact: Fact, size: Float) = RemoteViews(context.packageName, R.layout.widget_fact).apply {
            setContentDescription(R.id.widget_fact, fact.spoken)
            setTextViewText(R.id.widget_fact_text, fact.text)
            setTextViewTextSize(R.id.widget_fact_text, COMPLEX_UNIT_DIP, size)
            color(R.id.widget_fact_text, "setTextColor") { softText }
            setViewVisibility(R.id.widget_fact_icon, if (fact.icon == null) View.GONE else View.VISIBLE)
            if (fact.icon == null) return@apply
            setImageViewResource(R.id.widget_fact_icon, fact.icon)
            setViewLayoutWidth(R.id.widget_fact_icon, size * FACT_ICON, COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.widget_fact_icon, size * FACT_ICON, COMPLEX_UNIT_DIP)
            setViewLayoutMargin(R.id.widget_fact_icon, RemoteViews.MARGIN_END, FACT_ICON_GAP, COMPLEX_UNIT_DIP)
            color(R.id.widget_fact_icon, "setColorFilter") { if (fact.isRain) cold else softText }
        }

        private fun hours() {
            val box = plan.hours
            views.setViewVisibility(R.id.widget_hours, if (box == null) View.GONE else View.VISIBLE)
            if (box == null) return
            place(R.id.widget_hours, box, atEnd = false)
            val (geometry, words) = hours(content, plan.hourCount, box)
            both(R.id.widget_hours) {
                val picture = HoursPicture(geometry, content.hours.take(plan.hourCount), words, it)
                if (content.state == WidgetState.Loading) picture.drawSkeleton(density) else picture.draw(density)
            }
            val shown = content.hours.take(plan.hourCount).map { it.hour }
            views.setContentDescription(R.id.widget_hours, resources.describe(shown, content.zone, units.temperature))
        }

        private fun days() {
            val place = plan.days
            for (id in intArrayOf(R.id.widget_days, R.id.widget_line)) views.setViewVisibility(id, if (place == null) View.GONE else View.VISIBLE)
            views.removeAllViews(R.id.widget_days)
            if (place == null) return
            place(R.id.widget_line, Box(place.box.left, place.line, place.box.width, 1f), atEnd = false)
            views.color(R.id.widget_line, "setBackgroundColor") { line }
            place(R.id.widget_days, place.box, atEnd = false)

            val days = content.days.take(place.count)
            val coldest = days.mapNotNull { it.minTemperature }.minOrNull()
            val warmest = days.mapNotNull { it.maxTemperature }.maxOrNull()
            for ((day, words) in days.zip(texts.days)) {
                val row = RemoteViews(context.packageName, R.layout.widget_day)
                // For a screen reader, in the words of the app. Alone, the numbers say neither what they are nor what the picture shows.
                row.setContentDescription(R.id.widget_day, resources.describe(day, spokenDay.format(day.date), units.temperature))
                row.setViewLayoutHeight(R.id.widget_day, place.rowHeight, COMPLEX_UNIT_DIP)
                for ((id, text) in listOf(
                    R.id.widget_day_name to if (place.hasShortNames) words.shortName else words.name, R.id.widget_day_rain to words.chance.orEmpty().takeIf { place.hasChance }.orEmpty(),
                    R.id.widget_day_low to words.low, R.id.widget_day_high to words.high,
                )) {
                    row.setTextViewText(id, text)
                    row.setTextViewTextSize(id, COMPLEX_UNIT_DIP, place.size)
                    row.color(id, "setTextColor") { if (id == R.id.widget_day_name || id == R.id.widget_day_high) this.text else if (id == R.id.widget_day_rain) this.chance else softText }
                }
                row.setViewLayoutWidth(R.id.widget_day_name, place.nameWidth, COMPLEX_UNIT_DIP)
                row.setViewLayoutWidth(R.id.widget_day_low, place.column, COMPLEX_UNIT_DIP)
                // Without the bar, the space between the two temperatures belongs to the second one.
                row.setViewLayoutWidth(R.id.widget_day_high, place.column + if (place.range == null) DAY_SPACE else 0f, COMPLEX_UNIT_DIP)
                WeatherCondition.of(day.weatherCode)?.let { condition -> row.both(R.id.widget_day_icon) { WeatherIcons(it.icons).bitmap(condition, isDay = true, DAY_ICON, density) } }
                // The drop says what the percentage is about.
                row.setViewVisibility(R.id.widget_day_drop, if (!place.hasChance) View.GONE else if (words.chance == null) View.INVISIBLE else View.VISIBLE)
                row.setImageViewResource(R.id.widget_day_drop, if (words.staysDry) R.drawable.ic_drop_empty_small else R.drawable.ic_drop_small)
                row.color(R.id.widget_day_drop, "setColorFilter") { if (words.staysDry) softText else cold }
                row.setViewVisibility(R.id.widget_day_range, if (place.range == null) View.GONE else View.VISIBLE)
                if (place.range != null) {
                    row.setViewLayoutWidth(R.id.widget_day_range, place.range, COMPLEX_UNIT_DIP)
                    row.both(R.id.widget_day_range) { rangeBar(day, coldest, warmest, place.range, it) }
                }
                views.addView(R.id.widget_days, row)
            }
        }

        /** The part of the range of all days that this day covers, from cold to warm. */
        private fun rangeBar(day: DayForecast, coldest: Double?, warmest: Double?, width: Float, palette: WidgetPalette): Bitmap = picture(width, DAY_BAR) { pen ->
            val round = DAY_BAR / 2
            pen.color = palette.line
            drawRoundRect(0f, 0f, width, DAY_BAR, round, round, pen)
            val (low, high) = (day.minTemperature ?: return@picture) to (day.maxTemperature ?: return@picture)
            val all = max((warmest ?: high) - (coldest ?: low), 1.0)
            val start = ((low - (coldest ?: low)) / all * width).toFloat()
            val length = ((high - low) / all * width).toFloat().coerceAtLeast(DAY_BAR)
            // A shader is as transparent as the colour of its pen.
            pen.color = palette.temperature
            pen.shader = LinearGradient(0f, 0f, width, 0f, palette.cold, palette.temperature, Shader.TileMode.CLAMP)
            drawRoundRect(min(start, width - length), 0f, min(start, width - length) + length, DAY_BAR, round, round, pen)
        }

        private fun picture(width: Float, height: Float, draw: Canvas.(Paint) -> Unit): Bitmap {
            val bitmap = createBitmap((width * density).roundToInt().coerceAtLeast(1), (height * density).roundToInt().coerceAtLeast(1))
            bitmap.density = (density * 160).roundToInt()
            Canvas(bitmap).also { it.scale(density, density) }.draw(Paint(Paint.ANTI_ALIAS_FLAG))
            return bitmap
        }

        /** @param text null for a clock, which writes it by itself. @param at null to hide it. */
        private fun text(id: Int, text: CharSequence?, at: TextPlace?, face: Typeface = Type.REGULAR, atEnd: Boolean = false, colors: WidgetPalettes = palettes, color: WidgetPalette.() -> Int) {
            views.setViewVisibility(id, if (at == null) View.GONE else View.VISIBLE)
            if (at == null) return
            text?.let { views.setTextViewText(id, it) }
            views.setTextViewTextSize(id, COMPLEX_UNIT_DIP, at.size)
            views.setViewLayoutMargin(id, if (atEnd) RemoteViews.MARGIN_END else RemoteViews.MARGIN_START, at.edge, COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(id, RemoteViews.MARGIN_TOP, at.baseline - Type.ascent(at.size, face), COMPLEX_UNIT_DIP)
            views.setColorInt(id, "setTextColor", colors.light.color(), colors.dark.color())
        }

        private fun place(id: Int, box: Box, atEnd: Boolean) {
            views.setViewLayoutMargin(id, if (atEnd) RemoteViews.MARGIN_END else RemoteViews.MARGIN_START, box.left, COMPLEX_UNIT_DIP)
            views.setViewLayoutMargin(id, RemoteViews.MARGIN_TOP, box.top, COMPLEX_UNIT_DIP)
            views.setViewLayoutWidth(id, box.width, COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(id, box.height, COMPLEX_UNIT_DIP)
        }

        private fun RemoteViews.color(id: Int, method: String, color: WidgetPalette.() -> Int) = setColorInt(id, method, palettes.light.color(), palettes.dark.color())

        private fun both(id: Int, draw: (WidgetPalette) -> Bitmap) = views.both(id, draw)

        /** Both themes at once: Android switches between them immediately, without the app. */
        private fun RemoteViews.both(id: Int, draw: (WidgetPalette) -> Bitmap) {
            // On a sky, both have the same colours. Then one picture is enough.
            if (palettes.light == palettes.dark) setImageViewIcon(id, Icon.createWithBitmap(draw(palettes.light))) else picture(id, draw(palettes.light), draw(palettes.dark))
        }

        private fun picture(id: Int, light: Bitmap, dark: Bitmap) = views.picture(id, light, dark)
        private fun RemoteViews.picture(id: Int, light: Bitmap, dark: Bitmap) =
            setIcon(id, "setImageIcon", Icon.createWithBitmap(light), Icon.createWithBitmap(dark))
    }

    companion object {
        fun previewSizes(kind: WidgetKind): List<SizeF> =
            listOf(1.35f, 1f).flatMap { high -> listOf(1f, 0.72f).map { wide -> SizeF(kind.initial.width * wide, kind.initial.height * high) } }

        private const val DAY_BAR = 5f
        private const val LARGEST_CIRCLE = 28f
    }
}
