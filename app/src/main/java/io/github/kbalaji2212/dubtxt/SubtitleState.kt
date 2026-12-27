package io.github.kbalaji2212.dubtxt

/**
 * What the subtitle box shows: the last finished sentence plus the one being spoken.
 * Recognition and translation run on different threads, so a late draft must never
 * replace a sentence that is already final.
 */
class SubtitleState {
    private var lastFinal = -1
    private var finished = ""
    private var draft = ""

    /** Returns the text to show, or null when this update is out of date. */
    fun update(segment: Int, text: String, final: Boolean): String? {
        if (segment <= lastFinal) return null
        if (final) {
            lastFinal = segment
            finished = text
            draft = ""
        } else {
            draft = text
        }
        return listOf(finished, draft).filter { it.isNotBlank() }.joinToString("\n") { tail(it) }
    }

    fun clear() {
        finished = ""
        draft = ""
    }

    companion object {
        private const val MAX_CHARS = 160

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

        /** SenseVoice reports "<|ko|>"; Cantonese uses the Chinese translation pack. */
        fun languageCode(tag: String, fallback: String): String =
            when (val code = tag.filter { it.isLetter() }.lowercase()) {
                "yue" -> "zh"
                "zh", "ja", "ko", "en" -> code
                else -> fallback
            }
    }
}
