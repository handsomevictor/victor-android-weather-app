package io.github.handsomevictor.weather.ui.climate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ComparisonTableTest {
    /** "|" where a line may end, "+" for the invisible character, "_" for the space that does not break. */
    private fun shown(value: String) =
        value.asValueParts().joinToString("|").replace('\u2060', '+').replace('\u00a0', '_')

    @Test
    fun `a value only breaks before its next number`() {
        assertEquals("10_小+时|12_分+钟", shown("10 小时 12 分钟"))
        assertEquals("4_h|26_min", shown("4 h 26 min"))
        assertEquals("8_月|25.5°", shown("8 月 25.5°"))
        assertEquals("Jan|-4.0°", shown("Jan -4.0°"))
        assertEquals("1,604_mm", shown("1,604 mm"))
        assertEquals("<1", shown("<1"))
    }

}
