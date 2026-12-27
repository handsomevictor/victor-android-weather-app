package io.github.handsomevictor.weather.core

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import io.github.handsomevictor.weather.R
import java.util.Locale

/** The language of the app. Android stores it, and shows the same choice in the system settings. */
enum class AppLanguage(private val tag: String?) {
    System(null),
    Chinese("zh"),
    English("en"),
    ;

    fun apply(context: Context) {
        context.localeManager.applicationLocales =
            if (tag == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
    }

    companion object {
        fun current(context: Context): AppLanguage {
            val locales = context.localeManager.applicationLocales
            if (locales.isEmpty) return System
            return entries.firstOrNull { it.tag == locales[0].language } ?: System
        }

        /** The language that is not on the screen now. */
        fun other(context: Context): AppLanguage = if (context.getString(R.string.widget_language) == Chinese.tag) English else Chinese
    }
}

internal val Context.localeManager: LocaleManager get() = getSystemService(LocaleManager::class.java)

/**
 * For texts that are not made by the window of the app, such as those of the widgets.
 *
 * Android gives a new language to the window, but not always to the rest of a process that runs already:
 * without this, an app that was started by a widget refresh shows two languages at once.
 */
fun Context.inAppLanguage(): Context {
    val chosen = localeManager.applicationLocales
    val language = if (chosen.isEmpty) localeManager.systemLocales else chosen
    if (language.isEmpty || resources.configuration.locales[0] == language[0]) return this
    return createConfigurationContext(Configuration().apply { setLocales(language) })
}

/** The language of the texts that the user sees. Chinese or English: a phone in another language shows English texts. */
fun Context.textLanguage(): Locale = Locale.forLanguageTag(inAppLanguage().getString(R.string.widget_language))

/** True when this context and the phone use the same language. The clock of a widget always uses the one of the phone. */
fun Context.speaksLikePhone(): Boolean =
    localeManager.systemLocales[0]?.language == getString(R.string.widget_language)
