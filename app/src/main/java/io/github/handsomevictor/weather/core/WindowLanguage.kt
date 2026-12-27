package io.github.handsomevictor.weather.core

import android.app.Activity
import io.github.handsomevictor.weather.R

/** The answer of Android needs a few hundredths of a second. A page in the old language is still better than none at all. */
private const val LONGEST_WAIT_MILLIS = 1_000L

/**
 * Gives a window the language of the app when it still has an older one.
 *
 * Android tells a new language only to the windows of a process that runs. When it has ended the app in the background and
 * the user then changes the language in the settings of Android, the window comes back in the old language. Asking for the
 * language of the app once more, now that the process runs, tells it to this window. The window and its pages stay open.
 *
 * The first picture waits for the answer, so nobody sees the page in the old language first.
 *
 * @param shown the language of the texts that the window would draw now, as in R.string.widget_language
 */
fun Activity.catchUpWithLanguage(shown: () -> String?) {
    // "English" and "like the phone" look the same on an English phone. Later, when the phone changes its language, they do not.
    if (inAppLanguage() === this) return
    localeManager.applicationLocales = localeManager.applicationLocales

    val wanted = textLanguage().language
    if (getString(R.string.widget_language) == wanted) return
    holdFirstPicture(LONGEST_WAIT_MILLIS) { shown() == wanted }
}
