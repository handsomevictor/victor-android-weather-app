package io.github.handsomevictor.weather.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import io.github.handsomevictor.weather.R
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf

/** Puts a widget on the home screen, as the launcher does. */
fun Context.bindWidget(kind: WidgetKind, id: Int) {
    val manager = AppWidgetManager.getInstance(this)
    val info = AppWidgetProviderInfo()
    info.provider = ComponentName(this, kind.provider)
    info.initialLayout = R.layout.widget_empty
    shadowOf(manager).addInstalledProvider(info)
    shadowOf(manager).setAllowedToBindAppWidgets(true)
    assertTrue(manager.bindAppWidgetIdIfAllowed(id, info.provider))
}
