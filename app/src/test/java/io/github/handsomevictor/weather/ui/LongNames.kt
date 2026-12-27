package io.github.handsomevictor.weather.ui

import java.io.File

/** The names of places that need the most room: the longest ones in the list of the app, and the ones with the longest words. */
object LongNames {
    private val cities = File("src/main/assets/cities.tsv").readLines().map { it.split('\t') }

    /** The first one is a village that Open-Meteo knows. */
    val english: List<String> = listOf("Saint-Remy-en-Bouzemont-Saint-Genest-et-Isson") + longest(cities.map { it[1] })
    val chinese: List<String> = longest(cities.map { it[3] })

    private fun longest(names: List<String>): List<String> {
        val byWord = names.sortedByDescending { name -> name.split(' ', '-', '–', '/', '·').maxOf { it.length } }
        return (names.sortedByDescending { it.length }.take(4) + byWord.take(4)).distinct()
    }
}
