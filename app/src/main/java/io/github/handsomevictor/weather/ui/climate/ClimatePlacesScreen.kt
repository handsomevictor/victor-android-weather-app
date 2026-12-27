package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.core.GridPoint
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.ui.components.PlaceText
import io.github.handsomevictor.weather.ui.components.SettingsCard
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.places.LeavingPage
import io.github.handsomevictor.weather.ui.places.PlaceSearch
import io.github.handsomevictor.weather.ui.places.PlaceSearchModel
import io.github.handsomevictor.weather.ui.places.SearchTitle
import io.github.handsomevictor.weather.ui.places.givesWay
import io.github.handsomevictor.weather.ui.places.regionAndCountry
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** The places that need no search. @param onPage the ones on the climate page. */
data class KnownPlaces(val saved: List<Place>, val seen: List<Place>, val onPage: Set<GridPoint>)

@HiltViewModel
class ClimatePlacesViewModel @Inject constructor(private val chosen: ClimatePlaces, private val climates: ClimateRepository) : ViewModel() {
    val known: StateFlow<KnownPlaces?> = combine(chosen.saved, chosen.lookedAt, chosen.shown) { saved, seen, shown ->
        KnownPlaces(saved, seen.filter { place -> saved.none { it.point == place.point } }, shown.map { it.place.point }.toSet())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The language can change while this page is on the screen, and the pages below it do not notice that. */
    fun onLanguage(locale: Locale) {
        viewModelScope.launch { chosen.translateNames(locale) }
    }

    /** @param replaces the place whose column it takes. Null to add a column. */
    fun choose(place: Place, replaces: GridPoint?, onDone: () -> Unit) {
        viewModelScope.launch { put(place, replaces, onDone) }
    }

    fun choose(found: FoundPlace, replaces: GridPoint?, onDone: () -> Unit) {
        viewModelScope.launch { put(chosen.remember(found), replaces, onDone) }
    }

    private suspend fun put(place: Place, replaces: GridPoint?, onDone: () -> Unit) {
        // Who chooses a place wants to see it, also after cancelling its download. The climate page loads it: when this page
        // did that too, a request that fails at once was sent twice.
        climates.forgetStop(place.point)
        if (replaces == null) chosen.add(place) else chosen.replace(replaces, place)
        onDone()
    }
}

/** Chooses a place for the climate page. This does not add it to the places of the weather page. */
@Composable
fun ClimatePlacesScreen(
    replaces: GridPoint?,
    onBack: () -> Unit,
    model: ClimatePlacesViewModel = hiltViewModel(),
    search: PlaceSearchModel = hiltViewModel(),
) = LeavingPage(onBack) { exit ->
    val known by model.known.collectAsStateWithLifecycle()
    val language = stringResource(R.string.widget_language)
    LaunchedEffect(language) { model.onLanguage(Locale.forLanguageTag(language)) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        SearchTitle(stringResource(R.string.climate_choose_place), exit::leave, Modifier.givesWay())
        PlaceSearch(
            onChosen = { if (it.point in known?.onPage.orEmpty()) exit.leave() else model.choose(it, replaces, exit::leave) },
            modifier = Modifier.weight(1f),
            // Without any place there is nothing else to do here.
            takesFocus = remember(known == null) { known?.run { saved.isEmpty() && seen.isEmpty() } ?: false },
            isChosen = { it.point in known?.onPage.orEmpty() },
            model = search,
        ) {
            known?.let { KnownPlacesList(it) { place -> model.choose(place, replaces, exit::leave) } }
        }
    }
}

@Composable
private fun KnownPlacesList(places: KnownPlaces, onChoose: (Place) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState(), flingBehavior = rememberSmoothFling())
            .padding(start = Dimens.pagePadding, end = Dimens.pagePadding, top = 12.dp, bottom = Dimens.pagePadding),
        verticalArrangement = Arrangement.spacedBy(Dimens.cardGap),
    ) {
        if (places.saved.isNotEmpty()) PlaceList(stringResource(R.string.climate_saved_places), places.saved, places.onPage, onChoose)
        if (places.seen.isNotEmpty()) PlaceList(stringResource(R.string.climate_seen_places), places.seen, places.onPage, onChoose)
    }
}

/** @param onPage these cannot be chosen again. */
@Composable
internal fun PlaceList(title: String, places: List<Place>, onPage: Set<GridPoint>, onChoose: (Place) -> Unit) {
    SettingsCard(title) {
        for (place in places) {
            val isOnPage = place.point in onPage
            Column(
                Modifier.fillMaxWidth().then(if (isOnPage) Modifier else Modifier.clickable(role = Role.Button) { onChoose(place) })
                    .heightIn(min = Dimens.touchTarget).padding(horizontal = Dimens.cardPadding, vertical = 8.dp)
                    .semantics(mergeDescendants = true) {},
                Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
            ) {
                PlaceText(place.name.ifEmpty { stringResource(R.string.place_current) }, MaterialTheme.typography.bodyMedium)
                val more = if (isOnPage) stringResource(R.string.climate_place_on_page) else regionAndCountry(place.region, place.country)
                more?.let { WholeWords(it, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
