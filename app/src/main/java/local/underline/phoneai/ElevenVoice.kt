package local.underline.phoneai

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.LinkedBlockingQueue

/**
 * 3.9 목소리 (ElevenLabs Eleven v4): sentences are turned into speech by
 * ElevenLabs with the person's own API key (typed in 설정, kept only in the phone's key box, never logged) and played one
 * after another while the next is being made. Without internet, without a key or on any error the phone's own voice speaks.
 * Official API (elevenlabs.io docs, read 2026-12-01):
 *  - "POST https://api.elevenlabs.io/v1/text-to-speech/{voice_id}/stream", header "xi-api-key", body `text` (required) and
 *    `model_id` (default eleven_multilingual_v2), query `output_format` default "mp3_44100_128" ("codec_sample_rate_bitrate").
 *  - voices: "GET https://api.elevenlabs.io/v2/voices" with `search`, `page_size` (max 100); each voice has `voice_id`, `name`.
 *  - models: "eleven_v4 | Our most emotionally rich, expressive speech synthesis model | 90+ languages". The docs do not say
 *    whether eleven_v4 works on the stream endpoint (확인 안 됨), so on an error the app tries eleven_multilingual_v2 once
 *    (its language list includes ko) before falling back to the phone voice.
 * What goes to ElevenLabs: only the sentence being said. Pure parts ([body], [voicesUrl], [parseVoices]) are JVM-tested.
 */
class ElevenVoice(private val c: Context, private val events: Events) {
    interface Events {
        fun started()
        /** All queued sentences were said (true) or the voice gave up (false: [rest] is what is left, for the phone voice). */
        fun finished(ok: Boolean, rest: List<String>)
    }

    companion object {
        const val BASE = "https://api.elevenlabs.io"
        const val MODEL = "eleven_v4"
        const val FALLBACK_MODEL = "eleven_multilingual_v2"
        const val FORMAT = "mp3_44100_128"
        fun box(c: Context) = KeyBox(c, "elevenbox", "eleven_wrap", "sealed")
        private fun prefs(c: Context) = c.getSharedPreferences("voice", Context.MODE_PRIVATE)
        // 3.9.1: the owl voice is the default; the phone voice only when the
        // person picks it, or (said plainly) when there is no key or no internet.
        fun chosen(c: Context): Boolean = prefs(c).getString("provider", "elevenlabs") == "elevenlabs"
        /**
         * 3.9.1: the default is a calm male voice made for 부엉이 with ElevenLabs Voice Design ("부엉이 - 차분한 남자 안내").
         * Used until the person picks another voice. Human-ear check and how it
         * sounds on the phone: 확인 안 됨.
         */
        const val OWL_VOICE_ID = "YOUR_VOICE_ID"
        const val OWL_VOICE_NAME = "부엉이 - 차분한 남자 안내"
        fun voiceId(c: Context): String? = prefs(c).getString("eleven_voice_id", null) ?: OWL_VOICE_ID
        fun voiceName(c: Context): String? = prefs(c).getString("eleven_voice_name", null) ?: OWL_VOICE_NAME
        fun setVoice(c: Context, id: String, name: String) = prefs(c).edit().putString("eleven_voice_id", id).putString("eleven_voice_name", name).apply()

        fun body(text: String, model: String = MODEL): String = JSONObject().put("text", text).put("model_id", model).toString()
        fun speakUrl(voiceId: String, base: String = BASE) = "$base/v1/text-to-speech/${java.net.URLEncoder.encode(voiceId, "UTF-8")}/stream?output_format=$FORMAT"
        fun voicesUrl(search: String = "", base: String = BASE) = "$base/v2/voices?page_size=100" +
            if (search.isBlank()) "" else "&search=" + java.net.URLEncoder.encode(search, "UTF-8")

        /** voice_id and name from the voices list; empty on anything odd. */
        fun parseVoices(json: String): List<Pair<String, String>> = try {
            val a = JSONObject(json).optJSONArray("voices") ?: return emptyList()
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { v -> v.optString("voice_id").takeIf { it.isNotBlank() }?.let { it to v.optString("name", it) } } }
        } catch (e: Exception) { emptyList() }

        /** The person's voices whose name matches [name] best (exact first, then contains). */
        fun pick(voices: List<Pair<String, String>>, name: String): Pair<String, String>? =
            voices.firstOrNull { it.second.trim() == name.trim() } ?: voices.firstOrNull { it.second.contains(name.trim(), ignoreCase = true) }

        fun voices(key: String, search: String = "", base: String = BASE): List<Pair<String, String>>? = try {
            val conn = URL(voicesUrl(search, base)).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000; conn.readTimeout = 15_000
            conn.setRequestProperty("xi-api-key", key)
            if (conn.responseCode !in 200..299) null else parseVoices(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) { null }

        /** One sentence → mp3 bytes, or null. */
        fun synth(key: String, voiceId: String, text: String, model: String = MODEL, base: String = BASE): ByteArray? = try {
            val conn = URL(speakUrl(voiceId, base)).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"; conn.doOutput = true
            conn.connectTimeout = 10_000; conn.readTimeout = 30_000
            conn.setRequestProperty("xi-api-key", key); conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body(text, model).toByteArray()) }
            if (conn.responseCode !in 200..299) null else conn.inputStream.use { it.readBytes() }.takeIf { it.size > 200 }
        } catch (e: Exception) { null }
    }

    private val queue = LinkedBlockingQueue<String>()
    @Volatile private var ticket = 0
    @Volatile private var player: MediaPlayer? = null
    private var worker: Thread? = null
    private val END = "\u0000end"

    fun ready(key: String?): Boolean = key != null && voiceId(c) != null

    /** Start a new answer: drop anything still queued or playing. */
    fun begin() { stop(); }

    fun add(sentence: String) { if (sentence.isNotBlank()) { queue.put(sentence); ensure() } }

    /** No more sentences for this answer. */
    fun end() { queue.put(END); ensure() }

    fun stop() {
        ticket++
        queue.clear()
        try { player?.stop() } catch (e: Throwable) {}
        try { player?.release() } catch (e: Throwable) {}
        player = null
    }

    private fun ensure() {
        if (worker?.isAlive == true) return
        val mine = ticket
        worker = Thread {
            val key = try { box(c).load() } catch (e: Throwable) { null }
            val id = voiceId(c)
            var first = true
            var model = MODEL
            while (mine == ticket) {
                val s = queue.poll(20, java.util.concurrent.TimeUnit.SECONDS) ?: break
                if (s == END) { if (mine == ticket) events.finished(true, emptyList()); break }
                var mp3 = if (key != null && id != null) synth(key, id, s, model) else null
                if (mp3 == null && key != null && id != null && model == MODEL) { model = FALLBACK_MODEL; mp3 = synth(key, id, s, model) }
                if (mine != ticket) break
                if (mp3 == null) { val rest = listOf(s) + queue.toList().filter { it != END }; queue.clear(); events.finished(false, rest); break }
                if (first) { first = false; events.started() }
                play(mp3, mine)
            }
        }.apply { isDaemon = true; start() }
    }

    /** Plays one mp3 and waits until it ends (or is stopped). */
    private fun play(mp3: ByteArray, mine: Int) {
        val f = File.createTempFile("say", ".mp3", c.cacheDir)
        try {
            f.writeBytes(mp3)
            val done = java.util.concurrent.CountDownLatch(1)
            val p = MediaPlayer()
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            p.setDataSource(f.path)
            p.setOnCompletionListener { done.countDown() }
            p.setOnErrorListener { _, _, _ -> done.countDown(); true }
            p.prepare()
            if (mine != ticket) { p.release(); return }
            player = p
            p.start()
            done.await(60, java.util.concurrent.TimeUnit.SECONDS)
            if (player === p) { try { p.release() } catch (e: Throwable) {}; player = null }
        } catch (e: Throwable) {
        } finally { f.delete() }
    }
}
