package io.github.handsomevictor.weather.core

import android.app.Activity
import android.os.SystemClock
import android.view.ViewTreeObserver

/**
 * Keeps the start picture of Android on the screen until the window [isReady]. The window is built in the meantime as always,
 * only nobody sees it.
 *
 * @param atMostMillis how much longer the start picture may stay than without this. After that, a window that is not ready is
 *   still better than none at all.
 */
fun Activity.holdFirstPicture(atMostMillis: Long, isReady: () -> Boolean) {
    val content = window.decorView
    var latest = 0L
    content.viewTreeObserver.addOnPreDrawListener(
        object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val now = SystemClock.uptimeMillis()
                if (latest == 0L) latest = now + atMostMillis
                val draws = isReady() || now >= latest
                if (draws) content.viewTreeObserver.removeOnPreDrawListener(this)
                return draws
            }
        },
    )
}
