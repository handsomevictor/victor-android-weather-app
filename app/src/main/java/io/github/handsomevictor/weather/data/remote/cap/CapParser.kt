package io.github.handsomevictor.weather.data.remote.cap

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.time.Instant
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Reads a message. The largest ones have 2 MB: eight languages, and in each of them every town of a country. So it is read piece by
 * piece, and only what can matter is kept: the areas that touch [box], and the texts in Chinese, in English and in the first other
 * language, which is the original.
 *
 * @return null when it is only a test or an exercise.
 */
fun parseCapMessage(text: String, box: Box): CapMessage? {
    // A real message never has it, and it is the way to make a parser read other files or fill the memory.
    require("<!DOCTYPE" !in text) { "A message with a document type" }
    val handler = CapHandler(box)
    try {
        SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser().parse(InputSource(StringReader(text)), handler)
    } catch (e: SAXException) {
        throw IllegalArgumentException("Not a readable message", e)
    }
    return handler.message()
}

private class CapHandler(private val box: Box) : DefaultHandler() {
    /** The texts of the elements inside of one element, by their names. */
    private class Fields {
        private val values = mutableMapOf<String, MutableList<String>>()

        /** The parameters of an info, or the codes of an area. */
        val named = mutableListOf<Pair<String, String>>()

        fun add(name: String, value: String) {
            if (value.isNotEmpty()) values.getOrPut(name) { mutableListOf() } += value
        }

        operator fun get(name: String): String? = values[name]?.first()
        fun all(name: String): Set<String> = values[name].orEmpty().toSet()
        fun time(name: String): Instant? = get(name)?.let(::parseCapTime)

        /** An element that is only a name and a value has just ended. */
        fun takeNamed(): Pair<String, String>? {
            val name = values.remove("valueName")?.first()
            val value = values.remove("value")?.first()
            return if (name != null && value != null) name to value else null
        }
    }

    private val text = StringBuilder()
    private val message = Fields()
    private val infos = mutableListOf<CapInfo>()
    private var info: Fields? = null
    private val areas = mutableListOf<CapArea>()
    private var area: Fields? = null
    private val borders = mutableListOf<Ring>()

    /** The first language besides Chinese and English. */
    private var original: String? = null

    override fun startElement(uri: String?, localName: String, qName: String?, attributes: Attributes?) {
        text.clear()
        when (localName) {
            "info" -> {
                info = Fields()
                areas.clear()
            }
            "area" -> {
                area = Fields()
                borders.clear()
            }
        }
    }

    override fun characters(characters: CharArray, start: Int, length: Int) {
        text.append(characters, start, length)
    }

    override fun endElement(uri: String?, localName: String, qName: String?) {
        val value = text.trim().toString()
        text.clear()
        val fields = area ?: info ?: message
        when (localName) {
            // Other languages can have hundreds of areas. It is not worth reading them.
            "polygon" -> if (isWanted(language())) ringOf(value)?.let { borders += it }
            "parameter", "geocode" -> fields.takeNamed()?.let { fields.named += it }
            "eventCode" -> fields.takeNamed()
            "area" -> {
                area?.let(::finishArea)
                area = null
            }
            "info" -> {
                info?.let(::finishInfo)
                info = null
            }
            else -> fields.add(localName, value)
        }
    }

    private fun language(): String = info?.get("language") ?: DEFAULT_LANGUAGE

    private fun isWanted(language: String): Boolean {
        val spoken = language.substringBefore('-').lowercase()
        if (spoken == "en" || spoken == "zh") return true
        if (original == null) original = spoken
        return original == spoken
    }

    private fun finishArea(fields: Fields) {
        val circles = fields.all("circle").mapNotNull(::circleOf)
        if (borders.isEmpty() && circles.isEmpty()) return
        val codes = fields.named.groupBy({ it.first }, { it.second })
        areas += CapArea(
            name = fields["areaDesc"].orEmpty(),
            code = FIXED_CODES.firstNotNullOfOrNull { system -> codes[system]?.singleOrNull()?.let { "$system:$it" } },
            borders = borders.toList(),
            holes = codes["EXCLUDE_POLYGON"].orEmpty().mapNotNull(::ringOf),
            circles = circles,
            aboveMetres = fields["altitude"]?.toDoubleOrNull()?.let(::metres)?.takeIf { it > 0 },
        )
    }

    private fun finishInfo(fields: Fields) {
        if (!isWanted(language())) return
        infos += CapInfo(
            language = language(),
            categories = fields.all("category"),
            event = fields["event"].orEmpty(),
            severity = fields["severity"],
            urgency = fields["urgency"],
            responses = fields.all("responseType"),
            effective = fields.time("effective"),
            onset = fields.time("onset"),
            expires = fields.time("expires"),
            senderName = fields["senderName"],
            headline = fields["headline"],
            description = fields["description"],
            instruction = fields["instruction"],
            web = fields["web"],
            // Canada writes them as in "layer:EC-MSC-SMC:1.1:Event_End_Time".
            parameters = fields.named.map { (name, value) -> name.substringAfterLast(':') to value }
                .filter { (name, _) -> name in CapInfo.PARAMETERS }.toMap(),
            areas = areas.toList(),
        )
    }

    /** Null when it has nothing to do with the box, or cannot be read. */
    private fun ringOf(text: String): Ring? {
        val latitudes = mutableListOf<Double>()
        val longitudes = mutableListOf<Double>()
        for (pair in text.splitToSequence(' ', '\n', '\r', '\t').filter { it.isNotEmpty() }) {
            latitudes += pair.substringBefore(',').toDoubleOrNull() ?: return null
            longitudes += pair.substringAfter(',').toDoubleOrNull() ?: return null
        }
        return if (latitudes.isEmpty()) null else Ring(latitudes, longitudes).clippedTo(box)
    }

    /** Written as "44.2,7.1 30": the middle and the radius. */
    private fun circleOf(text: String): Circle? {
        val numbers = text.split(',', ' ').mapNotNull(String::toDoubleOrNull).filter(Double::isFinite)
        return if (numbers.size == 3 && numbers[0] in -90.0..90.0) Circle(numbers[0], numbers[1], numbers[2]) else null
    }

    /**
     * The standard wants feet, so Germany writes 1000 m as 3280.8399. Switzerland writes 2000 and means metres. Weather services think
     * in round numbers, so the unit is the one in which the number is round.
     */
    private fun metres(height: Double): Int {
        val converted = height * METRES_PER_FOOT
        return if (abs(converted - (converted / 10).roundToInt() * 10) < 0.1) converted.roundToInt() else height.roundToInt()
    }

    fun message(): CapMessage? {
        val status = requireNotNull(message["status"]) { "Not a message" }
        if (status != "Actual") return null
        return CapMessage(
            id = requireNotNull(message["identifier"]) { "A message without an id" },
            sender = requireNotNull(message["sender"]) { "A message without a sender" },
            sent = requireNotNull(message.time("sent")) { "A message without a time" },
            type = message["msgType"].orEmpty(),
            // Every one is written as "sender,id,time".
            references = message["references"].orEmpty().split(Regex("\\s+")).mapNotNull { it.split(',').getOrNull(1) }.toSet(),
            infos = infos.toList(),
        )
    }

    private companion object {
        const val DEFAULT_LANGUAGE = "en-US"
        const val METRES_PER_FOOT = 0.3048

        /** Codes that stay the same for ever. The first ones are used by many countries. */
        val FIXED_CODES = listOf("EMMA_ID", "NUTS3", "NUTS2", "CPEAS Geographic Code", "AEMET-Meteoalerta zona")
    }
}

/** Whole seconds, because more is not saved. Both "-00:00" and "Z" are used for UTC. */
internal fun parseCapTime(text: String): Instant {
    val time = OffsetDateTime.parse(text)
    // Java knows a billion years, but nobody can count their milliseconds.
    require(time.year in 0..9999) { "No time of a message" }
    return time.toInstant().truncatedTo(ChronoUnit.SECONDS)
}
