package io.github.handsomevictor.weather.ui.components

import android.content.Context

/** Opens a page in the browser. The address should be there to read, for a phone without one. */
fun Context.openWebPage(address: String) = openLink(address)
