package io.github.handsomevictor.weather.ui.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WholeWordsTest {
    /** "+" for the invisible character, "_" for the space that does not break. */
    private fun shown(text: String) = text.withWholeWords().replace('\u2060', '+').replace('\u00a0', '_')

    @Test
    fun `a line only breaks between words`() {
        assertEquals("阴_· 最+高_10° 最+低_-6°", shown("阴 · 最高 10° 最低 -6°"))
        assertEquals("18 km/h 西+南", shown("18 km/h 西南"))
        assertEquals("Overcast_· High_10°, low_-6°", shown("Overcast · High 10°, low -6°"))
        assertEquals("My location_· Updated_08:17", shown("My location · Updated 08:17"))
        assertEquals("约_5_分+钟+后+开+始+下+雨，约_3_小+时", shown("约 5 分钟后开始下雨，约 3 小时"))
        assertEquals("", shown(""))
    }

    @Test
    fun `only a long name gets places for a new line`() {
        fun shown(text: String) = text.withBreaksInLongNames().replace('\u200b', '|')
        assertEquals("Saint-|Paul-|Trois-|Châteaux", shown("Saint-Paul-Trois-Châteaux"))
        assertEquals("vigilance.|meteofrance.|fr", shown("vigilance.meteofrance.fr"))
        assertEquals("https://|creativecommons.|org/|licenses/|by/4.0/", shown("https://creativecommons.org/licenses/by/4.0/"))
        assertEquals("Paris, Île-de-France", shown("Paris, Île-de-France"))
        assertEquals("2026-12-23T16:05:00.5Z", shown("2026-12-23T16:05:00.5Z"))
    }

    @Test
    fun `a date is never broken`() {
        fun shown(text: String) = text.withWholeWords().replace('\u2060', '~')
        assertTrue(shown("地球上 · 12月30日 15:00：6°").contains("12~月~30~日 15:00"))
        assertEquals("Dec 30 15:00", shown("Dec 30 15:00").replace('\u00a0', ' '))
    }
}
