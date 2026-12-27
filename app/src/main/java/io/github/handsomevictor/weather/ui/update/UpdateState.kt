package io.github.handsomevictor.weather.ui.update

import android.content.Intent
import io.github.handsomevictor.weather.data.repo.UpdateFile
import io.github.handsomevictor.weather.domain.update.Release
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.update.InstallProblem
import io.github.handsomevictor.weather.update.InstallState
import java.time.Instant

/** What the update page shows. */
data class UpdateState(
    val isAutomatic: Boolean,
    val isChecking: Boolean = false,
    /** Why the check that the user asked for did not work. */
    val problem: UpdateProblem? = null,
    /** The last check that worked. */
    val checkedAt: Instant? = null,
    /** Null when there is no newer version, or when nobody has looked yet. */
    val release: Release? = null,
    val step: UpdateStep = UpdateStep.Offer,
    /** Everything is ready, and the user wants it. */
    val opensInstaller: Boolean = false,
    /** Android wants to ask the user something. */
    val question: Intent? = null,
)

/** Where the user is on the way to the new version. Every step has one sentence and one button. */
sealed interface UpdateStep {
    data object Offer : UpdateStep
    data class Loading(val loaded: Long, val size: Long) : UpdateStep
    data object Verifying : UpdateStep
    data class LoadingFailed(val problem: UpdateProblem) : UpdateStep

    /** The user has to allow this app to install something. */
    data object Permission : UpdateStep
    data object Ready : UpdateStep

    /** It is up to Android now. */
    data object Installing : UpdateStep
    data class InstallingFailed(val problem: InstallProblem, val explanation: Intent? = null) : UpdateStep
}

fun updateStep(file: UpdateFile, install: InstallState, isAllowed: Boolean): UpdateStep = when (file) {
    UpdateFile.None -> UpdateStep.Offer
    is UpdateFile.Loading -> UpdateStep.Loading(file.loaded, file.size)
    UpdateFile.Checking -> UpdateStep.Verifying
    is UpdateFile.Failed -> UpdateStep.LoadingFailed(file.problem)
    is UpdateFile.Ready -> when {
        install == InstallState.Working || install is InstallState.Asking -> UpdateStep.Installing
        !isAllowed -> UpdateStep.Permission
        install is InstallState.Failed -> UpdateStep.InstallingFailed(install.problem, install.explanation)
        else -> UpdateStep.Ready
    }
}
