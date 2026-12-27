package io.github.handsomevictor.weather.ui.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.BuildConfig
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.domain.update.UpdateProblem
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.SettingsPage
import io.github.handsomevictor.weather.ui.components.SwitchRow
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalReduceMotion
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What the user can do on the update page. */
class UpdateActions(
    val onAutomatic: (Boolean) -> Unit = {},
    val onCheck: () -> Unit = {},
    val onInstall: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onOpenSetting: () -> Unit = {},
    val onExplain: (Intent) -> Unit = {},
)

@Composable
fun UpdateScreen(onBack: () -> Unit, model: UpdateViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    // The user comes back from the settings of the phone, perhaps with another answer.
    LifecycleResumeEffect(Unit) {
        model.onVisible()
        onPauseOrDispose {}
    }
    // A new state only arrives while the page is visible. These two need that: Android ignores a question from an app in the background.
    val question = state?.question
    LaunchedEffect(question) {
        if (question != null) {
            activity?.startActivity(question)
            model.onAsked()
        }
    }
    val opensInstaller = state?.opensInstaller == true
    LaunchedEffect(opensInstaller) { if (opensInstaller) model.openInstaller() }

    val actions = remember(model, context) {
        UpdateActions(
            onAutomatic = model::setAutomatic, onCheck = model::check, onInstall = model::install, onCancel = model::cancel,
            onOpenSetting = {
                // The installer opens as soon as the user comes back with a yes.
                model.install()
                context.openInstallSetting()
            },
            onExplain = { context.open(it) },
        )
    }
    UpdateScreen(state, BuildConfig.VERSION_NAME, onBack, actions)
}

/** @param state null for the moment until the settings are read. */
@Composable
fun UpdateScreen(state: UpdateState?, installed: String, onBack: () -> Unit, actions: UpdateActions) {
    SettingsPage(stringResource(R.string.updates_title), onBack) {
        if (state == null) return@SettingsPage
        CheckCard(state, installed, actions)
        val motion = MaterialTheme.motionScheme
        val rise = with(LocalDensity.current) { 8.dp.roundToPx() }
        Changing(
            state,
            key = { it.release?.version },
            transition = {
                fadeIn(motion.defaultEffectsSpec()) + slideInVertically(motion.defaultSpatialSpec()) { rise } togetherWith
                    fadeOut(motion.fastEffectsSpec()) using null
            },
        ) { shown ->
            if (shown.release != null) ReleaseCard(shown.release, shown.step, actions)
        }
    }
}

/**
 * Goes from one content to the next one. Without animations that takes one frame. AnimatedContent would need a second one, and would
 * show both contents on top of each other in the first.
 */
@Composable
internal fun <T> Changing(
    state: T, key: (T) -> Any?, transition: AnimatedContentTransitionScope<T>.() -> ContentTransform, content: @Composable (T) -> Unit,
) {
    if (LocalReduceMotion.current) {
        content(state)
    } else {
        AnimatedContent(state, contentKey = key, transitionSpec = transition, label = "changing") { content(it) }
    }
}

@Composable
private fun CheckCard(state: UpdateState, installed: String, actions: UpdateActions) {
    SettingsCard(stringResource(R.string.updates_installed, installed)) {
        SwitchRow(
            title = stringResource(R.string.updates_automatic),
            text = stringResource(R.string.updates_automatic_text),
            checked = state.isAutomatic,
            onChange = actions.onAutomatic,
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = Dimens.cardPadding, vertical = 8.dp), Arrangement.spacedBy(10.dp)) {
            Button(actions.onCheck) { Text(stringResource(R.string.updates_check), fontWeight = FontWeight.SemiBold) }
            // Below the button: the result can need more lines, and nothing may move away under the finger.
            Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(2.dp)) {
                Text(result(state), style = MaterialTheme.typography.bodyMedium)
                if (state.checkedAt != null) {
                    Text(
                        stringResource(R.string.updates_last_check, state.checkedAt.local(stringResource(R.string.updates_check_time))),
                        color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun result(state: UpdateState): String = when {
    state.isChecking -> stringResource(R.string.updates_checking)
    state.problem == UpdateProblem.NotFound -> stringResource(R.string.updates_list_not_found)
    state.problem != null -> stringResource(state.problem.sentence)
    state.release != null -> stringResource(R.string.updates_available, state.release.version.toString())
    state.checkedAt != null -> stringResource(R.string.updates_newest)
    else -> stringResource(R.string.updates_never_checked)
}

@Composable
private fun Instant.local(pattern: String): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(this, pattern, locale) { DateTimeFormatter.ofPattern(pattern, locale).format(atZone(ZoneId.systemDefault())) }
}

private fun Context.openInstallSetting() {
    val app = "package:$packageName".toUri()
    // The page about this app exists on every phone, and leads to the same switch.
    if (!open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app))) open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
}

private fun Context.open(page: Intent): Boolean = try {
    startActivity(page)
    true
} catch (_: ActivityNotFoundException) {
    false
}
