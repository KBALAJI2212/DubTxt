package io.github.kbalaji2212.dubtxt

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Remembers what the sound was like and which subtitles belonged to it. When the user rewinds, the
 * same sound comes again, so its subtitles can return at once instead of being translated again.
 *
 * Every 16 ms of sound becomes a 32-bit print of how its loudness moves between pitches (the
 * Haitsma-Kalker method). Prints survive volume changes, and comparing them is very cheap.
 * Positions are counted in prints. [hear] is called from one thread, [add] from others.
 */
class AudioMemory(private val replay: (Line?) -> Unit) {
    class Line(val start: Int, val end: Int, val text: String)

    /** Sound heard without a jump. Up to [safeEnd] it has complete subtitles. */
    private class Stretch(val start: Int) {
        var jump = Int.MAX_VALUE
        var safeEnd = start
        val lines = ArrayList<Line>()
    }

    private var prints = IntArray(1 shl 14)
    private var count = 0
    private val stretches = arrayListOf(Stretch(0))

    private val recent = IntArray(WINDOW)
    private var recentCount = 0
    private var at: Stretch? = null
    private var position = 0
    private var misses = 0
    private var shown: Line? = null

    private val samples = FloatArray(FRAME)
    private var filled = 0
    private var fresh = 0
    private var quiet = 0
    private var before = FloatArray(BANDS + 1)
    private val re = FloatArray(FRAME)
    private val im = FloatArray(FRAME)

    /** Where new sound is being stored. */
    val now: Int @Synchronized get() = count
    val replaying: Boolean @Synchronized get() = at != null

    /** Returns true for sound that is already known, which needs no recognition. */
    @Synchronized fun hear(chunk: FloatArray): Boolean {
        for (s in chunk) {
            samples[filled++] = s
            if (filled < FRAME) continue
            frame()
            samples.copyInto(samples, 0, HOP, FRAME)
            filled = FRAME - HOP
        }
        return at != null
    }

    /** Stores a finished subtitle for the sound between two positions. */
    @Synchronized fun add(start: Int, end: Int, text: String) {
        val stretch = stretches.last { it.start < end || it === stretches.first() }
        // A sentence cut off by the rewind itself is incomplete, so it must be translated again.
        if (end >= stretch.jump - CUT || end <= stretch.safeEnd && stretch.lines.isNotEmpty()) return
        stretch.lines += Line(start, end, text)
        stretch.safeEnd = end
    }

    private fun frame() {
        val print = print()
        if (print == 0) { if (++quiet > 10) return } else quiet = 0 // a pause is not part of the video
        recent.copyInto(recent, 0, 1, WINDOW)
        recent[WINDOW - 1] = print
        recentCount++
        val stretch = at
        if (stretch == null) {
            if (count == prints.size) prints = prints.copyOf(count * 2)
            prints[count++] = print
            if (++fresh >= 4) { fresh = 0; find() }
            return
        }
        position++
        if (position >= stretch.safeEnd) { leave(); return }
        if (recentCount % 8 == 0) {
            misses = if (differs(position, 32) > 0.36f) misses + 1 else 0
            if (misses >= 8) { leave(); return } // quiet moments compare badly, so wait a second
        }
        show(stretch)
    }

    /** Looks for the newest earlier place that sounds like the last moments. */
    private fun find() {
        if (recentCount < WINDOW || recent.count { it == 0 } > WINDOW / 4) return
        var end = count - WINDOW - 30
        while (end >= WINDOW) {
            if (differs(end, 8) < 0.3f && differs(end, WINDOW) < MATCH) {
                val stretch = stretches.last { it.start <= end }
                if (stretch.safeEnd > end + 15) { enter(stretch, end); return }
            }
            end--
        }
    }

    private fun enter(stretch: Stretch, end: Int) {
        count -= WINDOW // what was just heard again is already stored
        stretches.last().apply {
            jump = count
            lines.removeAll { it.end >= jump - CUT }
            safeEnd = lines.lastOrNull()?.end ?: start
        }
        if (stretch.safeEnd <= end) { stretches += Stretch(count); return }
        at = stretch
        position = end
        misses = 0
        shown = null
        show(stretch)
    }

    private fun leave() {
        at = null
        recentCount = 0
        stretches += Stretch(count)
        replay(null)
    }

    private fun show(stretch: Stretch) {
        val line = stretch.lines.lastOrNull { it.start <= position } ?: return
        if (line !== shown) { shown = line; replay(line) }
    }

    /** Share of bits that differ between the newest prints and the stored ones ending before [end]. */
    private fun differs(end: Int, length: Int): Float {
        var bits = 0
        for (i in 1..length) bits += (recent[WINDOW - i] xor prints[end - i]).countOneBits()
        return bits / (32f * length)
    }

    private fun print(): Int {
        var loudest = 0f
        for (i in 0 until FRAME) { re[i] = samples[i] * HANN[i]; im[i] = 0f; if (samples[i] * samples[i] > loudest) loudest = samples[i] * samples[i] }
        if (loudest < 1e-8f) return 0
        fft()
        val bands = FloatArray(BANDS + 1)
        for (b in 0..BANDS) for (k in EDGES[b] until EDGES[b + 1]) bands[b] += re[k] * re[k] + im[k] * im[k]
        var print = 0
        for (b in 0 until BANDS) if (bands[b] - bands[b + 1] - (before[b] - before[b + 1]) > 0) print = print or (1 shl b)
        before = bands
        return if (print == 0) 1 else print
    }

    private fun fft() {
        var j = 0
        for (i in 1 until FRAME) {
            var bit = FRAME shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j or bit
            if (i < j) { val t = re[i]; re[i] = re[j]; re[j] = t }
        }
        var size = 2
        while (size <= FRAME) {
            val half = size / 2
            val step = FRAME / size
            for (start in 0 until FRAME step size) for (k in 0 until half) {
                val c = COS[k * step]; val s = SIN[k * step]
                val a = start + k; val b = a + half
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x; im[b] = im[a] - y
                re[a] += x; im[a] += y
            }
            size *= 2
        }
    }

    companion object {
        const val HOP = 256
        const val PER_SECOND = 16_000f / HOP
        private const val FRAME = 2048
        private const val BANDS = 32
        private const val WINDOW = 48
        private const val MATCH = 0.24f
        private const val CUT = 45

        private val HANN = FloatArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / FRAME)).toFloat() }
        private val COS = FloatArray(FRAME / 2) { cos(-2 * PI * it / FRAME).toFloat() }
        private val SIN = FloatArray(FRAME / 2) { sin(-2 * PI * it / FRAME).toFloat() }
        /** 33 bands from 300 to 3400 Hz, each at least one step wide. */
        private val EDGES = IntArray(BANDS + 2).also { e ->
            for (i in e.indices) {
                val hz = 300.0 * (3400.0 / 300.0).pow(i / (BANDS + 1.0))
                e[i] = maxOf((hz * FRAME / 16_000).toInt(), if (i == 0) 1 else e[i - 1] + 1)
            }
        }
    }
}
