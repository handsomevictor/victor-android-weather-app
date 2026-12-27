package io.github.handsomevictor.weather.domain.update

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ReleaseNotesTest {
    private fun entry(text: String) = NoteLine(text, isEntry = true)
    private fun paragraph(text: String) = NoteLine(text, isEntry = false)

    private val both = """
        ### 中文

        - 新增三个 widget。
        - 图表可以滚动到 48 小时。

        ### English

        - Three widgets.
        - The chart scrolls to 48 hours,
          and it stays smooth.
    """.trimIndent()

    @Test
    fun `every language gets its own part`() {
        assertEquals(listOf(entry("新增三个 widget。"), entry("图表可以滚动到 48 小时。")), releaseNotes(both, "中文"))
        assertEquals(
            listOf(entry("Three widgets."), entry("The chart scrolls to 48 hours, and it stays smooth.")),
            releaseNotes(both, "English"),
        )
    }

    @Test
    fun `the lines of a page can end in any way`() {
        assertEquals(releaseNotes(both, "English"), releaseNotes(both.replace("\n", "\r\n"), "English"))
    }

    @Test
    fun `notes without a part for the language are shown completely`() {
        val notes = "First **beta**.\nIt works.\n\n## Changes\n* See [the map](https://example.org/map) and `Settings`\n\nThank you"
        assertEquals(
            listOf(paragraph("First beta. It works."), paragraph("Changes"), entry("See the map and Settings"), paragraph("Thank you")),
            releaseNotes(notes, "English"),
        )
        assertEquals(emptyList<NoteLine>(), releaseNotes("", "English"))
        assertEquals(emptyList<NoteLine>(), releaseNotes("\n\n", "English"))
    }

    @Test
    fun `lines are joined like the language writes them`() {
        assertEquals(listOf(entry("更新之前检查签名，然后安装。")), releaseNotes("- 更新之前检查签名，\n  然后安装。", "中文"))
        assertEquals(listOf(entry("图表可以滚动到 48 小时。")), releaseNotes("- 图表可以滚动到\n  48 小时。", "中文"))
    }

    @Test
    fun `an empty part stays empty`() = assertEquals(emptyList<NoteLine>(), releaseNotes("### English\n\n### 中文\n- 一", "English"))
}
