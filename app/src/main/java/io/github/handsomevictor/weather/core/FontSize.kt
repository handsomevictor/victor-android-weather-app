package io.github.handsomevictor.weather.core

/**
 * How large the texts of the app are. The font size of the phone still counts: this multiplies it.
 * The widgets belong to the home screen, they only follow the phone.
 */
enum class FontSize(private val factor: Float) {
    Small(0.9f),
    Standard(1f),
    Large(1.15f),
    VeryLarge(1.3f),
    ;

    /** @param phone the font scale of the phone. Both together never pass [LARGEST_FONT_SCALE]. */
    fun scale(phone: Float): Float = (phone * factor).coerceAtMost(LARGEST_FONT_SCALE)
}

/**
 * The largest size that Android itself offers, and the largest one that every page is tested with. Beyond it, Android and Compose no
 * longer spare the large letters: at 2.0, the temperature of 88 sp is drawn with 90 dp, and at 2.1 it would have 185 dp.
 */
const val LARGEST_FONT_SCALE = 2f
