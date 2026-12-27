package io.github.kbalaji2212.dubtxt

import android.util.Base64
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** One connection to Google's live translation. The translated voice it also sends is ignored. */
class GeminiLive(url: String, key: String, private val events: Events) : WebSocketListener() {
    /** Called on a network thread. */
    interface Events {
        fun onText(session: GeminiLive, text: String)
        /** The server will close soon, so a new connection should take over. */
        fun onEnding(session: GeminiLive)
        fun onClosed(session: GeminiLive, reason: String)
    }

    @Volatile var ready = false; private set
    @Volatile private var closed = false
    // The key goes in a header, because addresses tend to end up in logs.
    private val socket = client.newWebSocket(Request.Builder().url(url).header("x-goog-api-key", key).build(), this)

    fun send(samples: FloatArray): Boolean {
        val pcm = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = (samples[i] * 32767).toInt().coerceIn(-32768, 32767)
            pcm[i * 2] = v.toByte()
            pcm[i * 2 + 1] = (v shr 8).toByte()
        }
        val data = Base64.encodeToString(pcm, Base64.NO_WRAP)
        return socket.send("""{"realtimeInput":{"audio":{"data":"$data","mimeType":"audio/pcm;rate=16000"}}}""")
    }

    fun close() { closed = true; ready = false; socket.close(1000, null) }

    override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(SETUP) }
    override fun onMessage(webSocket: WebSocket, text: String) = handle(text)
    override fun onMessage(webSocket: WebSocket, bytes: ByteString) = handle(bytes.utf8())

    private fun handle(message: String) {
        val json = runCatching { JSONObject(message) }.getOrNull() ?: return
        if (json.has("setupComplete")) ready = true
        json.optJSONObject("serverContent")?.optJSONObject("outputTranscription")?.optString("text")
            ?.takeIf { it.isNotEmpty() }?.let { events.onText(this, it) }
        if (json.has("goAway")) events.onEnding(this)
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); ended("$code $reason") }
    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
        ended(response?.let { "${it.code} ${it.message}" } ?: t.message ?: "no connection")

    private fun ended(reason: String) {
        if (closed) return
        closed = true
        ready = false
        Log.w(SpeechPipeline.TAG, "gemini closed: $reason")
        events.onClosed(this, reason)
    }

    companion object {
        const val URL = "wss://generativelanguage.googleapis.com/ws/" +
            "google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent"
        private const val SETUP = """{"setup":{"model":"models/gemini-4-live-translate","outputAudioTranscription":{},""" +
            """"generationConfig":{"responseModalities":["AUDIO"],"translationConfig":{"targetLanguageCode":"en","echoTargetLanguage":true}}}}"""
        private val client by lazy {
            OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS).build()
        }

        /** What to tell the user, or null when trying again may help. */
        fun permanentProblem(reason: String): String? = when {
            reason.contains("API key", true) || reason.startsWith("401") || reason.startsWith("403") ->
                "Google did not accept the API key. Check it in DubTxt"
            reason.contains("quota", true) || reason.contains("RESOURCE_EXHAUSTED") || reason.startsWith("429") ->
                "The free Gemini limit is used up for now. Choose another translator"
            reason.contains("not found", true) || reason.startsWith("404") ->
                "Google no longer offers this translation model"
            else -> null
        }
    }
}
