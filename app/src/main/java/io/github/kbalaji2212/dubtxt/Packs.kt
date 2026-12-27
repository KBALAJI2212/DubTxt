package io.github.kbalaji2212.dubtxt

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

/** One item the user can download and delete. All callbacks arrive on the main thread. */
abstract class Pack(val title: String) {
    abstract val sizeMb: Int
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

/** Nothing is ever downloaded unless the user taps Download. */
object Packs {
    private val speechPacks = HashMap<SpeechModel, FilePack>()
    private var speakerPack: FilePack? = null
    private val packs = LinkedHashMap<String, Pack>()

    fun speech(context: Context, model: SpeechModel): FilePack =
        speechPacks.getOrPut(model) { model.createPack(context.applicationContext) }

    fun speaker(context: Context): FilePack =
        speakerPack ?: SpeakerWatch.createPack(context.applicationContext).also { speakerPack = it }

    /** The pack [engine] needs for [language], or null when it does not support that language. */
    fun translation(context: Context, engine: Engine, language: String): Pack? {
        if (engine.online || language !in engine.languages) return null
        val key = if (engine.packPerLanguage) "${engine.id}-$language" else engine.id
        return packs.getOrPut(key) { engine.createPack(context.applicationContext, language) }
    }

    fun forEngine(context: Context, engine: Engine): List<Pack> =
        engine.languages.mapNotNull { translation(context, engine, it) }.distinct()

    fun all(context: Context): List<Pack> =
        SpeechModel.entries.map { speech(context, it) } + speaker(context) + Engine.entries.flatMap { forEngine(context, it) }
}

class PackFile(val name: String, val size: Long, val sha256: String)

/** Files from a pinned revision. Each is checked before use, and interrupted downloads continue. */
open class FilePack(
    private val context: Context,
    folder: String,
    title: String,
    private val base: String,
    private val items: List<PackFile>,
) : Pack(title) {
    private val main = Handler(Looper.getMainLooper())
    val dir = File(context.filesDir, folder)
    @Volatile private var cancelled = false

    override val sizeMb = (items.sumOf { it.size } shr 20).toInt()
    override val canCancel = true
    fun file(name: String) = File(dir, name)

    override fun refresh() {
        installed = items.all { file(it.name).length() == it.size }
        onChange()
    }

    override fun download() = work {
        val total = items.sumOf { it.size }
        var before = 0L
        for (item in items) {
            if (file(item.name).length() != item.size) fetch(item) { report((before + it) * 100 / total) }
            before += item.size
        }
    }

    /** Uses a file the user downloaded, for models that require accepting a licence first. */
    fun import(uri: Uri) = work {
        val item = items.single()
        requireSpace(item.size)
        val part = file(item.name + ".part")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file")
        input.use { source ->
            FileOutputStream(part).use { out ->
                val buffer = ByteArray(1 shl 20)
                var done = 0L
                while (true) {
                    if (cancelled) throw IOException("Cancelled")
                    val n = source.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (done > item.size) break
                    report(done * 100 / item.size)
                }
            }
        }
        if (part.length() != item.size || sha256(part) != item.sha256) {
            part.delete()
            throw IOException("That is not ${item.name}, or it is damaged")
        }
        if (!part.renameTo(file(item.name))) throw IOException("Could not save the file")
    }

    override fun cancel() { cancelled = true }

    override fun delete() {
        dir.deleteRecursively()
        error = null
        refresh()
    }

    private fun work(block: () -> Unit) {
        if (busy) return
        busy = true; cancelled = false; error = null; progress = 0
        onChange()
        thread(name = "pack-$title") {
            val failure = runCatching { dir.mkdirs(); block() }.exceptionOrNull()
            main.post {
                busy = false; progress = -1
                error = if (failure == null || cancelled) null else failure.message ?: "Download failed"
                refresh()
            }
        }
    }

    private fun report(percent: Long) {
        val value = percent.toInt()
        if (value != progress) main.post { if (busy) { progress = value; onChange() } }
    }

    private fun requireSpace(bytes: Long) {
        if (dir.usableSpace < bytes + 50_000_000) throw IOException("Not enough free storage")
    }

    private fun fetch(item: PackFile, onBytes: (Long) -> Unit) {
        val part = file(item.name + ".part")
        if (part.length() > item.size) part.delete()
        requireSpace(item.size - part.length())
        if (part.length() < item.size) {
            val connection = URL("$base/${item.name}").openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            if (part.length() > 0) connection.setRequestProperty("Range", "bytes=${part.length()}-")
            try {
                val code = connection.responseCode
                if (code != 200 && code != 206) throw IOException("Server error $code")
                var done = if (code == 206) part.length() else 0L
                FileOutputStream(part, code == 206).use { out ->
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
        if (!part.renameTo(file(item.name))) throw IOException("Could not save the file")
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
}

/** Google ML Kit translation model; translation runs on the phone. */
class MlKitPack(language: String, title: String) : Pack(title) {
    private val manager get() = RemoteModelManager.getInstance()
    private val remote = TranslateRemoteModel.Builder(language).build()
    override val sizeMb = 30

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
