package io.github.handsomevictor.weather.domain.alerts

import io.github.handsomevictor.weather.core.GridPoint
import java.text.Normalizer
import java.util.StringTokenizer

/**
 * The areas for which Météo-France gives out alerts: the 96 departments of metropolitan France, and a coastal zone for each of
 * the 25 that lie at the sea. The code of a coastal zone is that of its department with "10" behind it.
 *
 * @param readFile the text of app/src/main/assets/alert-zones-france.txt. tools/zones/build.py makes that file and explains it. It is
 * read with the first question, because many checks have none.
 */
class FrenchZones(private val readFile: () -> String) {
    /** Apart from the lines, because the name of an alert needs only these. */
    private val names: Map<String, String> by lazy {
        rows().filter { (kind, _) -> kind == "department" }
            .associate { (_, row) -> row.substringBefore(' ').removeSuffix("*") to row.substringAfter(' ') }
    }

    private val lines: Map<String, List<Line>> by lazy {
        rows().filter { (kind, _) -> kind in listOf("border", "coast", "island") }.groupBy({ (kind, _) -> kind }) { (_, row) ->
            Line(row.substringBefore(':').split(','), outlineOf(row.substringAfter(": ")))
        }
    }

    /** Where the departments end. */
    private val borders get() = linesOf("border", "island")
    private val coasts get() = linesOf("coast", "island")

    private fun linesOf(vararg kinds: String) = kinds.flatMap { lines[it].orEmpty() }

    private fun rows() = readFile().lineSequence().map { it.substringBefore(' ') to it.substringAfter(' ') }

    /**
     * The codes of the zones of a place: its department first, and near the sea also the coastal zone of the department. Empty when
     * there are no alerts for it here: in another country, and in the overseas territories.
     *
     * The position should be the exact one: with the rounded one, 149 of the 34,746 French towns would have other zones.
     *
     * @param countryCode null when it is not known. Then only a place inside of France counts, or one just outside of the
     * border, because positions can be rounded to 1 km.
     */
    fun at(latitude: Double, longitude: Double, countryCode: String?): List<String> {
        if (countryCode != null && !countryCode.equals("FR", ignoreCase = true)) return emptyList()
        val around = mutableSetOf<String>()
        for (line in borders) {
            // A department is around the point when a way out of it to the east crosses its border an odd number of times.
            if (line.outline.isCrossedOddly(latitude, longitude)) line.departments.forEach { if (!around.add(it)) around.remove(it) }
        }
        val inside = around.firstOrNull()
        if (inside != null) return zonesIn(inside, latitude, longitude, COASTAL_KM)

        // Small islands are not in the file, and the coast in it is a little simplified. They belong to the nearest department.
        val (kilometres, nearest) = borders.filter { it.departments.size == 1 }
            .map { it.outline.kilometresFrom(latitude, longitude) to it.departments.single() }.minBy { (kilometres, _) -> kilometres }
        val reach = if (countryCode == null) ROUNDING_KM else OFFSHORE_KM
        return if (kilometres <= reach) zonesIn(nearest, latitude, longitude, COASTAL_KM + kilometres) else emptyList()
    }

    fun at(point: GridPoint, countryCode: String?): List<String> = at(point.latitude, point.longitude, countryCode)

    /** Only its own coast. That of a neighbour can be nearer, but its alerts are for the towns there. */
    private fun zonesIn(department: String, latitude: Double, longitude: Double, coastalKm: Double): List<String> {
        val isCoastal = coasts.any { department in it.departments && it.outline.kilometresFrom(latitude, longitude) <= coastalKm }
        return listOfNotNull(department, (department + COASTAL).takeIf { isCoastal })
    }

    /** The name of a department. A coastal zone has the name of its department. */
    fun nameOf(zone: String): String = names[zone.removeSuffix(COASTAL).ifEmpty { zone }] ?: zone

    /** The code of a department by its name, whatever happens to accents, capitals and hyphens. */
    fun codeOf(name: String): String? = names.entries.firstOrNull { it.value.lettersOnly() == name.lettersOnly() }?.key

    /** A part of a border between two departments, or of the edge or the coast of one. */
    private class Line(val departments: List<String>, val outline: Outline)

    /** The numbers in the file are the first point, then the steps to the next ones. */
    private fun outlineOf(text: String): Outline {
        // Without lists: there are 200,000 numbers, and somebody waits for the place that they have added.
        val numbers = StringTokenizer(text)
        val latitudes = DoubleArray(numbers.countTokens() / 2)
        val longitudes = DoubleArray(latitudes.size)
        var latitude = 0
        var longitude = 0
        for (i in latitudes.indices) {
            latitude += numbers.nextToken().toInt()
            longitude += numbers.nextToken().toInt()
            latitudes[i] = latitude / UNITS
            longitudes[i] = longitude / UNITS
        }
        return Outline(latitudes, longitudes)
    }

    companion object {
        /** At the end of the code of a coastal zone. */
        const val COASTAL = "10"

        /**
         * Another one whenever the file changes, because the app saves the zones of its places. Those that were found with the exact
         * position stay, see PlaceZones.
         */
        const val EDITION = 2

        /** The numbers in the file are 1/10000 degrees. */
        private const val UNITS = 10_000.0

        /** Only for places that are known to be in France: small islands and rocks that are not in the file. */
        private const val OFFSHORE_KM = 30.0
        private const val ROUNDING_KM = 2.0

        /** 5 km, and 1 more because the coast is simplified and positions are rounded. */
        private const val COASTAL_KM = 6.0
    }
}

/** "Côte-d'Or", "Cote d Or" and "COTE D'OR" become the same. */
private fun String.lettersOnly(): String = Normalizer.normalize(this, Normalizer.Form.NFD).filter(Char::isLetter).lowercase()
