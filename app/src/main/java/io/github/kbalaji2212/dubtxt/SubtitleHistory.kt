package io.github.kbalaji2212.dubtxt

/** Finished subtitles of the latest session. Only kept in memory, so it is gone when the app closes. */
object SubtitleHistory {
    private const val MAX_LINES = 2_000
    private val lines = ArrayDeque<String>()

    fun start() = lines.clear()
    fun add(line: String) { lines.addLast(line); if (lines.size > MAX_LINES) lines.removeFirst() }
    fun last(count: Int): String = lines.takeLast(count).joinToString("\n")
    fun isEmpty() = lines.isEmpty()
    fun all(): String = lines.joinToString("\n")
}
