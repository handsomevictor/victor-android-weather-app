package io.github.handsomevictor.weather.ui.alerts

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import io.github.handsomevictor.weather.alert
import io.github.handsomevictor.weather.domain.alerts.OfficialText
import io.github.handsomevictor.weather.domain.alerts.OtherDanger
import io.github.handsomevictor.weather.domain.alerts.Phenomenon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

/** The title is the same on the card, on the page of the alert, in the notification and in the diagnostics. */
@RunWith(RobolectricTestRunner::class)
class AlertNameTest {
    private fun titleIn(language: Locale, vararg names: Pair<String, String>, phenomenon: Phenomenon = Phenomenon.Other): String {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val resources = context.createConfigurationContext(Configuration().apply { setLocale(language) }).resources
        return resources.alertTitle(alert(phenomenon = phenomenon).copy(texts = names.map { (of, name) -> OfficialText(of, name) }))
    }

    /** As in Moscow. The Chinese app said "Other dangers". */
    @Test
    fun `a danger without a kind has a Chinese name too`() {
        assertEquals("橙色预警 · 其他危险", titleIn(Locale.CHINA, "en" to "Other dangers", "ru" to "Прочие опасности"))
        assertEquals("橙色预警 · 其他危险", titleIn(Locale.CHINA, "ru" to "Прочие опасности"))
        assertEquals("橙色预警 · 小船航行危险", titleIn(Locale.CHINA, "en-US" to "Small Craft Advisory"))
        assertEquals("橙色预警 · 特殊天气", titleIn(Locale.CHINA, "en-CA" to "special weather statement", "fr-CA" to "bulletin météorologique spécial"))
    }

    @Test
    fun `an issuer that writes in the language of the app has the last word`() {
        assertEquals("Orange alert · Small Craft Advisory", titleIn(Locale.ENGLISH, "en-US" to "Small Craft Advisory"))
        assertEquals("橙色预警 · 地质灾害气象风险", titleIn(Locale.CHINA, "zh-CN" to "地质灾害气象风险"))
        assertEquals("Orange alert · Landslides", titleIn(Locale.ENGLISH, "zh-CN" to "地质灾害气象风险"))
    }

    /** Better in another language than not at all. */
    @Test
    fun `a name that nobody has seen before stays as it is`() {
        assertEquals("橙色预警 · Something new", titleIn(Locale.CHINA, "en" to "Something new"))
        assertEquals("橙色预警 · 其他危险", titleIn(Locale.CHINA))
        assertEquals("橙色预警 · 其他危险", titleIn(Locale.CHINA, "en" to " "))
    }

    @Test
    fun `every name of the app is Chinese in the Chinese app`() {
        val examples = mapOf(
            OtherDanger.Tsunami to "Tsunami Warning", OtherDanger.Volcano to "Volcano Warning", OtherDanger.Landslide to "Landslide",
            OtherDanger.LowWater to "Low Water Advisory", OtherDanger.RiverLevel to "Hydrologic Outlook", OtherDanger.DryAir to "Dry air",
            OtherDanger.Sun to "UV", OtherDanger.Visibility to "Low visibility", OtherDanger.Thaw to "Thaw", OtherDanger.Livestock to "Sheep Grazier Warning",
            OtherDanger.Hiking to "Bushwalkers Weather Alert", OtherDanger.Traffic to "Road Weather Alert", OtherDanger.SmallBoats to "Small Craft Advisory",
            OtherDanger.Sea to "Marine Weather Statement", OtherDanger.SevereWeather to "Severe Weather Warning",
            OtherDanger.SpecialWeather to "Special Weather Statement", OtherDanger.Unnamed to "Other dangers",
        )
        assertEquals(OtherDanger.entries.toSet(), examples.keys)
        val titles = examples.map { (danger, name) ->
            assertEquals(danger, OtherDanger.of(name))
            titleIn(Locale.CHINA, "en-US" to name)
        } + Phenomenon.entries.minus(Phenomenon.Other).map { titleIn(Locale.CHINA, "en-US" to "Something", phenomenon = it) }
        assertEquals(titles.size, titles.distinct().size)
        for (title in titles) assertTrue(title, title.none { it in 'a'..'z' || it in 'A'..'Z' })
    }
}
