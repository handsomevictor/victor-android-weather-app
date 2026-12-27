package io.github.handsomevictor.weather.ui.settings

import androidx.annotation.StringRes
import io.github.handsomevictor.weather.R

/** Where data comes from. [words] is the text that the licence prescribes. The file NOTICE names the same sources. */
class DataSource(
    @param:StringRes val title: Int,
    @param:StringRes val text: Int,
    val links: List<Link>,
    @param:StringRes val words: Int? = null,
)

class Link(@param:StringRes val title: Int, val url: String)

private val CC_BY = Link(R.string.licence_cc_by, "https://creativecommons.org/licenses/by/4.0/")
private val LICENCE_OUVERTE = Link(R.string.licence_ouverte, "https://www.data.gouv.fr/pages/legal/licences/etalab-2-0")

val DATA_SOURCES = listOf(
    DataSource(
        R.string.source_weather, R.string.source_weather_text,
        listOf(
            Link(R.string.source_open_meteo, "https://open-meteo.com/"),
            CC_BY,
            Link(R.string.source_models, "https://open-meteo.com/en/licence"),
        ),
    ),
    DataSource(
        R.string.source_past, R.string.source_past_text, listOf(Link(R.string.source_copernicus, "https://climate.copernicus.eu/")),
        words = R.string.source_copernicus_words,
    ),
    DataSource(
        R.string.source_meteo_france, R.string.source_meteo_france_text,
        listOf(
            Link(R.string.source_meteo_france, "https://meteofrance.com/"),
            LICENCE_OUVERTE,
        ),
    ),
    DataSource(
        R.string.source_ign, R.string.source_ign_text,
        listOf(Link(R.string.source_ign, "https://cartes.gouv.fr/rechercher-une-donnee/dataset/IGNF_ADMIN-EXPRESS"), LICENCE_OUVERTE),
    ),
    DataSource(R.string.source_alerts, R.string.source_alerts_text, listOf(Link(R.string.source_kde, "https://alerts.kde.org/"))),
    DataSource(
        R.string.source_ecmwf, R.string.source_ecmwf_text, listOf(Link(R.string.source_ecmwf, "https://www.ecmwf.int/"), CC_BY),
        words = R.string.source_ecmwf_words,
    ),
    DataSource(
        R.string.source_maps, R.string.source_maps_text, listOf(Link(R.string.source_natural_earth, "https://www.naturalearthdata.com/")),
    ),
    DataSource(
        R.string.source_names, R.string.source_names_text, listOf(Link(R.string.source_geonames, "https://www.geonames.org/"), CC_BY),
    ),
)
