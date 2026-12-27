package io.github.kbalaji2212.dubtxt

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import java.io.Closeable
import java.util.concurrent.TimeUnit

/** The translators a user can choose from. Scores and times were measured for this project; see README. */
enum class Engine(
    val id: String,
    val title: String,
    val languages: List<String>,
    val pros: String,
    val cons: String,
    val licence: String,
    val packPerLanguage: Boolean = false,
    /** Takes seconds per sentence, so ML Kit helps out when sentences are waiting. */
    val slow: Boolean = false,
    /** Set when the user must accept a licence on this page and import the file. */
    val importPage: String? = null,
    /** Does recognition and translation on a server, so it needs no packs. */
    val online: Boolean = false,
) {
    QUICKMT(
        "quickmt", "quickmt (recommended)", listOf("ko", "ja", "zh"),
        "Fast, about 0.2 s per sentence. Much better than ML Kit, and the best at Japanese here.",
        "One large pack per language.",
        "CC BY 4.0", packPerLanguage = true,
    ),
    MLKIT(
        "mlkit", "Google ML Kit", listOf("ko", "ja", "zh"),
        "Smallest packs, instant, least battery.",
        "Least accurate. Often translates too literally.",
        "ML Kit terms", packPerLanguage = true,
    ),
    VOXNEXUS(
        "voxnexus", "VoxNexus-MT 0.6B", listOf("ko", "ja", "zh"),
        "Fast, about 0.3 s per sentence, and about as accurate as quickmt. One pack for all languages.",
        "You must accept its licence and import the file yourself. Live text updates less often than with quickmt.",
        "VoxNexus Community License: free for personal and non-commercial use",
        importPage = "https://huggingface.co/voxnexusai/VoxNexus-MT-0.6B-GGUF",
    ),
    HYMT3(
        "hymt3", "Hy-MT3 1.8B", listOf("ko", "ja", "zh"),
        "Best at Korean and Chinese here. One pack for all languages.",
        "Slow, 2 to 3 s per sentence. Very large, and uses more memory and battery.",
        "Apache 2.0", slow = true,
    ),
    HYMT2(
        "hymt2", "Hy-MT2 1.8B", listOf("ko", "ja", "zh"),
        "Slightly smaller than Hy-MT3, with similar Chinese results.",
        "As slow as Hy-MT3 and a little less accurate at Korean and Japanese.",
        "Apache 2.0", slow = true,
    ),
    LFM2(
        "lfm2", "LFM2 350M", listOf("ja"),
        "Small and fast, about 0.4 s per sentence.",
        "Japanese only, and quickmt was more accurate.",
        "LFM Open License: commercial use has limits",
    ),
    GEMINI(
        "gemini", "Gemini Live (online)", listOf("ko", "ja", "zh"),
        "Translates while people talk. No packs, and little work for the phone. Google has a free tier.",
        "Sends the sound of your video to Google, which may use it to improve its products on the free tier. " +
            "Needs internet and your own API key, and has usage limits.",
        "Gemini API terms", online = true,
    );

    fun createPack(context: Context, language: String): Pack = when (this) {
        GEMINI -> error("online")
        MLKIT -> MlKitPack(language, languageName(language))
        QUICKMT -> quickmtPack(context, language)
        LFM2 -> FilePack(
            context, id, "Japanese", hf("LiquidAI/LFM2-350M-ENJP-MT-GGUF", "889c88c3d3681b4f342ae210a1d2a1369aba0e10"),
            listOf(PackFile("LFM2-350M-ENJP-MT-Q4_0.gguf", 219_307_808, "8db3313c58bca54e4d030e781b2e7d17e4a10f30d3cb985dcadc976676eaac67")),
        )
        HYMT3 -> FilePack(
            context, id, ALL, hf("tencent/Hy-MT3-1.8B-GGUF", "02969629feae5b30a9c084179517a5de188f8862"),
            listOf(PackFile("Hy-MT3-1.8B-Q4_K_M.gguf", 1_348_432_160, "bae6e591103654ff43ef0de7d1492f6e6df1f955505f6bb2cc52e86fc399a942")),
        )
        HYMT2 -> FilePack(
            context, id, ALL, hf("tencent/Hy-MT2-1.8B-GGUF", "6c541cd9ceb0f6ae60efb2c29fb597a498203db1"),
            listOf(PackFile("Hy-MT2-1.8B-Q4_K_M.gguf", 1_133_080_448, "dc5f44fcf1fa496ee7ad725982c0c8c553a4de00259b53af84c4b89fb0c06699")),
        )
        VOXNEXUS -> FilePack(
            context, id, ALL, importPage!!,
            listOf(PackFile("VoxNexus-MT-0.6B-Q4_0.gguf", 362_850_848, "8e5bb02399d158d5d4ddf0f9a705115b60d8c2af4f301de43d2bcea7e2b9cd97")),
        )
    }

    /** Loads the model, which can take a few seconds. Not for the main thread. */
    fun open(context: Context, language: String): TextTranslator {
        val pack = checkNotNull(Packs.translation(context, this, language))
        val model by lazy { (pack as FilePack).dir.listFiles()!!.first { it.extension == "gguf" }.path }
        return when (this) {
            GEMINI -> error("online")
            MLKIT -> MlKitTranslator(language)
            QUICKMT -> QuickmtTranslator((pack as FilePack).dir.path)
            VOXNEXUS -> VoxTranslator(model, language)
            HYMT2, HYMT3 -> ChatTranslator(model) { "$HY_START$it$HY_END" }
            LFM2 -> ChatTranslator(model) { "$LFM_START$it$LFM_END" }
        }
    }

    companion object {
        private const val ALL = "Korean, Japanese and Chinese"
        private const val HY_START = "<｜hy_begin▁of▁sentence｜><｜hy_User｜>Translate the following text into English. " +
            "Note that you should **only output the translated result without any additional explanation**:\n\n"
        private const val HY_END = "<｜hy_Assistant｜>"
        private const val LFM_START = "<|startoftext|><|im_start|>system\nTranslate to English.<|im_end|>\n<|im_start|>user\n"
        private const val LFM_END = "<|im_end|>\n<|im_start|>assistant\n"

        fun byId(id: String) = entries.firstOrNull { it.id == id } ?: MLKIT
        fun languageName(code: String) = Settings.languages.first { it.first == code }.second
        private fun hf(repo: String, revision: String) = "https://huggingface.co/$repo/resolve/$revision"

        private fun quickmtPack(context: Context, language: String): Pack {
            val config = PackFile("config.json", 223, "66edc5d58ceb812a41b4b784497001f815c35400884f40984b19de29e1bc3d69")
            val (revision, files) = when (language) {
                "ko" -> "5d6841fc859fb40acbf9b90837b72b9becd3b577" to listOf(
                    PackFile("source_vocabulary.json", 410_879, "221124bae5c4ff8fbfc38ff190cc7bf933fc3e52090f34954e75851194a508c7"),
                    PackFile("target_vocabulary.json", 332_886, "23a27f7d11e6c0086ffc298962c0dbbf8a3e0082d70db37a5dbb3e7e83d64b1b"),
                    PackFile("src.spm.model", 570_981, "70eb68076fe5c8ae7d8b7370aee0a8e713d3dd280d0359a4cfae3890313502dd"),
                    PackFile("tgt.spm.model", 583_195, "ec0fe572b92a529c3fcd8d411f39667ae3cb83ad1a4e41c75f4ad48ea99f5925"),
                    PackFile("model.bin", 360_796_810, "55376acbd84170d15cba374cb42db4d318f3795ea1b20cfb808fd88bb5bdc2b0"),
                )
                "ja" -> "e9ae594ff322d95254d730867c6166b25fd2c704" to listOf(
                    PackFile("source_vocabulary.json", 749_282, "991033d8ce6387bea59e2eb5baa1619a0fd7f0fdba00829d6b36de41664cfecd"),
                    PackFile("target_vocabulary.json", 538_306, "ddf086241bf6d962dabbc1eb8cfb07dfdacc4dfb68864ff82d6ebe842959abf8"),
                    PackFile("src.spm.model", 816_774, "438e5f7fd498d76b057ca8b6759470b82eb3855b81a67718face917407b31ff5"),
                    PackFile("tgt.spm.model", 797_948, "d2e58f48c0d030d6b4e6b183ebca7068704ef9cce640f090abfea4ac9ea11da0"),
                    PackFile("model.bin", 407_101_843, "d11276f68986d951edc1e5b4b634e00f1f9c493eb14519598be975630965eb47"),
                )
                else -> "c27cc8024e01a047733a1e34796e2ab19d74b237" to listOf(
                    PackFile("source_vocabulary.json", 554_957, "f535f57bbdb306027e9ebbe8d8a41a9f9d3b9465279c903b42de7e50186ad522"),
                    PackFile("target_vocabulary.json", 532_214, "578cfc6b44f8e22a8556a19487adbc5b3935ecfaad310bc2dd79ad2b93c5b9f3"),
                    PackFile("src.spm.model", 720_056, "56159dc3a8607805f0e3f2cf4c91f37ee221e91fb824ebb362622d22185872cb"),
                    PackFile("tgt.spm.model", 792_100, "c23dc1aa66b7b98263da867137a7eb41d5e4573984fb100c0b295f3010381823"),
                    PackFile("model.bin", 407_101_843, "e7cac9c2bc585e476d8fe47af11ed76723d4b5cf69ccef8f5ff821fb3ec05000"),
                )
            }
            return FilePack(
                context, "quickmt-$language", languageName(language), hf("quickmt/quickmt-$language-en", revision), files + config,
            )
        }
    }
}

/** Translates one sentence at a time into English. Used from a single thread. */
interface TextTranslator : Closeable {
    fun translate(text: String): String

    /** Translates an unfinished sentence, continuing from the words already on screen if possible. */
    fun extend(text: String, shown: String): String = translate(text)
}

private class MlKitTranslator(language: String) : TextTranslator {
    private val client = Translation.getClient(
        TranslatorOptions.Builder().setSourceLanguage(language).setTargetLanguage(TranslateLanguage.ENGLISH).build(),
    )
    override fun translate(text: String): String = Tasks.await(client.translate(text), 10, TimeUnit.SECONDS)
    override fun close() = client.close()
}

private class QuickmtTranslator(dir: String) : TextTranslator {
    private var handle = NativeCt2.open(dir.toByteArray(), THREADS)

    /** The model was trained on single sentences. */
    override fun translate(text: String): String = SubtitleState.sentences(text)
        .joinToString(" ") { extend(it, "") }

    override fun extend(text: String, shown: String): String =
        String(NativeCt2.translate(handle, text.toByteArray(), shown.toByteArray())).trim()

    override fun close() { NativeCt2.close(handle); handle = 0 }
}

private class ChatTranslator(path: String, private val prompt: (String) -> String) : TextTranslator {
    private var handle = NativeLlm.openChat(path.toByteArray(), THREADS)
    override fun translate(text: String): String =
        String(NativeLlm.chat(handle, prompt(text).toByteArray())).trim().replace('\n', ' ')
    override fun close() { NativeLlm.closeChat(handle); handle = 0 }
}

private class VoxTranslator(path: String, language: String) : TextTranslator {
    private var handle = NativeLlm.openVox(path.toByteArray(), THREADS)
    private val source = language.toByteArray()
    override fun translate(text: String): String = String(NativeLlm.vox(handle, text.toByteArray(), source)).trim()
    override fun close() { NativeLlm.closeVox(handle); handle = 0 }
}

/** Most phones have four fast cores; leaving one free keeps the video smooth. */
private const val THREADS = 3

internal object NativeCt2 {
    init { System.loadLibrary("dubtxt_ct2") }
    external fun open(dir: ByteArray, threads: Int): Long
    external fun translate(handle: Long, text: ByteArray, start: ByteArray): ByteArray
    external fun close(handle: Long)
}

internal object NativeLlm {
    init { System.loadLibrary("dubtxt_llm") }
    external fun openChat(path: ByteArray, threads: Int): Long
    external fun chat(handle: Long, prompt: ByteArray): ByteArray
    external fun closeChat(handle: Long)
    external fun openVox(path: ByteArray, threads: Int): Long
    external fun vox(handle: Long, text: ByteArray, source: ByteArray): ByteArray
    external fun closeVox(handle: Long)
}
