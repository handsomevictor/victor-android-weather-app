package io.github.handsomevictor.weather.data.remote.cap

/**
 * Writes messages as the alert server sends them, for cases that are hard to find on a quiet day. The structure and the names are
 * those of real messages from the USA, Canada, China, Italy, Spain, Norway and Germany. The texts are made up.
 */
internal fun messageText(
    vararg infos: String,
    id: String = "m1",
    sender: String = "weather-service",
    sent: String = "2026-12-23T12:00:00-00:00",
    status: String = "Actual",
    type: String = "Alert",
    references: String = "",
) = listOf(
    "<?xml version='1.0' encoding='utf-8'?>",
    "<alert xmlns=\"urn:oasis:names:tc:emergency:cap:1.2\">",
    "<identifier>$id</identifier><sender>$sender</sender><sent>$sent</sent><status>$status</status><msgType>$type</msgType>",
    "<scope>Public</scope><code>profile</code><references>$references</references>",
    *infos,
    "</alert>",
).joinToString("\n")

/** @param more further elements at the end, before the areas. */
internal fun infoText(
    event: String = "Wind Advisory",
    language: String = "en-US",
    category: String = "Met",
    severity: String = "Moderate",
    onset: String? = "2026-12-23T18:00:00-00:00",
    expires: String? = "2026-12-24T06:00:00-00:00",
    parameters: Map<String, String> = emptyMap(),
    more: String = "",
    areas: List<String> = listOf(areaText()),
) = buildString {
    fun element(name: String, value: String?) {
        if (value != null) append("<$name>$value</$name>\n")
    }
    append("<info>")
    element("language", language)
    element("category", category)
    element("event", event)
    element("urgency", "Expected".takeIf { "<urgency>" !in more })
    element("severity", severity)
    append("<eventCode><valueName>SAME</valueName><value>code of the event</value></eventCode>")
    element("effective", "2026-12-23T12:00:00-00:00")
    element("onset", onset)
    element("expires", expires)
    append(more)
    parameters.forEach { (name, value) -> append("<parameter><valueName>$name</valueName><value>$value</value></parameter>\n") }
    areas.forEach(::append)
    append("</info>")
}

/** One degree of latitude and longitude around Niagara Falls. */
internal const val AROUND_NIAGARA = "42.6,-79.6 43.6,-79.6 43.6,-78.6 42.6,-78.6 42.6,-79.6"

internal fun areaText(
    name: String = "Niagara",
    outline: String? = AROUND_NIAGARA,
    codes: List<Pair<String, String>> = emptyList(),
    more: String = "",
) = buildString {
    append("<area><areaDesc>$name</areaDesc>")
    if (outline != null) append("<polygon>$outline</polygon>")
    append(more)
    codes.forEach { (system, code) -> append("<geocode><valueName>$system</valueName><value>$code</value></geocode>") }
    append("</area>")
}
