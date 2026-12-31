package io.github.handsomevictor.weather.ui.update

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.update.Release
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.domain.update.releaseNotes
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.sectionTitle
import io.github.handsomevictor.weather.update.InstallProblem

/** A new version: what to do now, and below it what is new. The notes can be long, so the button comes first. */
@Composable
internal fun ReleaseCard(release: Release, step: UpdateStep, actions: UpdateActions) {
    SettingsCard(stringResource(R.string.updates_new_version, release.version.toString())) {
        Changing(step, key = { it::class }, stepTransition()) { Step(it, release, actions) }
        Notes(release.notes)
    }
}

@Composable
private fun stepTransition(): AnimatedContentTransitionScope<UpdateStep>.() -> ContentTransform {
    val motion = MaterialTheme.motionScheme
    return {
        fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) using
            SizeTransform { _, _ -> motion.defaultSpatialSpec() }
    }
}

/** One sentence, and what can be done now. */
@Composable
private fun Step(step: UpdateStep, release: Release, actions: UpdateActions) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.cardPadding, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
        // The numbers of a download change too often to be read out.
        val isRead = step !is UpdateStep.Loading
        Text(
            sentence(step, release), Modifier.semantics { if (isRead) liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
        when (step) {
            UpdateStep.Offer -> Action(R.string.updates_install, actions.onInstall)
            is UpdateStep.Loading -> Running(step.loaded.toFloat() / step.size, actions.onCancel)
            UpdateStep.Verifying -> Running(1f, actions.onCancel)
            is UpdateStep.LoadingFailed -> {
                val goesOn = step.problem == UpdateProblem.Interrupted
                Action(if (goesOn) R.string.updates_continue else R.string.problem_retry, actions.onInstall)
            }
            UpdateStep.Permission -> Action(R.string.updates_open_setting, actions.onOpenSetting)
            UpdateStep.Ready -> Action(R.string.updates_install_ready, actions.onInstall)
            UpdateStep.Installing -> Cancel(actions.onCancel)
            is UpdateStep.InstallingFailed -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Action(R.string.problem_retry, actions.onInstall)
                if (step.explanation != null) {
                    TextButton(onClick = { actions.onExplain(step.explanation) }) { Text(stringResource(R.string.updates_explanation)) }
                }
            }
        }
    }
}

@Composable
private fun sentence(step: UpdateStep, release: Release): String {
    val context = LocalContext.current
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    return when (step) {
        UpdateStep.Offer -> stringResource(R.string.updates_size, size(release.apk.size))
        is UpdateStep.Loading -> stringResource(R.string.updates_loading, size(step.loaded), size(step.size))
        UpdateStep.Verifying -> stringResource(R.string.updates_verifying)
        is UpdateStep.LoadingFailed -> stringResource(step.problem.sentence, release.version.toString())
        UpdateStep.Permission -> stringResource(R.string.updates_permission)
        UpdateStep.Ready -> stringResource(R.string.updates_ready)
        UpdateStep.Installing -> stringResource(R.string.updates_installing)
        is UpdateStep.InstallingFailed -> stringResource(step.problem.sentence)
    }
}

@Composable
private fun Action(@StringRes label: Int, onClick: () -> Unit) {
    Button(onClick) { Text(stringResource(label), fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun ColumnScope.Running(progress: Float, onCancel: () -> Unit) {
    LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), color = AppTheme.colors.rain, trackColor = AppTheme.colors.divider)
    Cancel(onCancel)
}

/** At the other side than the button that was there before, so that a double tap does not stop what it has started. */
@Composable
private fun ColumnScope.Cancel(onClick: () -> Unit) {
    TextButton(onClick, Modifier.align(Alignment.End)) { Text(stringResource(R.string.updates_cancel)) }
}

@Composable
private fun Notes(markdown: String) {
    val heading = stringResource(R.string.updates_notes_heading)
    val notes = remember(markdown, heading) { releaseNotes(markdown, heading) }
    if (notes.isEmpty()) return
    val style = MaterialTheme.typography.bodyMedium
    Column(Modifier.padding(horizontal = Dimens.cardPadding, vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.updates_notes), color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.sectionTitle)
        for (note in notes) {
            // On one baseline, because Chinese lines are higher than the one of the dot.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note.isEntry) {
                    Text("•", Modifier.alignByBaseline().clearAndSetSemantics {}, color = AppTheme.colors.textSecondary, style = style)
                }
                Text(note.text, Modifier.alignByBaseline(), style = style)
            }
        }
    }
}

@get:StringRes
internal val UpdateProblem.sentence: Int
    get() = when (this) {
        UpdateProblem.NoConnection -> R.string.updates_no_connection
        UpdateProblem.Unreachable -> R.string.updates_unreachable
        UpdateProblem.Interrupted -> R.string.updates_interrupted
        UpdateProblem.Paused -> R.string.updates_paused
        UpdateProblem.NotFound -> R.string.updates_file_not_found
        UpdateProblem.SourceError -> R.string.updates_source_error
        UpdateProblem.UnreadableAnswer -> R.string.updates_unreadable
        UpdateProblem.NoSpace -> R.string.updates_no_space
        UpdateProblem.WrongChecksum -> R.string.updates_wrong_checksum
        UpdateProblem.WrongApp -> R.string.updates_wrong_app
        UpdateProblem.WrongSignature -> R.string.updates_wrong_signature
    }

@get:StringRes
private val InstallProblem.sentence: Int
    get() = when (this) {
        InstallProblem.Blocked -> R.string.updates_blocked
        InstallProblem.Incompatible -> R.string.updates_incompatible
        InstallProblem.NoSpace -> R.string.updates_no_space
        InstallProblem.DeveloperNotChecked -> R.string.updates_developer_not_checked
        InstallProblem.DeveloperRefused -> R.string.updates_developer_refused
        InstallProblem.Unknown -> R.string.updates_not_installed
    }
