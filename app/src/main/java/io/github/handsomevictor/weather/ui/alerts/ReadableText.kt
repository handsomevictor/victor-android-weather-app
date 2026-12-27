package io.github.handsomevictor.weather.ui.alerts

/**
 * An official text without the spacing of its source: tabs, indented lines and several empty lines, as in Australia, and the line
 * breaks of a teletype, as in the USA. Every word stays, and so does every line of a list. Only for the page: alerts are compared
 * as they were written, so that nobody hears of one again because of a space.
 */
internal fun String.asReadable(): String {
    val written = trim().lines()
    val lines = written.map { it.trim().replace(WIDE_SPACE, " ") }
    val breaks = lines.zipWithNext(::breakBetween).toMutableList()
    for ((index, line) in written.withIndex()) if (GAP_IN_TABLE in line.trim()) {
        if (index > 0) breaks[index - 1] = LineBreak.Real
        if (index < breaks.size) breaks[index] = LineBreak.Real
    }
    val isTeletype = lines.all { it.length <= TELETYPE_LINE.last } && LineBreak.InSentence in breaks
    return buildString {
        for ((index, line) in lines.withIndex()) {
            // Of several empty lines only the first one.
            if (line.isEmpty() && index > 0 && lines[index - 1].isEmpty()) continue
            append(line)
            val isJoined = breaks.getOrNull(index).let { it == LineBreak.InSentence || it == LineBreak.Unclear && isTeletype }
            if (index < lines.lastIndex) append(if (isJoined) ' ' else '\n')
        }
    }
}

private enum class LineBreak {
    /** The next line is something new, or nobody can be sure that it is not. */
    Real,

    /** There was no room for the next word, and the sentence goes on with a small letter. */
    InSentence,

    /** There was no room, but the next line begins with a name or a number. Only a teletype breaks a sentence there. */
    Unclear,
}

private fun breakBetween(line: String, next: String): LineBreak {
    val hadNoRoom = line.length in TELETYPE_LINE && line.length + 1 + next.substringBefore(' ').length > ROOM
    return when {
        next.isEmpty() || !hadNoRoom || line.trimEnd { it in CLOSING }.lastOrNull() in ENDS || ITEM.matchesAt(next, 0) -> LineBreak.Real
        next.first().isLowerCase() -> LineBreak.InSentence
        next.first().isUpperCase() || next.first().isDigit() || next.first() in "([\"'$" -> LineBreak.Unclear
        else -> LineBreak.Real
    }
}

/** A teletype has room for about 65 letters. Shorter lines have ended early, and longer ones do not come from it. */
private val TELETYPE_LINE = 45..80
private const val ROOM = 60

/** After these, the next line can be a heading, or another thing of a list. */
private val ENDS = ".!?:;…".toSet()
private const val CLOSING = ")]\"'"

/** "2. ", "a) " or "(3) ". Other signs in front of an item are no letters, so nothing is joined there anyway. */
private val ITEM = Regex("\\(?(\\d{1,2}|\\p{L})[.)](\\s|$)")

/** One special space alone stays: it keeps a number and its unit on the same line. */
private val WIDE_SPACE = Regex("[ \\t\\u00A0\\u3000]{2,}|\\t")
private val GAP_IN_TABLE = Regex("\\t| {3,}")
