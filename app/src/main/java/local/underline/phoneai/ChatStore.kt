package local.underline.phoneai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 3.3: the conversation survives the app being closed by the system or restarted. The last [KEEP] lines
 * are sealed with AES-GCM under their own Android Keystore key (KeyBox, same official pages), in the app's private
 * files with backups off. "새 대화" in the menu deletes them and their key. Nothing is uploaded.
 * Keystore work must stay off the main thread (KeyBox note) → callers use the worker.
 */
class ChatStore(context: Context) {
    private val box = KeyBox(context, FILE, ALIAS, "sealed")

    fun save(said: List<Talk.Said>) = try { box.seal(encode(said)) } catch (e: Exception) {}
    fun load(): List<Talk.Said> = try { box.load()?.let { decode(it) }.orEmpty() } catch (e: Exception) { emptyList() }
    fun clear() = try { box.clear() } catch (e: Exception) {}

    companion object {
        const val KEEP = 400   // keep much more of the past talk on the phone
        private const val FILE = "talk_history"
        private const val ALIAS = "talk_history_wrap"

        /** Pure, JVM-tested. */
        fun encode(said: List<Talk.Said>): String = JSONArray().apply {
            said.takeLast(KEEP).forEach { put(JSONObject().put("u", it.user).put("t", it.text).put("n", it.note)) }
        }.toString()

        fun decode(s: String): List<Talk.Said> = try {
            val a = JSONArray(s)
            (0 until a.length()).map { a.getJSONObject(it) }.map { Talk.Said(it.optBoolean("u"), it.optString("t"), it.optString("n")) }
        } catch (e: Exception) { emptyList() }
    }
}
