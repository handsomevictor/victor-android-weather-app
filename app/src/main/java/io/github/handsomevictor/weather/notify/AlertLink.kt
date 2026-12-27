package io.github.handsomevictor.weather.notify

import android.content.Context
import android.content.Intent
import android.net.Uri
import io.github.handsomevictor.weather.MainActivity

private const val SHOW_ALERT = "io.github.handsomevictor.weather.SHOW_ALERT"

/** Opens the page of one alert. The id is in the address, because Android ignores extras when it compares two intents. */
fun Context.alertIntent(id: String): Intent = Intent(this, MainActivity::class.java)
    .setAction(SHOW_ALERT)
    .setData(Uri.fromParts("alert", id, null))
    // The app that is already open shows it, instead of a second one on top.
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** The same as the icon of the app: it comes back as the user has left it. */
fun Context.appIntent(): Intent = Intent(this, MainActivity::class.java)
    .setAction(Intent.ACTION_MAIN)
    .addCategory(Intent.CATEGORY_LAUNCHER)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/**
 * Which alert to show. Null when the app was opened in another way, also when Android repeats an old intent from the list of
 * recent apps.
 */
fun Intent.alertId(): String? =
    data?.schemeSpecificPart?.takeIf { action == SHOW_ALERT && flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }
