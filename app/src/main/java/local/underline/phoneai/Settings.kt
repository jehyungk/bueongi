package local.underline.phoneai

import android.content.Context

/** Model choices the person makes in the settings screen. Plain app-private preferences (no key here; backups off). */
object Settings {
    private fun prefs(c: Context) = c.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun camera(c: Context): ModelChoice = ClaudeApi.pick(ClaudeApi.CAMERA, prefs(c).getString("camera_model", null))
    fun interpret(c: Context): ModelChoice = ClaudeApi.pick(ClaudeApi.INTERPRET, prefs(c).getString("interpret_model", null))
    fun setCamera(c: Context, id: String) = prefs(c).edit().putString("camera_model", id).apply()
    fun setInterpret(c: Context, id: String) = prefs(c).edit().putString("interpret_model", id).apply()
}
