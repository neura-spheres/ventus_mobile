package com.ardia.android.reading

import com.ardia.research.ResearchAnswer

/** One part of a results page, read from the Markdown that models write. */
sealed interface AnswerPart {
    data class Paragraph(val text: String) : AnswerPart
    data class Item(val marker: String, val text: String) : AnswerPart
    data class Table(val rows: List<List<String>>) : AnswerPart
}

data class AnswerSection(val heading: String, val parts: List<AnswerPart>)

/** What a model wrote, taken apart: the page's title, the answer itself and searches to go on with. */
class ResultsLayout private constructor(val title: String?, val answer: String, val related: List<String>) {
    companion object {
        private const val MOST_RELATED = 4
        private val heading = Regex("^#{2,6}\\s+(.*?)\\s*#*$")
        private val item = Regex("^([-*+•–]|\\d{1,3}[.)])\\s+(?:•\\s*)?(.*)$")
        private val dashes = Regex("^\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?$")
        private val lone = Regex("^[#?*\\-|\\s]*$")
        private val link = Regex("\\[([^\\]\\n]+)]\\([^)\\s]*\\)")

        /** [written] may still be growing, so a last line that has only begun is held back. */
        fun of(written: String): ResultsLayout {
            var title: String? = null
            val related = mutableListOf<String>()
            val answer = mutableListOf<String>()
            for (raw in written.lines()) {
                val line = raw.trim()
                when {
                    line.startsWith("# ") && title == null && answer.all(String::isBlank) -> title = plain(line.removePrefix("# ")).ifEmpty { null }
                    line.startsWith("? ") -> plain(line.removePrefix("? ")).takeIf { it.isNotEmpty() && it !in related }?.let(related::add)
                    else -> answer += raw
                }
            }
            while (answer.isNotEmpty() && lone.matches(answer.last())) answer.removeAt(answer.lastIndex)
            return ResultsLayout(title, answer.joinToString("\n").trim(), related.take(MOST_RELATED))
        }

        private fun plain(text: String) = ResearchAnswer.withoutCitations(text).replace("**", "").trim().trim('"', '“', '”')

        /** The answer's first section is what comes before any heading, and has none itself. Links are dropped, because only the sources may lead somewhere. */
        fun sections(answer: String): List<AnswerSection> {
            val sections = mutableListOf<AnswerSection>()
            var name = ""
            var parts = mutableListOf<AnswerPart>()
            val lines = answer.replace(link, "$1").lines().map(String::trim)
            var at = 0
            fun close() {
                if (parts.isNotEmpty()) sections += AnswerSection(name, parts)
                parts = mutableListOf()
            }
            while (at < lines.size) {
                val line = lines[at++]
                val title = heading.matchEntire(line)
                val entry = item.matchEntire(line)
                when {
                    line.isEmpty() || lone.matches(line) -> Unit
                    title != null -> {
                        close()
                        name = plain(title.groupValues[1])
                    }
                    '|' in line && at < lines.size && '|' in lines[at] && dashes.matches(lines[at]) -> {
                        val rows = mutableListOf(cells(line))
                        at++
                        while (at < lines.size && '|' in lines[at]) rows += cells(lines[at++])
                        parts += AnswerPart.Table(rows.map { row -> List(rows[0].size) { row.getOrElse(it) { "" } } })
                    }
                    entry != null -> parts += AnswerPart.Item(entry.groupValues[1].takeIf { it[0].isDigit() }?.dropLast(1).orEmpty(), entry.groupValues[2])
                    else -> parts += AnswerPart.Paragraph(line.removePrefix("> "))
                }
            }
            close()
            return sections
        }

        private fun cells(line: String): List<String> = line.removePrefix("|").removeSuffix("|").split('|').map(String::trim)

        /** The answer without its tables, which make no sense when read out loud. */
        fun spoken(answer: String): String = answer.lines().filterNot { it.trim().startsWith("|") }.joinToString("\n")
    }
}
