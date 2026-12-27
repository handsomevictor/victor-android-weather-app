package io.github.handsomevictor.weather.data.remote.vigilance

import io.github.handsomevictor.weather.domain.alerts.OfficialText
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

/** What the forecasters write about the departments with an orange or a red alert. */
class BulletinTexts internal constructor(
    /** An old one stays available for days. It must not be shown with a newer map. */
    val madeFor: Instant,
    private val topics: Map<String, List<Topic>>,
) {
    /** What is about this phenomenon first, then the general situation. Floods never have more than that. */
    fun about(zone: String, phenomenon: String): OfficialText? {
        // The coast has no texts of its own: "2910" is the coast of "29".
        val all = topics[zone.take(DEPARTMENT)].orEmpty()
        val own = all.filter { it.phenomenon == phenomenon }
        val parts = (own + all.filter { it.phenomenon == null }).flatMap { it.parts }.distinct()
        if (parts.isEmpty()) return null
        return OfficialText(
            language = "fr-FR",
            headline = own.flatMap { it.parts }.headline(),
            description = parts.joinToString("\n\n") { "${it.title}\n${it.text}" },
        )
    }

    /** @property phenomenon null when it is about the weather in general. */
    internal class Topic(val phenomenon: String?, val parts: List<Part>)

    internal data class Part(val title: String, val text: String)

    private companion object {
        const val DEPARTMENT = 2
    }
}

/** One sentence that says what is going on. Some only point to another text, as in "Cf. paramètre pluie-inondation". */
private fun List<BulletinTexts.Part>.headline(): String? = listOf("Qualification", "Évolution")
    .firstNotNullOfOrNull { title -> firstOrNull { it.title.startsWith(title) && !it.text.startsWith("Cf") } }
    ?.text?.split(SENTENCE_END, limit = 2)?.first()

private val SENTENCE_END = Regex("(?<=[.!?])\\s+(?=\\p{Lu})|\\n")

/** Reads the file with the texts, which is often missing: without a serious alert there is none. */
fun parseBulletinTexts(json: Json, text: String): BulletinTexts {
    val answer = json.decodeFromString<TextAnswer>(text)
    val topics = answer.product.zones.groupBy({ it.id }, { it.blocks.flatMap(TextBlock::toTopics) }).mapValues { it.value.flatten() }
    return BulletinTexts(parseTime(answer.meta?.productTime ?: answer.product.updateTime), topics)
}

private fun TextBlock.toTopics() = items.map { item ->
    BulletinTexts.Topic(item.phenomenon?.content, item.terms.flatMap { it.parts }.mapNotNull { it.toPart(this) })
}

private fun TextPart.toPart(block: TextBlock): BulletinTexts.Part? {
    val text = lines.joinToString("\n") { it.trim() }.trim().ifEmpty { return null }
    val title = listOf(underlined, bold).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    return BulletinTexts.Part(title.ifEmpty { block.name }, text)
}

@Serializable
private class TextAnswer(val product: TextProduct, val meta: FileInfo? = null)

@Serializable
private class TextProduct(@SerialName("update_time") val updateTime: String, @SerialName("text_bloc_items") val zones: List<TextZone>)

@Serializable
private class TextZone(@SerialName("domain_id") val id: String, @SerialName("bloc_items") val blocks: List<TextBlock> = emptyList())

@Serializable
private class TextBlock(@SerialName("type_name") val name: String, @SerialName("text_items") val items: List<TextItem> = emptyList())

@Serializable
private class TextItem(
    @SerialName("hazard_code") val phenomenon: JsonPrimitive? = null,
    @SerialName("term_items") val terms: List<TextTerm> = emptyList(),
)

@Serializable
private class TextTerm(@SerialName("subdivision_text") val parts: List<TextPart> = emptyList())

@Serializable
private class TextPart(
    @SerialName("underline_text") val underlined: String = "",
    @SerialName("bold_text") val bold: String = "",
    @SerialName("text") val lines: List<String> = emptyList(),
)
