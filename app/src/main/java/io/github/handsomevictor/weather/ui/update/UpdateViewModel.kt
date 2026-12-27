package io.github.handsomevictor.weather.ui.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.data.local.UpdateSettings
import io.github.handsomevictor.weather.data.repo.UpdateFile
import io.github.handsomevictor.weather.data.repo.UpdateRepository
import io.github.handsomevictor.weather.di.AppScope
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.update.InstallState
import io.github.handsomevictor.weather.update.UpdateInstaller
import io.github.handsomevictor.weather.work.UpdateSchedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    settings: UpdateSettings,
    private val updates: UpdateRepository,
    private val installer: UpdateInstaller,
    private val schedule: UpdateSchedule,
    @param:AppScope private val scope: CoroutineScope,
) : ViewModel() {
    /** @param wantsToInstall the user has tapped the button. The installer opens as soon as the file and the permission are there. */
    private data class Page(
        val isAllowed: Boolean,
        val isChecking: Boolean = false,
        val problem: UpdateProblem? = null,
        val wantsToInstall: Boolean = false,
    )

    private val page = MutableStateFlow(Page(installer.isAllowed()))

    /** Null until the settings are read. */
    val state: StateFlow<UpdateState?> = combine(
        settings.checksAutomatically, updates.lastCheck, updates.file, installer.state, page,
    ) { isAutomatic, last, file, install, page ->
        val step = updateStep(file, install, page.isAllowed)
        UpdateState(
            isAutomatic = isAutomatic,
            isChecking = page.isChecking,
            problem = page.problem,
            checkedAt = last?.time,
            release = last?.newest,
            step = step,
            opensInstaller = page.wantsToInstall && (step == UpdateStep.Ready || step is UpdateStep.InstallingFailed),
            question = (install as? InstallState.Asking)?.question,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setAutomatic(on: Boolean) {
        scope.launch { schedule.setAutomatic(on) }
    }

    fun check() {
        if (page.value.isChecking) return
        page.update { it.copy(isChecking = true, problem = null) }
        viewModelScope.launch {
            val problem = updates.check()
            page.update { it.copy(isChecking = false, problem = problem) }
        }
    }

    /** Loads the file if it is not there yet, and then opens the installer. */
    fun install() {
        val release = state.value?.release ?: return
        page.update { it.copy(wantsToInstall = true) }
        updates.load(release)
    }

    fun cancel() {
        page.update { it.copy(wantsToInstall = false) }
        updates.cancel()
        scope.launch { installer.cancel() }
    }

    /** The user may come back from the settings of the phone. */
    fun onVisible() {
        page.update { it.copy(isAllowed = installer.isAllowed()) }
    }

    fun openInstaller() {
        val file = (updates.file.value as? UpdateFile.Ready)?.file ?: return
        page.update { it.copy(wantsToInstall = false) }
        scope.launch { installer.install(file) }
    }

    fun onAsked() = installer.onAsked()
}
