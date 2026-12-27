package io.github.handsomevictor.weather.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.data.local.SavedSecret
import io.github.handsomevictor.weather.data.local.SecretStore
import io.github.handsomevictor.weather.data.repo.KeyAnswer
import io.github.handsomevictor.weather.data.repo.KeyRefusal
import io.github.handsomevictor.weather.data.repo.MeteoFranceAccess
import io.github.handsomevictor.weather.data.repo.MeteoFranceApi
import io.github.handsomevictor.weather.data.repo.MeteoFranceKeyCheck
import io.github.handsomevictor.weather.data.repo.cleanKey
import io.github.handsomevictor.weather.data.repo.keyExpiry
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.work.RefreshTrigger
import io.github.handsomevictor.weather.work.WidgetRefresher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Instant
import javax.inject.Inject

/** Why the text of the user was not saved. */
enum class KeyProblem { NotAKey, NotSaved }

/** Everything about the key except the key itself. */
data class KeyPageState(
    val saved: SavedSecret,
    val expiry: Instant? = null,
    val isExpired: Boolean = false,
    val isTesting: Boolean = false,
    /** What each API has said the last time. An API that is missing here was not asked yet. */
    val answers: Map<MeteoFranceApi, KeyAnswer> = emptyMap(),
    val problem: KeyProblem? = null,
)

@HiltViewModel
class MeteoFranceKeyViewModel @Inject constructor(
    private val secrets: SecretStore,
    private val access: MeteoFranceAccess,
    private val check: MeteoFranceKeyCheck,
    private val refresher: WidgetRefresher,
    private val clock: Clock,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel() {
    private data class Test(
        val isRunning: Boolean = false,
        val answers: Map<MeteoFranceApi, KeyAnswer> = emptyMap(),
        val problem: KeyProblem? = null,
    )

    private val lastTest = MutableStateFlow(Test())
    private var running: Job? = null

    val state = combine(
        secrets.saved.map { it to if (it == SavedSecret.Readable) secrets.get()?.let(::keyExpiry) else null },
        // The background work also learns that the key does not work any more.
        access.refusals.map { refusals -> refusals.mapValues { (_, refusal) -> refusal.answer } },
        lastTest,
    ) { (saved, expiry), refusals, test ->
        KeyPageState(
            saved, expiry, isExpired = expiry != null && expiry < clock.instant(), test.isRunning,
            if (test.isRunning) test.answers else refusals + test.answers, test.problem,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Saves it and tries it at once. The text stays in the field until [onSaved]. */
    fun save(pasted: String, onSaved: () -> Unit) = latest {
        val key = cleanKey(pasted)
        if (key == null || !secrets.set(key)) {
            lastTest.value = Test(problem = if (key == null) KeyProblem.NotAKey else KeyProblem.NotSaved)
            return@latest
        }
        onSaved()
        access.reset()
        ask(key)
        // The weather station shows at once what the key is good for.
        scope.launch { refresher.refresh(RefreshTrigger.Pulled, inApp = true) }
    }

    fun test() = latest { secrets.get()?.let { ask(it) } }

    fun delete() = latest {
        secrets.delete()
        access.reset()
        lastTest.value = Test()
    }

    /** One after the other, so that each answer shows as soon as it is there. */
    private suspend fun ask(key: String) {
        lastTest.value = Test(isRunning = true)
        for (api in MeteoFranceApi.entries) {
            val answer = check.ask(api, key)
            lastTest.update { it.copy(answers = it.answers + (api to answer)) }
        }
        check.remember(lastTest.value.answers)
        lastTest.update { it.copy(isRunning = false) }
    }

    /** What the user does last counts. */
    private fun latest(block: suspend () -> Unit) {
        running?.cancel()
        running = viewModelScope.launch { block() }
    }

    private val KeyRefusal.answer
        get() = when (this) {
            KeyRefusal.Invalid -> KeyAnswer.Invalid
            KeyRefusal.NotSubscribed -> KeyAnswer.NotSubscribed
        }
}
