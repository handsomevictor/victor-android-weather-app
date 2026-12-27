package io.github.handsomevictor.weather.ui.weather

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion

/**
 * A number whose digits roll when it changes: up when it gets larger, down when it gets smaller. Digits
 * that stay the same do not move. The first number is simply there.
 *
 * @param value the number in [text], only for the direction.
 */
@Composable
fun RollingNumber(text: String, value: Int?, style: TextStyle, modifier: Modifier = Modifier) {
    val last = remember { intArrayOf(value ?: 0) }
    val isLarger = remember(value) { ((value ?: 0) >= last[0]).also { last[0] = value ?: 0 } }
    val motion = MaterialTheme.motionScheme
    if (LocalReduceMotion.current) {
        Text(text, modifier, style = style, softWrap = false, maxLines = 1)
        return
    }
    Row(modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }) {
        text.forEachIndexed { index, digit ->
            // Counted from the end, so that the ones are still the ones when a second digit comes.
            key(text.length - index) {
                AnimatedContent(
                    targetState = digit,
                    transitionSpec = {
                        val direction = if (isLarger) 1 else -1
                        slideInVertically(motion.defaultSpatialSpec()) { it * direction } + fadeIn(motion.defaultEffectsSpec()) togetherWith
                            slideOutVertically(motion.defaultSpatialSpec()) { -it * direction } + fadeOut(motion.defaultEffectsSpec()) using
                            SizeTransform(clip = true) { _, _ -> motion.defaultSpatialSpec() }
                    },
                    label = "digit",
                ) { Text(it.toString(), style = style, softWrap = false, maxLines = 1) }
            }
        }
    }
}
