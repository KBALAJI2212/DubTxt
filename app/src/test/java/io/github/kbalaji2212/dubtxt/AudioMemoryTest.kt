package io.github.kbalaji2212.dubtxt

import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class AudioMemoryTest {
    /** Noise whose tone and loudness keep changing, roughly like speech. */
    private fun sound(seconds: Int, seed: Int): FloatArray {
        val r = Random(seed)
        val out = FloatArray(seconds * 16_000)
        var a = 0f; var b = 0f; var gain = 0.3f; var mix = 0.5f
        for (i in out.indices) {
            if (i % 1_600 == 0) { gain = 0.05f + r.nextFloat() * 0.4f; mix = r.nextFloat() }
            val n = r.nextFloat() * 2 - 1
            a = a * 0.9f + n * 0.1f
            b = b * 0.5f + n * 0.5f
            out[i] = gain * (mix * a * 3 + (1 - mix) * (n - b))
        }
        return out
    }

    private class Session {
        val shown = ArrayList<String?>()
        val memory = AudioMemory { shown += it?.text }
        fun play(audio: FloatArray, from: Double, to: Double, gain: Float = 1f): Double? {
            var known: Double? = null
            var at = (from * 16_000).toInt()
            while (at + 1_600 <= to * 16_000) {
                if (memory.hear(FloatArray(1_600) { audio[at + it] * gain }) && known == null) known = at / 16_000.0 + 0.1 - from
                at += 1_600
            }
            return known
        }
        fun line(from: Double, to: Double, text: String) =
            memory.add((from * AudioMemory.PER_SECOND).toInt(), (to * AudioMemory.PER_SECOND).toInt(), text)
    }

    @Test fun rewindingBringsSubtitlesBackAndThenContinues() {
        val audio = sound(40, 1)
        val s = Session()
        assertNull(s.play(audio, 0.0, 30.0))
        s.line(2.0, 6.0, "one"); s.line(7.0, 12.0, "two"); s.line(13.0, 20.0, "three"); s.line(21.0, 25.0, "four")
        // Not aligned with the first pass, and at another volume.
        val delay = s.play(audio, 9.0173, 24.0, gain = 0.6f)
        assertNotNull(delay)
        assertTrue("took $delay s", delay!! < 1.2)
        assertEquals(listOf("two", "three", "four"), s.shown)
        assertTrue(s.memory.replaying)
        s.play(audio, 24.0173, 26.0)
        assertFalse(s.memory.replaying)
        assertNull(s.shown.last())
    }

    @Test fun differentSoundIsNew() {
        val s = Session()
        s.play(sound(30, 1), 0.0, 30.0)
        s.line(1.0, 25.0, "one")
        assertNull(s.play(sound(30, 2), 0.0, 30.0))
        assertNull(s.play(FloatArray(16_000 * 10), 0.0, 10.0))
    }

    @Test fun aSentenceCutByTheRewindIsNotReused() {
        val audio = sound(20, 3)
        val s = Session()
        s.play(audio, 0.0, 15.0)
        s.line(2.0, 9.0, "complete"); s.line(10.0, 14.8, "cut off")
        s.play(audio, 6.0, 11.0)
        assertEquals(listOf("complete", null), s.shown)
        assertFalse(s.memory.replaying)
    }
}
