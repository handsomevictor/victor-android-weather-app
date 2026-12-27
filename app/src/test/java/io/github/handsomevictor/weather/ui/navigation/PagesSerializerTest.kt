package io.github.handsomevictor.weather.ui.navigation

import android.os.Bundle
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the next version of the app finds after an update. */
@RunWith(RobolectricTestRunner::class)
class PagesSerializerTest {
    private val serializer = PagesSerializer(first = SettingsRoute)
    private fun saved(): Bundle = encodeToSavedState(serializer, NavBackStack(SettingsRoute, UpdateRoute))
    private fun restored(saved: Bundle): List<NavKey> = decodeFromSavedState(serializer, saved).toList()

    /** As if the pages had been saved by a version with another name for [page]. */
    private fun Bundle.rename(page: String, other: String): Int = keySet().toList().sumOf { key ->
        @Suppress("DEPRECATION")
        when (val value = get(key)) {
            is Bundle -> value.rename(page, other)
            is List<*> -> value.filterIsInstance<Bundle>().sumOf { it.rename(page, other) }
            page -> 1.also { putString(key, other) }
            else -> 0
        }
    }

    @Test
    fun `the pages come back`() = assertEquals(listOf(SettingsRoute, UpdateRoute), restored(saved()))

    @Test
    fun `an unknown page starts the tab again`() {
        for (name in listOf("a.b", Tab::class.java.name)) {
            val saved = saved()
            assertEquals(1, saved.rename(UpdateRoute::class.java.name, name))
            assertEquals(listOf(SettingsRoute), restored(saved))
        }
    }
}
