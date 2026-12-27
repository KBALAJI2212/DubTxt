package io.github.kbalaji2212.dubtxt

import android.content.Context
import com.k2fsa.sherpa.onnx.*
import java.io.Closeable
import kotlin.math.sqrt

/** The speech recognition models a user can choose from. */
enum class SpeechModel(
    val id: String, val title: String, val pros: String, val cons: String, val licence: String, val credit: String,
) {
    SENSEVOICE(
        "sensevoice", "SenseVoice (recommended)",
        "Best translations from Korean, Japanese and Chinese. Smaller pack.",
        "Weaker at English.",
        "FunASR Model License", "SenseVoice by FunAudioLLM (Alibaba)",
    ),
    NEMOTRON(
        "nemotron", "Nemotron 3.5",
        "About half the errors in English. The best choice for English videos.",
        "Large pack, more memory and battery. Korean, Japanese and Chinese translate worse than with SenseVoice.",
        "OpenMDW 1.1", "Nemotron 3.5 ASR by NVIDIA",
    );

    fun createPack(context: Context): FilePack = when (this) {
        SENSEVOICE -> FilePack(
            context, "speech", "Korean, Japanese, Chinese, English",
            "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/2365baeacb507f821a0c8120fcee3d484dba7a07",
            listOf(
                PackFile("tokens.txt", 315_894, "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"),
                PackFile("model.int8.onnx", 239_233_841, "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"),
            ),
        )
        NEMOTRON -> FilePack(
            context, "nemotron", "Korean, Japanese, Chinese, English",
            "https://huggingface.co/csukuangfj2/sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-560ms-int8-2026-06-11/resolve/ab43d895f5985b1bbab8b6eac8607fcdc05343f3",
            listOf(
                PackFile("tokens.txt", 131_440, "729cc103155bafa785f9cd45746cd41cabe97eab7182fc04d594129587958f8a"),
                PackFile("decoder.int8.onnx", 14_978_075, "19f9c98fc6d0a2c33a65a43b36fdb2e914c26c0aa9764be3aebc502a1e982fb0"),
                PackFile("joiner.int8.onnx", 9_504_438, "4101c7c679a0bc30483794b27a059e34e79232aa2068d78d51231a22c8b0d7ce"),
                PackFile("encoder.int8.onnx", 657_601_403, "012e9321373af99021415e0b0eb3ec827b4be3153be6f30d9b448fe65e896e68"),
            ),
        )
    }

    fun open(context: Context, language: String): SentenceRecognizer {
        val pack = Packs.speech(context, this)
        return when (this) {
            SENSEVOICE -> SenseVoiceRecognizer(pack, language)
            NEMOTRON -> NemotronRecognizer(pack, language)
        }
    }

    companion object {
        fun byId(id: String?) = entries.firstOrNull { it.id == id } ?: SENSEVOICE
    }
}

/** Recognized text and the model's language tag, such as "<|ko|>" or "ko-KR". */
class Heard(val text: String, val language: String)

/** Recognizes one sentence at a time. Used from a single thread. */
interface SentenceRecognizer : Closeable {
    fun add(samples: FloatArray)
    /** What has been said so far in the open sentence. */
    fun draft(): Heard
    /** Ends the open sentence. [samples] is all of its audio, as cut by the voice detector. */
    fun finish(samples: FloatArray): Heard
    fun cancel()
}

/** Reads the whole sentence again for every draft. */
private class SenseVoiceRecognizer(pack: FilePack, language: String) : SentenceRecognizer {
    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SpeechPipeline.RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = pack.file("model.int8.onnx").path, language = language, useInverseTextNormalization = true,
                ),
                tokens = pack.file("tokens.txt").path,
                numThreads = 3,
            ),
        ),
    )
    private val open = FloatArray(SpeechPipeline.RATE * 12)
    private var size = 0

    override fun add(samples: FloatArray) {
        val n = minOf(samples.size, open.size - size)
        samples.copyInto(open, size, 0, n)
        size += n
    }

    override fun draft() = read(open.copyOf(size))
    override fun finish(samples: FloatArray): Heard { size = 0; return read(samples) }
    override fun cancel() { size = 0 }
    override fun close() = recognizer.release()

    private fun read(samples: FloatArray): Heard {
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, SpeechPipeline.RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).let { Heard(it.text, it.lang) }
        } finally {
            stream.release()
        }
    }
}

/** A streaming model: each piece of audio is read once, as it arrives. */
private class NemotronRecognizer(pack: FilePack, private val language: String) : SentenceRecognizer {
    private val recognizer = OnlineRecognizer(
        config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SpeechPipeline.RATE, featureDim = 128),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = pack.file("encoder.int8.onnx").path,
                    decoder = pack.file("decoder.int8.onnx").path,
                    joiner = pack.file("joiner.int8.onnx").path,
                ),
                tokens = pack.file("tokens.txt").path,
                numThreads = 3,
            ),
            enableEndpoint = false,
        ),
    )
    private var stream: OnlineStream? = null

    override fun add(samples: FloatArray) {
        val s = stream ?: recognizer.createStream().also {
            stream = it
            if (language != "auto") it.setOption("language", language)
        }
        s.acceptWaveform(samples, SpeechPipeline.RATE)
        while (recognizer.isReady(s)) recognizer.decode(s)
    }

    override fun draft(): Heard {
        val raw = stream?.let { recognizer.getResult(it).text }.orEmpty()
        return Heard(raw.replace(TAG, "").trim(), TAG.find(raw)?.groupValues?.get(1).orEmpty())
    }

    override fun finish(samples: FloatArray): Heard {
        add(FloatArray(SpeechPipeline.RATE * 7 / 10)) // pushes the last words through
        return draft().also { cancel() }
    }

    override fun cancel() { stream?.release(); stream = null }
    override fun close() { cancel(); recognizer.release() }

    private companion object { val TAG = Regex("<([a-z]{2,3})[^>]*>") }
}

/** Notices when a different person starts talking, by comparing voices between sentences. */
class SpeakerWatch(pack: FilePack) : Closeable {
    private val extractor = SpeakerEmbeddingExtractor(
        config = SpeakerEmbeddingExtractorConfig(model = pack.file(FILE).path, numThreads = 2),
    )
    private var last: FloatArray? = null

    /** Null when there is too little speech to tell. */
    fun changed(samples: FloatArray, remember: Boolean): Boolean? {
        val seconds = samples.size.toFloat() / SpeechPipeline.RATE
        if (seconds < 1.5f) return null
        val voice = voice(samples)
        val previous = last
        if (remember) last = voice
        // Short speech gives unreliable voices, so it needs a clearer difference.
        return previous != null && similarity(previous, voice) < if (seconds < 2.5f) 0.12f else 0.28f
    }

    private fun voice(samples: FloatArray): FloatArray {
        val stream = extractor.createStream()
        return try {
            stream.acceptWaveform(samples, SpeechPipeline.RATE)
            stream.inputFinished()
            extractor.compute(stream)
        } finally {
            stream.release()
        }
    }

    override fun close() = extractor.release()

    companion object {
        private const val FILE = "3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"

        fun createPack(context: Context) = FilePack(
            context, "speaker", "Speaker changes",
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models",
            listOf(PackFile(FILE, 28281165, "53cab20ba8f2eb2f6e2d89ecc18e88ef3222169b61b4419cbc13666744a4574b")),
        )

        fun similarity(a: FloatArray, b: FloatArray): Float {
            var dot = 0f; var x = 0f; var y = 0f
            for (i in a.indices) { dot += a[i] * b[i]; x += a[i] * a[i]; y += b[i] * b[i] }
            return if (x == 0f || y == 0f) 0f else dot / sqrt(x * y)
        }
    }
}
