package io.github.handsomevictor.weather.core

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

@Tag("core")
class FontSizeTest {
    /** What Android offers in its settings. */
    private val phones = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)

    /** In dp, with the curves of Compose. */
    private fun shown(text: TextUnit, phone: Float, size: FontSize) = with(Density(1f, size.scale(phone))) { text.toDp().value }

    @Test
    fun `the standard size is the one of the phone`() {
        for (phone in phones) assertEquals(phone, FontSize.Standard.scale(phone))
    }

    @Test
    fun `the size of the app multiplies the one of the phone`() {
        assertEquals(1.3f, FontSize.VeryLarge.scale(1f))
        assertEquals(1.495f, FontSize.Large.scale(1.3f), 0.001f)
        assertEquals(1.17f, FontSize.Small.scale(1.3f), 0.001f)
    }

    @Test
    fun `both together never pass the largest size that the pages are made for`() {
        for (phone in phones + listOf(2.5f, 5f)) for (size in FontSize.entries) assertTrue(size.scale(phone) <= 2f, "$phone, $size")
        assertEquals(2f, FontSize.VeryLarge.scale(1.8f))
        assertEquals(2f, FontSize.Standard.scale(3f))
    }

    @Test
    fun `every step makes a small text larger, until the limit`() {
        for (phone in phones) for ((step, next) in FontSize.entries.zipWithNext()) {
            val (before, after) = shown(12.sp, phone, step) to shown(12.sp, phone, next)
            if (step.scale(phone) < 2f) assertTrue(after > before * 1.04f, "$phone, $next: $before, $after") else assertEquals(before, after)
        }
    }

    @Test
    fun `the large number hardly grows, because a small text needs it more`() {
        for (phone in phones) for (size in FontSize.entries) {
            val number = shown(88.sp, phone, size)
            assertTrue(number <= 90f, "88 sp are $number dp with $phone, $size")
        }
        assertEquals(26f, shown(14.sp, phone = 2f, FontSize.VeryLarge), 0.01f)
    }
}
