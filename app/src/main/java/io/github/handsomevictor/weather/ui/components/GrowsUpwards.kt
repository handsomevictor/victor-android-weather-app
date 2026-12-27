package io.github.handsomevictor.weather.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/**
 * The upper part of a page that scrolls. When the letters get another size, this part gets another height and would push the rest away
 * from the finger, even out of the screen. So the page scrolls by as much, in the same frame.
 *
 * An alignment line could tell where the rest is too. But to answer that, Compose places the page while it measures it, and an icon that
 * is new in this frame, as the mark of the chosen size, is not drawn then.
 */
internal class UpperPart {
    var height = 0

    /** Of the last layout, or null before the first one. */
    var fontScale: Float? = null
}

/** For the upper part itself. */
internal fun Modifier.isUpperPart(part: UpperPart): Modifier = layout { measurable, constraints ->
    val content = measurable.measure(constraints)
    part.height = content.height
    layout(content.width, content.height) { content.place(0, 0) }
}

/** For the page. Outside of the modifier that scrolls, because that one has to know the new height of the page first. */
internal fun Modifier.growsUpwards(part: UpperPart, scroll: ScrollState): Modifier = layout { measurable, constraints ->
    // Without observing the position, or Compose would measure the page again in every frame of scrolling.
    val target = Snapshot.withoutReadObservation { scroll.value } - part.height
    val page = measurable.measure(constraints)
    if (part.fontScale != null && part.fontScale != fontScale) {
        // A page that got shorter may have moved already, because it cannot stay behind its end.
        Snapshot.withoutReadObservation { scroll.dispatchRawDelta((target + part.height - scroll.value).toFloat()) }
    }
    part.fontScale = fontScale
    layout(page.width, page.height) { page.place(0, 0) }
}
