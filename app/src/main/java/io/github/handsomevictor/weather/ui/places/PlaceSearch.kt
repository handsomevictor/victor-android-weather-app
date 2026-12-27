package io.github.handsomevictor.weather.ui.places

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.handsomevictor.weather.R
import io.github.handsomevictor.weather.data.remote.openmeteo.FoundPlace
import io.github.handsomevictor.weather.data.repo.FailureReason
import io.github.handsomevictor.weather.data.repo.PlaceRepository
import io.github.handsomevictor.weather.data.repo.RefreshResult
import io.github.handsomevictor.weather.data.repo.refreshing
import io.github.handsomevictor.weather.ui.components.PlaceText
import io.github.handsomevictor.weather.ui.components.Shimmer
import io.github.handsomevictor.weather.ui.components.SkeletonBlock
import io.github.handsomevictor.weather.ui.components.WholeWords
import io.github.handsomevictor.weather.ui.components.rememberSmoothFling
import io.github.handsomevictor.weather.ui.theme.AppTheme
import io.github.handsomevictor.weather.ui.theme.Dimens
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/** What was found for a text. */
@Immutable
data class SearchState(
    val text: String = "",
    val found: List<FoundPlace> = emptyList(),
    /** The answer of the place search is still missing. */
    val isSearching: Boolean = false,
    /** Below the places: that there is none, or why there could be more. */
    @param:StringRes val message: Int? = null,
)

@HiltViewModel
class PlaceSearchModel @Inject constructor(private val places: PlaceRepository) : ViewModel() {
    private data class Question(val text: String, val locale: Locale)

    private val question = MutableStateFlow(Question("", Locale.ENGLISH))
    private var shownLocale: Locale? = null

    val state: StateFlow<SearchState> = question.transformLatest { (text, locale) ->
        if (text.isEmpty()) return@transformLatest emit(SearchState())
        val before = if (locale == shownLocale) current().found else emptyList()
        shownLocale = locale
        val known = places.known(text, locale, before)
        val isTooShort = text.length < 2
        emit(SearchState(text, known, isSearching = !isTooShort))
        delay(TYPING_MILLIS)
        when {
            !isTooShort -> emit(answer(text, locale, known))
            // Not at once: for everybody who types on, it would only flash.
            known.isEmpty() -> emit(SearchState(text, message = R.string.search_too_short))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchState())

    init {
        viewModelScope.launch { places.prepareSearch() }
    }

    /** @param locale of the names in the answer. */
    fun search(text: String, locale: Locale) {
        question.value = Question(text.trim(), locale)
    }

    private fun current(): SearchState = state.value

    private suspend fun answer(text: String, locale: Locale, known: List<FoundPlace>): SearchState {
        var found = known
        val result = refreshing {
            found = places.search(text, locale)
            RefreshResult.Updated
        }
        return SearchState(
            text, found,
            message = when {
                (result as? RefreshResult.Failed)?.reason == FailureReason.NoConnection -> R.string.search_offline
                result is RefreshResult.Failed -> R.string.search_failed
                found.isEmpty() -> R.string.search_nothing
                else -> null
            },
        )
    }

    private companion object {
        /** So long the user has to stop before a request is sent, or a sentence is shown. */
        const val TYPING_MILLIS = 350L
    }
}

/**
 * A field for the name of a place, and below it the places that were found. For every page where the user chooses a place.
 *
 * @param onChosen the user has tapped on a place. The page closes the search or goes on with it.
 * @param takesFocus opens the keyboard at once.
 * @param isChosen these places get a check mark.
 * @param idle is shown below the field as long as it is empty.
 */
@Composable
fun PlaceSearch(
    onChosen: (FoundPlace) -> Unit,
    modifier: Modifier = Modifier,
    takesFocus: Boolean = false,
    isChosen: (FoundPlace) -> Boolean = { false },
    model: PlaceSearchModel = hiltViewModel(),
    idle: @Composable () -> Unit = {},
) {
    val text = rememberTextFieldState()
    val language = stringResource(R.string.widget_language)
    LaunchedEffect(text, language) { snapshotFlow { text.text.toString() }.collect { model.search(it, Locale.forLanguageTag(language)) } }
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler(enabled = text.text.isNotEmpty()) { text.clearText() }
    Column(modifier) {
        SearchField(text, takesFocus, Modifier.padding(horizontal = Dimens.pagePadding))
        // The text of the field, because the list of places must not wait for the search.
        if (text.text.isBlank()) idle() else SearchResults(state, onChosen, isChosen)
    }
}

@Composable
private fun SearchField(text: TextFieldState, takesFocus: Boolean, modifier: Modifier) {
    val colors = AppTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var hadFocus by rememberSaveable { mutableStateOf(false) }
    // Only once: not again when the user comes back to the page.
    LaunchedEffect(takesFocus) {
        if (takesFocus && !hadFocus) {
            hadFocus = true
            focus.requestFocus()
        }
    }
    TextField(
        text, modifier.fillMaxWidth().focusRequester(focus),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(stringResource(R.string.search_hint), style = MaterialTheme.typography.bodyLarge) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null, Modifier.size(20.dp)) },
        trailingIcon = if (text.text.isEmpty()) {
            null
        } else {
            {
                IconButton(onClick = { text.clearText() }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.search_clear), Modifier.size(20.dp))
                }
            }
        },
        // Names of places are not in the dictionary of the keyboard.
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Search),
        onKeyboardAction = { keyboard?.hide() },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = MaterialTheme.shapes.extraLarge,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surface, unfocusedContainerColor = colors.surface,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedLeadingIconColor = colors.textSecondary, unfocusedLeadingIconColor = colors.textSecondary,
            focusedTrailingIconColor = colors.textSecondary, unfocusedTrailingIconColor = colors.textSecondary,
            focusedPlaceholderColor = colors.textSecondary, unfocusedPlaceholderColor = colors.textSecondary,
        ),
    )
}

@Composable
internal fun SearchResults(state: SearchState, onChosen: (FoundPlace) -> Unit, isChosen: (FoundPlace) -> Boolean, modifier: Modifier = Modifier) {
    // Every text starts at the top of its list.
    val list = remember(state.text) { LazyListState() }
    LazyColumn(modifier.fillMaxSize(), list, contentPadding = PaddingValues(vertical = 8.dp), flingBehavior = rememberSmoothFling()) {
        items(state.found, key = { it.key }, contentType = { "place" }) { FoundRow(it, isChosen(it)) { onChosen(it) } }
        if (state.isSearching && state.found.isEmpty()) item(key = "loading") { FoundSkeleton() }
        state.message?.let { message ->
            item(key = "message") {
                Text(
                    stringResource(message),
                    Modifier.padding(horizontal = Dimens.pagePadding, vertical = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun FoundRow(place: FoundPlace, isChosen: Boolean, onClick: () -> Unit) {
    val saved = stringResource(R.string.search_chosen)
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).semantics { if (isChosen) stateDescription = saved }
            .heightIn(min = 60.dp).padding(horizontal = Dimens.pagePadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            PlaceText(place.name, MaterialTheme.typography.titleSmall)
            regionAndCountry(place.region, place.country)?.let {
                WholeWords(it, color = AppTheme.colors.textSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (isChosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(20.dp), tint = AppTheme.colors.rain)
    }
}

/** As high as the rows that will stand here. */
@Composable
private fun FoundSkeleton() {
    Shimmer(enabled = true) {
        Column {
            for (width in listOf(140.dp, 96.dp, 120.dp)) {
                Column(
                    Modifier.heightIn(min = 60.dp).padding(horizontal = Dimens.pagePadding, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                ) {
                    SkeletonBlock(width, 16.dp)
                    SkeletonBlock(width * 0.7f, 12.dp)
                }
            }
        }
    }
}

/** "Kentucky, United States", and the other way round in Chinese. */
@Composable
internal fun regionAndCountry(region: String?, country: String?): String? =
    if (region != null && country != null) stringResource(R.string.places_region_and_country, region, country) else region ?: country
