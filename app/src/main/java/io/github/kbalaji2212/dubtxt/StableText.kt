package io.github.kbalaji2212.dubtxt

/**
 * Lets text appear while a sentence is still being spoken, without flicker. Only words that two
 * translations in a row agree on are shown, and shown words stay until the sentence is finished.
 */
class StableText {
    private var previous = emptyList<String>()
    private var shown = emptyList<String>()

    val text get() = shown.joinToString(" ")

    /** Returns the longer text to show, or null when nothing new is certain yet. */
    fun draft(translation: String): String? {
        val words = translation.split(' ').filter { it.isNotEmpty() }
        var agreed = 0
        while (agreed < minOf(words.size, previous.size) && same(words[agreed], previous[agreed])) agreed++
        previous = words
        agreed = minOf(agreed, words.size - 1) // the last word is the least certain
        if (agreed < 2 || agreed <= shown.size) return null
        if (shown.indices.any { !same(shown[it], words[it]) }) return null
        shown = words.subList(0, agreed)
        return text
    }

    fun reset() {
        previous = emptyList()
        shown = emptyList()
    }

    private fun same(a: String, b: String) = a.trim(*MARKS).equals(b.trim(*MARKS), ignoreCase = true)

    private companion object { val MARKS = charArrayOf('.', ',', '!', '?') }
}
