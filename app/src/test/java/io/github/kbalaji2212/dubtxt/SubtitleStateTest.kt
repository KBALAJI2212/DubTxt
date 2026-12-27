package io.github.kbalaji2212.dubtxt

import org.junit.Assert.*
import org.junit.Test

class SubtitleStateTest {
    private fun SubtitleState.after(segment: Int, text: String, final: Boolean, newSpeaker: Boolean = false): String? =
        if (update(segment, text, final, newSpeaker)) this.text else null

    @Test fun draftIsReplacedByFinal() {
        val s = SubtitleState(2)
        assertEquals("Hel", s.after(0, "Hel", false))
        assertEquals("Hello.", s.after(0, "Hello.", true))
    }

    @Test fun lateDraftCannotReplaceFinal() {
        val s = SubtitleState(2)
        s.update(0, "Hello.", true)
        assertNull(s.after(0, "Hel", false))
        assertEquals("Hello.\nHow", s.after(1, "How", false))
    }

    @Test fun previousLineStaysUntilTheNextSentenceStarts() {
        val s = SubtitleState(2)
        s.update(0, "One.", true)
        s.update(1, "Tw", false)
        assertEquals("One.\nTwo.", s.after(1, "Two.", true))
        assertEquals("Two.\nThr", s.after(2, "Thr", false))
    }

    @Test fun nothingDisappearsWhilePaused() {
        val s = SubtitleState(1)
        s.update(0, "One.", true)
        s.held = true
        for (i in 1..9) s.update(i, "Line $i.", true)
        assertEquals("One.\nLine 1.\nLine 2.\nLine 3.\nLine 4.\nLine 5.", s.text)
        s.held = false
        assertEquals("Line 9.", s.text)
    }

    @Test fun clearKeepsOrdering() {
        val s = SubtitleState(2)
        s.update(3, "Old", true)
        s.clear()
        assertNull(s.after(3, "Late", false))
        assertEquals("New", s.after(4, "New", false))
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

    @Test fun readingTimeFitsTextAndBacklog() {
        assertEquals(1_200, SubtitleState.readingMs("Yes.", 0))
        assertEquals(4_500, SubtitleState.readingMs("x".repeat(100), 1))
        assertEquals(2_250, SubtitleState.readingMs("x".repeat(100), 2))
        assertEquals(5_000, SubtitleState.readingMs("x".repeat(160), 0))
    }

    @Test fun sentencesAreSplitForTheTranslator() {
        assertEquals(listOf("今日は。", "元気？"), SubtitleState.sentences("今日は。元気？"))
        assertEquals(listOf("약 3.5미터예요.", "네."), SubtitleState.sentences("약 3.5미터예요. 네."))
    }

    @Test fun dashMarksANewSpeaker() {
        val s = SubtitleState(2)
        s.update(0, "Hello.", true)
        assertEquals("Hello.\n– Hi there", s.after(1, "Hi there", false, newSpeaker = true))
    }

    @Test fun streamingModelTags() {
        assertEquals("ko", SubtitleState.languageCode("ko-KR", "ja"))
        assertEquals("zh", SubtitleState.languageCode("zh", "ja"))
    }

    @Test fun languageIsReadFromTheWriting() {
        assertEquals(listOf("ko", "ja", "zh", "en"), listOf("홍콩의", "私は行く", "开放时间", "Hello").map(SubtitleState::languageOf))
    }
}
