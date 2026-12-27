package io.github.kbalaji2212.dubtxt

/** Turns the small pieces of text a server streams into subtitle lines. */
class OnlineText(private val show: (segment: Int, text: String, final: Boolean) -> Unit) {
    var segment = 0; private set
    private var line = ""
    private var lastAt = 0L

    fun add(piece: String, now: Long) {
        if (line.length > 20 && line.trimEnd().lastOrNull() in ENDS || line.length > 140) finish()
        line = if (line.isEmpty()) piece.trimStart() else line + piece
        lastAt = now
        if (SubtitleState.hasWords(line)) show(segment, line.trim(), false)
    }

    /** Ends the line after a pause. */
    fun tick(now: Long) { if (line.isNotEmpty() && now - lastAt > 1_500) finish() }

    private fun finish() {
        if (SubtitleState.hasWords(line)) show(segment++, line.trim(), true)
        line = ""
    }

    private companion object { val ENDS = setOf('.', '!', '?', '…') }
}
