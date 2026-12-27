package io.github.kbalaji2212.dubtxt

/**
 * The lines in the subtitle box. Normally only the newest [keep] lines stay. While [held], because
 * the video is paused, nothing already on screen goes away and late text is added below it.
 * Threads can finish out of order, so early text must never replace a sentence that is final.
 */
class SubtitleState(private val keep: Int) {
    private class Line(val segment: Int, var text: String)

    private val lines = ArrayList<Line>()
    private var lastFinal = -1

    var held = false
        set(value) { field = value; trim() }

    val text get() = (if (held) lines.take(MAX_HELD) else lines).joinToString("\n") { it.text }

    /** Returns false when this update is out of date. A dash marks a different person talking. */
    fun update(segment: Int, text: String, final: Boolean, newSpeaker: Boolean = false): Boolean {
        if (segment <= lastFinal) return false
        val line = marked(text, newSpeaker)
        val open = lines.lastOrNull { it.segment == segment }
        if (open != null) open.text = line else lines += Line(segment, line)
        if (final) lastFinal = segment
        trim()
        return true
    }

    /** A saved line for sound that was heard before. */
    fun replay(text: String) {
        lines += Line(REPLAYED, text)
        trim()
    }

    fun clear() = lines.clear()

    private fun trim() { if (!held) while (lines.size > keep) lines.removeAt(0) }

    companion object {
        private const val MAX_CHARS = 160
        private const val MAX_HELD = 6
        private const val REPLAYED = -2

        fun marked(text: String, newSpeaker: Boolean) = (if (newSpeaker) "– " else "") + tail(text)

        /**
         * How long a finished subtitle stays before the next one may replace it. When more are
         * waiting it gets shorter, so subtitles do not fall behind the video.
         */
        fun readingMs(text: String, waiting: Int): Long =
            (text.length * 45L).coerceIn(1_200, 5_000) / (if (waiting > 1) 2 else 1)

        /** Splits after sentence-ending punctuation, but not inside numbers such as 3.5. */
        fun sentences(text: String): List<String> =
            text.split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }

        private val SENTENCE_END = Regex("(?<=[。！？])|(?<=[.!?])(?=\\s)")

        /** Keeps the newest words of a long line. */
        fun tail(text: String): String {
            if (text.length <= MAX_CHARS) return text
            val cut = text.takeLast(MAX_CHARS)
            return "…" + cut.substringAfter(' ', cut)
        }

        /** The model writes stray punctuation for music and noise. */
        fun hasWords(text: String) = text.any { it.isLetterOrDigit() }

        /**
         * The model often puts spaces inside Japanese and Chinese words, which hurts translation.
         * Neither language uses them; spaces between Latin words are kept.
         */
        fun tidy(text: String, language: String): String =
            if (language == "ja" || language == "zh") text.trim().replace(CJK_SPACE, "") else text.trim()

        private val CJK_SPACE = Regex("(?<![A-Za-z]) +| +(?![A-Za-z])")

        /** For models that do not say which language they heard. */
        fun languageOf(text: String): String = when {
            text.any { it in '\uAC00'..'\uD7A3' } -> "ko"
            text.any { it in '\u3040'..'\u30FF' } -> "ja"
            text.any { it in '\u4E00'..'\u9FFF' } -> "zh"
            else -> "en"
        }

        /** SenseVoice reports "<|ko|>"; Cantonese uses the Chinese translation pack. */
        fun languageCode(tag: String, fallback: String): String =
            when (val code = tag.trim('<', '>', '|').substringBefore('-').lowercase()) {
                "yue" -> "zh"
                "zh", "ja", "ko", "en" -> code
                else -> fallback
            }
    }
}
