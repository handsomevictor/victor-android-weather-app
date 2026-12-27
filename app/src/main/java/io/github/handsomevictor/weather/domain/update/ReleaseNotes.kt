package io.github.handsomevictor.weather.domain.update

/** One paragraph of the release notes, or one entry of a list. */
data class NoteLine(val text: String, val isEntry: Boolean)

/**
 * The release notes in one language, as plain text. Every release describes its changes in Chinese and in English, each
 * under a heading with the name of the language (see CHANGELOG.md). Without such a heading everything is returned.
 *
 * @param heading the name of the language as it is written in the notes.
 */
fun releaseNotes(markdown: String, heading: String): List<NoteLine> {
    val lines = markdown.lines().map { it.trim() }
    val start = lines.indexOfFirst { it.headingText() == heading }
    val part = if (start < 0) lines else lines.drop(start + 1).takeWhile { it.headingText() == null }
    val notes = mutableListOf<NoteLine>()
    var continues = false
    for (line in part) {
        val title = line.headingText()
        val entry = ENTRY.matchEntire(line)?.groupValues?.get(1)
        val text = (title ?: entry ?: line).withoutMarkup()
        when {
            text.isEmpty() -> Unit
            // A long paragraph or entry goes on in the next line of the file.
            continues && title == null && entry == null -> notes[notes.lastIndex] = notes.last().let { it.copy(text = join(it.text, text)) }
            else -> notes += NoteLine(text, isEntry = entry != null)
        }
        continues = text.isNotEmpty() && title == null
    }
    return notes
}

private fun String.headingText(): String? = HEADING.matchEntire(this)?.groupValues?.get(1)

private fun String.withoutMarkup() = replace(LINK, "$1").replace("**", "").replace("`", "").trim()

/** Chinese has no spaces between its characters. */
private fun join(text: String, next: String) = if (text.last() >= CHINESE && next.first() >= CHINESE) text + next else "$text $next"

private const val CHINESE = '\u2e80'
private val HEADING = Regex("#{1,6}\\s+(.*?)\\s*#*")
private val ENTRY = Regex("[-*•]\\s+(.*)")
private val LINK = Regex("\\[([^\\[\\]]+)]\\([^()\\s]*\\)")
