package com.ardia.android.reading

import com.ardia.android.reading.AnswerPart.Item
import com.ardia.android.reading.AnswerPart.Paragraph
import com.ardia.android.reading.AnswerPart.Table
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResultsLayoutTest {
    @Test
    fun takesAnAnswerApart() {
        val layout = ResultsLayout.of("# **Cold Brew**\nSteep it [1].\n\n## Steps\n1. Grind [2]\n2) Wait\n- • Strain\n\n? how long does it keep\n? how long does it keep\n? best beans")
        assertEquals("Cold Brew", layout.title)
        assertEquals(listOf("how long does it keep", "best beans"), layout.related)
        assertEquals(
            listOf(
                AnswerSection("", listOf(Paragraph("Steep it [1]."))),
                AnswerSection("Steps", listOf(Item("1", "Grind [2]"), Item("2", "Wait"), Item("", "Strain"))),
            ),
            ResultsLayout.sections(layout.answer),
        )
    }

    @Test
    fun holdsBackALineThatHasOnlyBegun() {
        for (begun in listOf("#", "?", "-", "|", "**")) assertEquals(begun, "Done [1].", ResultsLayout.of("Done [1].\n$begun").answer)
        assertNull(ResultsLayout.of("No title here").title)
    }

    @Test
    fun readsTablesAndLeavesThemOutOfSpeech() {
        val answer = "| A | B |\n|---|:-:|\n| 1 | 2 | 3 |\n| 4 |\nAfter"
        assertEquals(
            listOf(AnswerSection("", listOf(Table(listOf(listOf("A", "B"), listOf("1", "2"), listOf("4", ""))), Paragraph("After")))),
            ResultsLayout.sections(answer),
        )
        assertEquals("After", ResultsLayout.spoken(answer))
    }

    @Test
    fun aModelCannotPlaceALink() {
        assertEquals(listOf(AnswerSection("", listOf(Paragraph("See this page [1].")))), ResultsLayout.sections("See [this page](https://evil.example) [1]."))
    }

    @Test
    fun namesCarryNoCitations() {
        val page = ResultsLayout.of("# Bread [1]\nIt rises.\n## Why [2]\n- Yeast [1]\n? rye bread [3]")
        assertEquals("Bread", page.title)
        assertEquals(listOf("rye bread"), page.related)
        assertEquals("Why", ResultsLayout.sections(page.answer).last().heading)
    }
}
