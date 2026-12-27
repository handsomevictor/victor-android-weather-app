package io.github.handsomevictor.weather.domain.update

import kotlinx.serialization.Serializable

/** A version such as 0.10.2. Its parts are compared as numbers: 0.9.0 is older than 0.10.0. */
@Serializable
data class AppVersion(val major: Int, val minor: Int, val patch: Int) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int = compareValuesBy(this, other, AppVersion::major, AppVersion::minor, AppVersion::patch)

    override fun toString() = "$major.$minor.$patch"

    companion object {
        // No leading zeros: otherwise two different texts would be the same version. Nine digits always fit into an Int.
        private const val NUMBER = "(0|[1-9][0-9]{0,8})"
        private val FORMAT = Regex("""$NUMBER\.$NUMBER\.$NUMBER""")

        /** Null when the text is no version, for example "0.2" or "0.2.0-test". */
        fun of(text: String): AppVersion? =
            FORMAT.matchEntire(text)?.destructured?.let { (major, minor, patch) -> AppVersion(major.toInt(), minor.toInt(), patch.toInt()) }

        /** The tag of a release is its version after a "v". */
        fun ofTag(tag: String): AppVersion? = if (tag.startsWith("v")) of(tag.substring(1)) else null
    }
}
