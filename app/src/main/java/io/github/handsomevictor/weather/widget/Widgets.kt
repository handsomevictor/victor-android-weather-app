package io.github.handsomevictor.weather.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.SizeF
import android.widget.RemoteViews
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.Units
import io.github.handsomevictor.weather.core.inAppLanguage
import io.github.handsomevictor.weather.data.local.RefreshLogDao
import io.github.handsomevictor.weather.data.local.Settings
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.WeatherRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.key
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/** Draws all widgets on the home screen from what is saved on the phone. Never waits for the network. */
@Singleton
class Widgets @Inject constructor(
    @param:ApplicationContext private val application: Context,
    private val places: PlaceRepository,
    private val weather: WeatherRepository,
    private val log: RefreshLogDao,
    private val settings: Settings,
    private val clock: Clock,
) {
    private val context: Context get() = application.inAppLanguage()
    private val manager = AppWidgetManager.getInstance(application)
    private val drawing = Mutex()

    fun exist(): Boolean = manager.widgets(context).isNotEmpty()

    private suspend fun content(place: Place?, refreshing: Boolean): WidgetContent {
        val weather = place?.let { weather.weather(it.point).first() }
        return WidgetContent.of(weather, tried = !refreshing && log.observe().first().isNotEmpty(), clock.instant(), ZoneId.systemDefault())
    }

    /**
     * @param only draw these, or all when it is null.
     * @param refreshing a refresh is about to begin.
     * @return what they show, or null when there is nothing to draw.
     */
    suspend fun update(only: Set<Int>? = null, refreshing: Boolean = false): WidgetContent? = drawing.withLock {
        val widgets = manager.widgets(context).filterKeys { only == null || it in only }
        if (widgets.isEmpty()) return@withLock null
        // The place where the phone is comes first. Without it, the first one that the user has saved.
        val place = places.all.first().firstOrNull()
        val content = content(place, refreshing)
        val palettes = widgetPalettes(context, settings.systemWidgetColors.first())
        val units = settings.units.first()
        for ((id, kind) in widgets) {
            val sizes = kind.sizes(manager.getAppWidgetOptions(id))
            val views = views(kind, sizes, content, palettes, units)
            manager.updateAppWidget(id, RemoteViews(sizes.associateWith { views.build(kind, it, content, open(place.key)) }))
        }
        content
    }

    /** Android refuses a widget whose images need more memory than one and a half screens. */
    private fun views(kind: WidgetKind, sizes: List<SizeF>, content: WidgetContent, palettes: WidgetPalettes, units: Units): WidgetViews {
        val sharp = WidgetViews(context, palettes, units)
        val needed = sizes.sumOf { sharp.pictureBytes(kind, it, content) }
        val allowed = context.resources.displayMetrics.let { it.widthPixels.toLong() * it.heightPixels * 4 }
        return if (needed <= allowed) sharp else WidgetViews(context, palettes, units, quality = sqrt(allowed.toDouble() / needed).toFloat())
    }

    /** What the launcher shows when it asks whether to add this widget. */
    suspend fun preview(kind: WidgetKind): RemoteViews = preview(kind, widgetPalettes(context, settings.systemWidgetColors.first()), settings.units.first())

    private fun preview(kind: WidgetKind, palettes: WidgetPalettes, units: Units) =
        views(kind, WidgetViews.previewSizes(kind), sampleContent(), palettes, units).preview(kind)

    /** All widgets show the same place. */
    private fun open(place: Long): PendingIntent =
        PendingIntent.getActivity(context, 0, context.widgetIntent(place), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Real pictures for the list of widgets. Android allows only a few updates in an hour. */
    suspend fun updatePreviews() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        // Android forgets the pictures whenever the app is updated.
        val updated = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val units = settings.units.first()
        val wanted = "$updated ${context.getString(R.string.widget_language)} $units"
        if (settings.widgetPreviews() == wanted) return
        val palettes = widgetPalettes(context, systemColors = false)
        val done = WidgetKind.entries.all { kind ->
            manager.setWidgetPreview(
                ComponentName(context, kind.provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, preview(kind, palettes, units),
            )
        }
        if (done) settings.setWidgetPreviews(wanted)
    }
}
