package io.github.handsomevictor.weather.ui.places

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/**
 * Which place is open on the weather page. The page writes it, and other parts of the app can ask for another
 * place: the list of places, for example. A place is named by its key, because its position in the list can change.
 */
@Singleton
class OpenPlace @Inject constructor() {
    private val _shown = MutableStateFlow<Long?>(null)
    private val _wanted = MutableStateFlow<Long?>(null)
    private val ready = MutableStateFlow<Long?>(null)

    /** Nobody waits longer for the next page, whatever has happened. Longer in tests, where the computer can be busy. */
    internal var patience = 1.seconds

    /** The place that the user sees, or saw last. Null when the app has just been started. */
    val shown: StateFlow<Long?> = _shown.asStateFlow()

    /** The place that is to be opened next. Null when there is no wish. */
    val wanted: StateFlow<Long?> = _wanted.asStateFlow()

    /** Works also before the weather page exists, and before the place is in the list. */
    fun open(key: Long) {
        _wanted.value = key
    }

    /**
     * For a place that has just been added and is wanted. Its page is ready a moment later, and who comes back earlier sees another place
     * first.
     */
    suspend fun awaitPage(key: Long) {
        withTimeoutOrNull(patience) { ready.first { it == null || it == key } }
    }

    /** With this place, the weather page would begin now. Null when there is no weather page: a new one begins with the wanted place. */
    fun onReady(key: Long?) {
        ready.value = key
    }

    /** The page to begin with: the wanted one, otherwise the last one, otherwise the first. */
    fun firstOf(pages: List<Long>): Long = listOf(wanted.value, shown.value).firstOrNull { it in pages } ?: pages.first()

    /** This page stands still in front of the user. */
    fun onShown(key: Long) {
        _shown.value = key
        onOpened(key)
    }

    fun onOpened(key: Long) {
        _wanted.compareAndSet(key, null)
    }
}
