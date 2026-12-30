package com.ardia.android.ui

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Rect
import com.ardia.android.browse.SearchOrigin
import com.ardia.mobile.SuggestResult
import com.ardia.mobile.Suggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMorphTest {
    @Test
    fun privateSearchDropsRegularPagesAndCompletionsButKeepsTypedSearch() {
        val visit = Suggestion.Page("visit", "https://example.org", "Visited", null, null, false, true)
        val bookmark = visit.copy(key = "saved", bookmarked = true, visited = false)
        val search = Suggestion.Search("query", "ex", "https://example.com/?q=ex", "Search", false, false)
        val local = SuggestResult(listOf(visit, bookmark, search), "ample.org")
        assertEquals(SuggestResult(listOf(search), ""), local.forBrowsingMode(true))
        assertEquals(local, local.forBrowsingMode(false))
    }

    private val panel = Rect(0f, 900f, 1080f, 2400f)
    private val pill = Rect(200f, 2200f, 880f, 2296f)

    @Test
    fun switchingToIncognitoKeepsOnlyLocalRowsForTheCurrentQuery() {
        val results = SearchRows("exam", listOf("local"), listOf("local", "remote"))
        assertEquals(listOf("local", "remote"), results.shown("exam", incognito = false))
        assertEquals(listOf("local"), results.shown("exam", incognito = true))
        assertEquals(emptyList<String>(), results.shown("", incognito = false))
    }

    @Test
    fun rowsStayWhileTheNextLettersRowsAreOnTheirWay() {
        val hel = SearchRows("hel", listOf("hel"), listOf("hel", "hello", "help", "helm"))
        assertEquals(listOf("hel", "hello", "help", "helm"), hel.shown("hell", incognito = false))
        assertEquals(listOf("hel"), hel.shown("hell", incognito = true))

        val hell = hel.followedBy("hell", listOf("hell")) { it }
        assertEquals(listOf("hell", "hello", "help", "helm"), hell.shown("hell", incognito = false))
        assertEquals(listOf("hell"), hell.shown("hell", incognito = true))

        val hello = hell.followedBy("hello", listOf("hello")) { it }
        assertEquals(listOf("hello", "help", "helm", "hell"), hello.shown("hello", incognito = false))
        assertEquals(listOf("hell"), SearchRows("hel", listOf("hel", "helm")).followedBy("hell", listOf("hell")) { it }.shown("hell", incognito = false))
        assertEquals(listOf("hello", "hello kitty"), hello.copy(merged = listOf("hello", "hello kitty")).shown("hello", incognito = false))
    }

    @Test
    fun theFieldIsReadableQuicklyAndNeverFlickers() {
        val opening = TargetBasedAnimation(SearchMorph.spec(open = true, reduceMotion = false), Float.VectorConverter, 0f, 1f)
        val opacity = (0..400).map { ms -> SearchMorph.fieldAlpha(opening.getValueFromNanos(ms * 1_000_000L)) }
        assertTrue(opacity.zipWithNext().all { (a, b) -> a <= b })
        assertTrue("Field at 180 ms: ${opacity[180]}", opacity[180] >= 0.95f)
    }

    @Test
    fun thePanelStartsOnTheAnchorAndLandsOnItsOwnFrame() {
        val lead = SearchMorph.leadFrame(pill, panel)
        assertEquals(pill, SearchMorph.frame(lead, panel, 0f))
        assertEquals(panel, SearchMorph.frame(lead, panel, 1f))
        assertEquals(panel, SearchMorph.frame(lead, panel, 1.2f))
        assertEquals((pill.top + panel.top) / 2f, SearchMorph.frame(lead, panel, 0.5f).top, 0.01f)
    }

    @Test
    fun thePageNeverShowsThroughThePanelOnceItsRowsAreSeen() {
        assertEquals(0f, SearchMorph.panelAlpha(0f), 0f)
        for (step in 0..100) if (SearchMorph.contentAlpha(step / 100f) > 0f) assertEquals(1f, SearchMorph.panelAlpha(step / 100f), 0f)
        assertEquals(1f, SearchMorph.contentAlpha(1f), 0f)
    }

    @Test
    fun withoutAnAnchorThePanelRisesFromLowerDown() {
        val lead = SearchMorph.leadFrame(null, panel)
        assertEquals(panel.bottom, lead.bottom, 0f)
        assertTrue(lead.top > panel.top)
        assertEquals(lead, SearchMorph.leadFrame(Rect(10f, 10f, 10f, 40f), panel))
    }

    @Test
    fun scrimTracksTheSheetUpToThirtyTwoPercent() {
        assertEquals(0f, SearchMorph.scrimAlpha(0f), 0f)
        assertEquals(0.16f, SearchMorph.scrimAlpha(0.5f), 0.0001f)
        assertEquals(0.32f, SearchMorph.scrimAlpha(1f), 0.0001f)
        assertEquals(0.32f, SearchMorph.scrimAlpha(1.2f), 0.0001f)
    }

    @Test
    fun anchorsKeepTheLatestPositiveRectPerOrigin() {
        val anchors = SearchAnchors()
        assertNull(anchors.rect(SearchOrigin.Page))
        anchors.note(SearchOrigin.Page, pill)
        anchors.note(SearchOrigin.Page, Rect(0f, 0f, 0f, 10f))
        assertEquals(pill, anchors.rect(SearchOrigin.Page))
        assertNull(anchors.rect(SearchOrigin.Deck))
        anchors.forget(SearchOrigin.Page)
        assertNull(anchors.rect(SearchOrigin.Page))
    }

    @Test
    fun keywordAndSpaceEntersAScopeOnlyForASingleWord() {
        assertEquals("yt", SearchScopeRules.keywordBeforeSpace("yt", "yt "))
        assertNull(SearchScopeRules.keywordBeforeSpace("", " "))
        assertNull(SearchScopeRules.keywordBeforeSpace("yt foo", "yt foo "))
        assertNull(SearchScopeRules.keywordBeforeSpace("yt", "ytx"))
        assertNull(SearchScopeRules.keywordBeforeSpace("yt", "yt  "))
    }
}
