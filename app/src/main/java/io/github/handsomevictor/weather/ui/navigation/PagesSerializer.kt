package io.github.handsomevictor.weather.ui.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.serialization.NavBackStackSerializer
import androidx.navigation3.runtime.serialization.NavKeySerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * The pages of one tab, as Android keeps them while the app is not running.
 *
 * If the next version of the app ever gets them, a page may not exist there any more, or need other values. The tab then starts with
 * its [first] page, instead of a crash right after an update. Android 13 and 17 start the next version without them. The names of the
 * pages stay the same, see proguard-rules.pro.
 */
internal class PagesSerializer(private val first: NavKey) : KSerializer<NavBackStack<NavKey>> {
    private val pages = NavBackStackSerializer(NavKeySerializer<NavKey>())
    override val descriptor: SerialDescriptor get() = pages.descriptor

    override fun serialize(encoder: Encoder, value: NavBackStack<NavKey>) = pages.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): NavBackStack<NavKey> = try {
        pages.deserialize(decoder)
    } catch (_: ClassNotFoundException) {
        NavBackStack(first)
    } catch (_: IllegalArgumentException) {
        // This is also what the library for serialization throws.
        NavBackStack(first)
    }
}
