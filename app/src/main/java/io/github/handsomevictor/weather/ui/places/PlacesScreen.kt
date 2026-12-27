package io.github.handsomevictor.weather.ui.places

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.LocalActivity
import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.AddResult
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.domain.HERE
import io.github.handsomevictor.weather.ui.components.rememberPermissionQuestion
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import kotlinx.coroutines.launch

/** Where the user looks for places, adds them, deletes them and puts them in order. */
@Composable
fun PlacesScreen(onBack: () -> Unit, model: PlacesViewModel = hiltViewModel(), search: PlaceSearchModel = hiltViewModel()) =
    LeavingPage(onBack) { exit -> PlacesPage(exit, model, search) }

@Composable
private fun PlacesPage(exit: Exit, model: PlacesViewModel, search: PlaceSearchModel) {
    val items by model.items.collectAsStateWithLifecycle()
    val snackbars = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    fun open(key: Long) {
        model.open(key)
        exit.leave()
    }

    var isAdding by remember { mutableStateOf(false) }
    fun add(found: FoundPlace) {
        if (isAdding || exit.isUsed) return
        isAdding = true
        scope.launch {
            when (model.add(found)) {
                is AddResult.Added -> {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    exit.leave()
                }
                is AddResult.AlreadyThere -> exit.leave()
                AddResult.TooMany -> {
                    isAdding = false
                    snackbars.currentSnackbarData?.dismiss()
                    snackbars.showSnackbar(Message(R.string.places_too_many, PlaceRepository.MOST_PLACES))
                }
            }
        }
    }

    fun delete(item: PlaceItem) {
        scope.launch {
            val removed = model.remove(item.key) ?: return@launch
            snackbars.currentSnackbarData?.dismiss()
            val result = snackbars.showSnackbar(Message(R.string.places_deleted, item.name, action = R.string.places_undo))
            if (result == SnackbarResult.ActionPerformed) model.restore(removed)
        }
    }

    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            SearchTitle(stringResource(R.string.places_title), onBack = exit::leave, Modifier.givesWay())
            PlaceSearch(
                onChosen = ::add,
                modifier = Modifier.weight(1f),
                // With several places, the user may have come for them.
                takesFocus = remember(items == null) { items.let { it != null && it.size <= 1 } },
                isChosen = { found -> items.orEmpty().any { it.key != HERE && it.point == found.point && it.name == found.name } },
                model = search,
            ) {
                items?.let { all ->
                    val permission = rememberLocationPermission {
                        model.findPhone()
                        exit.leave()
                    }
                    PlacesList(all, ::open, ::delete, model::move, permission.isGranted, permission.ask)
                }
            }
        }
        SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter)) { data -> (data.visuals as? Message)?.let { MessageBar(it, data::performAction) } }
    }
}

/** It gets its words when it is drawn, so that it follows the language of the app. */
private class Message(@param:StringRes val text: Int, val value: Any, @param:StringRes val action: Int? = null) : SnackbarVisuals {
    override val message = ""

    /** That there is one makes the message stay longer when the user needs more time. */
    override val actionLabel = action?.let { "" }
    override val duration = if (action == null) SnackbarDuration.Short else SnackbarDuration.Long
    override val withDismissAction = false
}

@Composable
private fun MessageBar(message: Message, onAction: () -> Unit) {
    val colors = AppTheme.colors
    val shape = MaterialTheme.shapes.medium
    Snackbar(
        Modifier.padding(12.dp).border(1.dp, colors.divider, shape),
        action = message.action?.let { label ->
            { TextButton(onAction, colors = ButtonDefaults.textButtonColors(contentColor = colors.rain)) { Text(stringResource(label)) } }
        },
        shape = shape, containerColor = colors.navBar, contentColor = colors.textPrimary,
    ) {
        Text(stringResource(message.text, message.value))
    }
}

/** Above a [PlaceSearch], which scrolls on its own. */
@Composable
internal fun SearchTitle(title: String, onBack: () -> Unit, modifier: Modifier) {
    Row(modifier.padding(horizontal = Dimens.pagePadding, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // As on the pages of the settings.
        IconButton(onClick = onBack, Modifier.offset(x = (-13).dp).size(Dimens.touchTarget)) {
            Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), Modifier.size(22.dp))
        }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
    }
}

/** With the keyboard on a phone that lies on its side there is little room left. The search and two results need it more than the title. */
internal fun Modifier.givesWay(): Modifier = clipToBounds().layout { measurable, constraints ->
    val title = measurable.measure(constraints)
    val height = (constraints.maxHeight - NEEDED.roundToPx()).coerceIn(0, title.height)
    layout(title.width, height) { title.place(0, height - title.height) }
}

private val NEEDED = 190.dp

private class LocationPermission(val isGranted: Boolean, val ask: () -> Unit)

/** @param onGranted also when the user had already allowed it before. */
@Composable
private fun rememberLocationPermission(onGranted: () -> Unit): LocationPermission {
    val context = LocalContext.current
    val activity = LocalActivity.current
    fun isAllowed() = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    var isGranted by remember { mutableStateOf(isAllowed()) }
    // The user can also allow it in the settings of the phone. The question itself does not stop the page.
    LifecycleStartEffect(Unit) {
        isGranted = isAllowed()
        onStopOrDispose {}
    }
    val ask = rememberPermissionQuestion(Manifest.permission.ACCESS_COARSE_LOCATION) { if (it) onGranted() }
    return LocationPermission(isGranted, ask)
}
