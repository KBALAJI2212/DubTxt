package io.github.kbalaji2212.dubtxt

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/** One downloadable item on the main screen. All callbacks arrive on the main thread. */
abstract class Pack(val title: String, val sizeMb: Int) {
    var installed = false; protected set
    var busy = false; protected set
    var progress = -1; protected set
    var error: String? = null; protected set
    var onChange: () -> Unit = {}
    abstract fun refresh()
    abstract fun download()
    abstract fun delete()
    open fun cancel() {}
    open val canCancel = false
}

object Packs {
    private var list: List<Pack>? = null

    fun all(context: Context): List<Pack> = list ?: listOf(
        SpeechPack(context.applicationContext),
        TranslationPack("ko", "Korean → English"),
        TranslationPack("ja", "Japanese → English"),
        TranslationPack("zh", "Chinese → English"),
    ).also { list = it }

    fun speech(context: Context) = all(context).first() as SpeechPack
    fun translation(context: Context, language: String) =
        all(context).filterIsInstance<TranslationPack>().firstOrNull { it.language == language }
}

/** SenseVoice: one model that recognizes Korean, Japanese, Chinese, Cantonese and English. */
class SpeechPack(context: Context) : Pack("Speech recognition (required)", 228) {
    private class Item(val name: String, val size: Long, val sha256: String)

    private val main = Handler(Looper.getMainLooper())
    private val dir = File(context.filesDir, "speech")
    private val items = listOf(
        Item("tokens.txt", 315_894, "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc"),
        Item("model.int8.onnx", 239_233_841, "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51"),
    )
    @Volatile private var cancelled = false

    val model get() = File(dir, "model.int8.onnx")
    val tokens get() = File(dir, "tokens.txt")
    override val canCancel = true

    override fun refresh() {
        installed = items.all { File(dir, it.name).length() == it.size }
        onChange()
    }

    override fun download() {
        if (busy) return
        busy = true; cancelled = false; error = null; progress = 0
        onChange()
        thread(name = "speech-download") {
            val failure = runCatching { fetchAll() }.exceptionOrNull()
            main.post {
                busy = false; progress = -1
                error = if (failure == null || cancelled) null else failure.message ?: "Download failed"
                refresh()
            }
        }
    }

    override fun cancel() { cancelled = true }

    override fun delete() {
        dir.deleteRecursively()
        error = null
        refresh()
    }

    private fun fetchAll() {
        dir.mkdirs()
        val total = items.sumOf { it.size }
        var before = 0L
        for (item in items) {
            val target = File(dir, item.name)
            if (target.length() != item.size) fetch(item, target) { report((before + it) * 100 / total) }
            before += item.size
        }
    }

    private fun report(percent: Long) {
        val value = percent.toInt()
        if (value != progress) main.post { if (busy) { progress = value; onChange() } }
    }

    /** Downloads to a .part file, continues it after an interruption, and checks it before use. */
    private fun fetch(item: Item, target: File, onBytes: (Long) -> Unit) {
        val part = File(dir, item.name + ".part")
        if (part.length() > item.size) part.delete()
        if (dir.usableSpace < item.size - part.length() + 50_000_000) throw IOException("Not enough free storage")
        if (part.length() < item.size) {
            val connection = URL("$BASE/${item.name}").openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            if (part.length() > 0) connection.setRequestProperty("Range", "bytes=${part.length()}-")
            try {
                val code = connection.responseCode
                if (code != 200 && code != 206) throw IOException("Server error $code")
                var done = if (code == 206) part.length() else 0L
                java.io.FileOutputStream(part, code == 206).use { out ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (cancelled) throw IOException("Cancelled")
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            onBytes(done)
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        if (part.length() < item.size) throw IOException("Connection lost. Tap Download to continue")
        if (sha256(part) != item.sha256) {
            part.delete()
            throw IOException("The file was damaged. Please download it again")
        }
        if (!part.renameTo(target)) throw IOException("Could not save the file")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BASE = "https://huggingface.co/csukuangfj/" +
            "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/2365baeacb507f821a0c8120fcee3d484dba7a07"
    }
}

/** Google ML Kit translation model; translation runs on the phone. */
class TranslationPack(val language: String, title: String) : Pack(title, 30) {
    private val manager get() = RemoteModelManager.getInstance()
    private val remote get() = TranslateRemoteModel.Builder(language).build()

    override fun refresh() {
        manager.isModelDownloaded(remote).addOnSuccessListener { installed = it; onChange() }
    }

    override fun download() {
        if (busy) return
        busy = true; error = null
        onChange()
        manager.download(remote, DownloadConditions.Builder().build()).addOnCompleteListener {
            busy = false
            error = it.exception?.let { e -> e.message ?: "Download failed" }
            refresh()
        }
    }

    override fun delete() {
        manager.deleteDownloadedModel(remote).addOnCompleteListener { refresh() }
    }
}
