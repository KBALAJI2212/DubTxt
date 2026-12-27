package io.github.kbalaji2212.dubtxt

import org.junit.Assert.*
import org.junit.Test

class LiveTextTest {
    @Test fun onlyAgreedWordsAreShown() {
        val s = StableText()
        assertNull(s.draft("The bridge is very"))
        assertEquals("The bridge is", s.draft("The bridge is 15 meters"))
        assertEquals("The bridge is 15 meters", s.draft("The bridge is 15 meters high, and was").let { s.draft("The bridge is 15 meters high") ?: it })
    }

    @Test fun shownWordsAreNeverTakenBack() {
        val s = StableText()
        s.draft("The bridge is very tall")
        assertEquals("The bridge is very", s.draft("The bridge is very tall"))
        assertNull(s.draft("A tall bridge was built there"))
        assertNull(s.draft("A tall bridge was built there now"))
    }

    @Test fun serverTextIsSplitIntoLines() {
        val out = ArrayList<String>()
        val t = OnlineText { segment, text, final -> out += "$segment $final $text" }
        t.add("This is the first", 0)
        t.add(" sentence here.", 100)
        t.add(" And", 200)
        t.tick(500)
        t.tick(2_000)
        assertEquals(
            listOf("0 false This is the first", "0 false This is the first sentence here.", "0 true This is the first sentence here.",
                "1 false And", "1 true And"), out)
    }

    @Test fun keyAndLimitProblemsAreExplained() {
        assertTrue(GeminiLive.permanentProblem("1007 API key not valid. Please pass a valid API key.")!!.contains("key"))
        assertTrue(GeminiLive.permanentProblem("1011 You exceeded your current quota")!!.contains("limit"))
        assertNull(GeminiLive.permanentProblem("1006 connection reset"))
    }
}
