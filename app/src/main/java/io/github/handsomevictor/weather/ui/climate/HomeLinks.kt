package io.github.handsomevictor.weather.ui.climate

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.repo.ClimatePlaces
import io.github.handsomevictor.weather.data.repo.ClimateRepository
import io.github.handsomevictor.weather.domain.Place
import io.github.handsomevictor.weather.domain.climate.DayClimate
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import io.github.handsomevictor.weather.ui.theme.LocalUnits
import io.github.handsomevictor.weather.ui.weather.Metric
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ClimateLinkViewModel @Inject constructor(private val places: ClimatePlaces, private val climates: ClimateRepository) : ViewModel() {
    /** @param onOpen is called when the climate page has this place, so that it never shows another one first. */
    fun open(place: Place, onOpen: () -> Unit) {
        viewModelScope.launch {
            places.open(place)
            onOpen()
        }
    }

    private val lastYears = HashMap<Any, StateFlow<DayClimate?>>()

    /**
     * The same date one year ago, or null as long as it is not known. When it is not saved, one request brings two
     * weeks. It is made again when the page comes back after a while and nothing is there yet.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun lastYear(place: Place): StateFlow<DayClimate?> = lastYears.getOrPut(Triple(place.point, place.timezone, place.isCurrentLocation)) {
        flow { emit(places.nearby(place)) }.flatMapLatest { near ->
            // What is saved does not wait for the request.
            merge(climates.thisDayLastYear(near), flow { climates.loadThisDayLastYear(near) })
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }
}

/**
 * For the weather page: "9° / 4°", the highest and the lowest temperature of this day last year. A dash stands there
 * until they are known, so that the page does not move when they come.
 */
@Composable
fun lastYearMetric(place: Place, model: ClimateLinkViewModel = hiltViewModel()): Metric {
    val day by model.lastYear(place).collectAsStateWithLifecycle()
    val text = day?.highLow(LocalResources.current, LocalUnits.current.temperature)
    return Metric(R.string.climate_last_year, text ?: stringResource(R.string.weather_no_value))
}

/** For the weather page: opens the climate of [place]. @param onOpen selects the tab. */
@Composable
fun ClimateLink(place: Place, onOpen: () -> Unit, modifier: Modifier = Modifier, model: ClimateLinkViewModel = hiltViewModel()) {
    ClimateLink(onClick = { model.open(place, onOpen) }, modifier)
}

@Composable
internal fun ClimateLink(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(AppTheme.colors.surface)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = Dimens.touchTarget)
            .padding(horizontal = Dimens.cardPadding, vertical = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_tab_climate), null, Modifier.size(20.dp), tint = AppTheme.colors.rain)
        Text(stringResource(R.string.climate_link), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp), tint = AppTheme.colors.textSecondary)
    }
}
