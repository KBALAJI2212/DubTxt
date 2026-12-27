package io.github.kbalaji2212.dubtxt

import org.junit.Assert.*
import org.junit.Test

class SubtitleStateTest {
    @Test fun draftIsReplacedByFinal() {
        val s = SubtitleState()
        assertEquals("Hel", s.update(0, "Hel", false))
        assertEquals("Hello.", s.update(0, "Hello.", true))
    }

    @Test fun lateDraftCannotReplaceFinal() {
        val s = SubtitleState()
        s.update(0, "Hello.", true)
        assertNull(s.update(0, "Hel", false))
        assertEquals("Hello.\nHow", s.update(1, "How", false))
    }

    @Test fun clearKeepsOrdering() {
        val s = SubtitleState()
        s.update(3, "Old", true)
        s.clear()
        assertNull(s.update(3, "Late", false))
        assertEquals("New", s.update(4, "New", false))
    }

    @Test fun longTextKeepsNewestWords() {
        val t = SubtitleState.tail("word ".repeat(80) + "end")
        assertTrue(t.length <= 161 && t.startsWith("…word") && t.endsWith("end"))
    }

    @Test fun languageTags() {
        assertEquals("ko", SubtitleState.languageCode("<|ko|>", "ja"))
        assertEquals("zh", SubtitleState.languageCode("<|yue|>", "ja"))
        assertEquals("ja", SubtitleState.languageCode("", "ja"))
    }

    @Test fun punctuationIsNotSpeech() {
        assertFalse(SubtitleState.hasWords("。 ."))
        assertTrue(SubtitleState.hasWords("안녕"))
    }

    @Test fun straySpacesAreRemovedOnlyWhereSafe() {
        assertEquals("うちの中学は50円の", SubtitleState.tidy("うち の 中学 は 50 円 の", "ja"))
        assertEquals("私はNew Yorkに", SubtitleState.tidy("私 は New York に", "ja"))
        assertEquals("조금만 생각을", SubtitleState.tidy(" 조금만 생각을 ", "ko"))
    }
}
