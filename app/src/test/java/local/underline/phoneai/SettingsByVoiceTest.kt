package local.underline.phoneai

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 3.8 add-on:
 * settings by voice (AppSettings) and every permission (Perms). Pure JVM.
 */
class SettingsByVoiceTest {
    /** A pretend phone: values in a map, the person's answer to a confirm question fixed. */
    private class Fake(var yes: Boolean = true) : AppSettings.Store {
        val v = mutableMapOf("voice" to "ko-kr-x-ism-local", "speech_rate" to "1", "voice_network" to "false", "camera_model" to "claude-opus-5-5", "phone_brightness" to "100")
        val asked = mutableListOf<String>()
        var refuse: String? = null
        override fun get(key: String) = v[key] ?: ""
        override fun set(key: String, value: String): String? { refuse?.let { return it }; v[key] = value; return null }
        override fun voices() = listOf("ko-kr-x-ism-local", "ko-kr-x-kob-network")
        override fun confirm(question: String): Boolean { asked += question; return yes }
    }

    private fun use(name: String, key: String? = null, value: String? = null) = JSONObject().put("type", "tool_use").put("id", "t1").put("name", name)
        .put("input", JSONObject().apply { key?.let { put("key", it) }; value?.let { put("value", it) } })

    @Test fun voiceSpeedChangesAndIsReadBack() {
        val f = Fake(); val said = mutableListOf<String>()
        val r = AppSettings.result(use("set_setting", "speech_rate", "1.2"), f, said)
        assertEquals("1.2", f.v["speech_rate"]); assertFalse(r.has("is_error"))
        assertEquals(listOf("말 빠르기를 1.2배로 바꿨어요."), said)
        AppSettings.result(use("set_setting", "voice", "ko-kr-x-kob-network"), f, said)
        assertEquals("ko-kr-x-kob-network", f.v["voice"]); assertEquals("목소리를 바꿨어요.", said.last())
    }

    @Test fun badValuesAreRefusedAndNothingChanges() {
        val f = Fake(); val said = mutableListOf<String>()
        for ((k, v) in listOf("speech_rate" to "9", "speech_rate" to "빠르게", "voice" to "no-such-voice", "barge" to "maybe", "api_key" to "x", "camera_model" to "gpt-4", "phone_brightness" to "-3")) {
            val r = AppSettings.result(use("set_setting", k, v), f, said)
            assertTrue("$k=$v", r.optBoolean("is_error"))
        }
        assertEquals("1", f.v["speech_rate"]); assertTrue(said.isEmpty())
        assertTrue(AppSettings.result(use("set_setting", "speech_rate", "9"), f, said).getString("content").contains("0.5부터 2까지"))
    }

    @Test fun moneyAndPrivacyAskOnce() {
        val f = Fake(yes = false); val said = mutableListOf<String>()
        AppSettings.result(use("set_setting", "camera_model", "claude-haiku-5-5"), f, said)
        assertEquals("claude-opus-5-5", f.v["camera_model"]); assertEquals(1, f.asked.size); assertTrue(f.asked[0].contains("claude-haiku-5-5"))
        AppSettings.result(use("set_setting", "voice_network", "켜"), f, said)
        assertEquals("false", f.v["voice_network"]); assertEquals(2, f.asked.size)
        f.yes = true
        AppSettings.result(use("set_setting", "voice_network", "on"), f, said)
        assertEquals("true", f.v["voice_network"]); assertEquals("인터넷 목소리를 켰어요.", said.last())
        // speed asks nothing
        AppSettings.result(use("set_setting", "speech_rate", "0.8"), f, said); assertEquals(3, f.asked.size)
    }

    @Test fun phoneSaysWhyWhenTheGrantIsMissing() {
        val f = Fake().apply { refuse = "휴대폰 설정을 바꾸려면 권한 한눈에서 ‘시스템 설정 바꾸기’를 사용자가 켜야 해요" }
        val r = AppSettings.result(use("set_setting", "phone_brightness", "200"), f, mutableListOf())
        assertTrue(r.optBoolean("is_error")); assertTrue(r.getString("content").contains("시스템 설정 바꾸기"))
    }

    @Test fun getSettingsShowsEveryKeyButNoKeys() {
        val r = AppSettings.result(use("get_settings"), Fake(), mutableListOf())
        val all = JSONObject(r.getString("content")).getJSONObject("settings")
        AppSettings.SPECS.forEach { assertTrue(it.key, all.has(it.key)) }
        assertFalse(r.toString().contains("sk-ant")); assertFalse(all.has("api_key"))
        assertTrue(all.getJSONObject("voice").getJSONArray("allowed").length() == 2)
    }

    @Test fun toolsAndPromptNameEverything() {
        val t = AppSettings.tools()
        assertEquals(listOf("get_settings", "set_setting"), (0 until t.length()).map { t.getJSONObject(it).getString("name") })
        val keys = t.getJSONObject(1).getJSONObject("input_schema").getJSONObject("properties").getJSONObject("key").getJSONArray("enum")
        assertEquals(AppSettings.SPECS.size, keys.length())
        AppSettings.SPECS.forEach { assertTrue(it.name, AppSettings.PROMPT.contains(it.name)) }
        assertTrue(AppSettings.PROMPT.contains("never say you cannot"))
        for (s in listOf("목소리", "말 빠르기", "목소리 높이", "라이브 대화", "말로 끼어들기", "빛 모양 바꾸기", "카메라 판단 모델")) assertTrue(s, AppSettings.SPECS.any { it.name == s })
    }

    @Test fun koreanParticles() {
        assertEquals("자막을 켰어요.", AppSettings.said("captions", "true"))
        assertEquals("목소리 높이를 0.9배로 바꿨어요.", AppSettings.said("pitch", "0.9"))
        assertEquals("자막 글자 크기를 20으로 바꿨어요.", AppSettings.said("caption_size", "20"))
        assertEquals("화면 꺼짐 시간을 60초로 바꿨어요.", AppSettings.said("phone_screen_timeout", "60"))
        assertEquals("솔직함을 70으로 바꿨어요.", AppSettings.said("candour", "70"))
    }

    /**
     * A voice setting changed by asking, end to end: a local Claude stand-in answers
     * "말 좀 빠르게 해 줘" with a set_setting tool call; the app's tool runner changes the setting and sends the result back;
     * the second answer is the read-back line with a hidden shape tag that never reaches the words.
     */
    @Test fun voiceRequestGoesThroughTheToolLoop() {
        var calls = 0; val bodies = mutableListOf<String>()
        val claude = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                bodies += ex.requestBody.bufferedReader().readText(); calls++
                val out = (if (calls == 1) listOf(
                    """data: {"type":"message_start","message":{"model":"claude-haiku-5-5","usage":{"input_tokens":900,"output_tokens":1}}}""",
                    """data: {"type":"content_block_start","index":0,"content_block":{"type":"tool_use","id":"toolu_9","name":"set_setting","input":{}}}""",
                    """data: {"type":"content_block_delta","index":0,"delta":{"type":"input_json_delta","partial_json":"{\"key\":\"speech_rate\",\"value\":\"1.3\"}"}}""",
                    """data: {"type":"content_block_stop","index":0}""",
                    """data: {"type":"message_delta","delta":{"stop_reason":"tool_use"},"usage":{"output_tokens":20}}""")
                else listOf(
                    """data: {"type":"message_start","message":{"model":"claude-haiku-5-5","usage":{"input_tokens":950,"output_tokens":1}}}""",
                    """data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}""",
                    """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"말 빠르기를 1.3배로 바꿨어요. ⟦shape:"}}""",
                    """data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"토끼|🐰⟧"}}""",
                    """data: {"type":"message_delta","delta":{"stop_reason":"end_turn"},"usage":{"output_tokens":12}}""")).joinToString("\n") + "\n"
                val b = out.toByteArray(); ex.sendResponseHeaders(200, b.size.toLong()); ex.responseBody.use { it.write(b) }
            }
            start()
        }
        try {
            val url = "http://127.0.0.1:${claude.address.port}/v1/messages"
            val system = Talk.SYSTEM + Coordinator.system(null) + ShapeWords.PROMPT + AppSettings.PROMPT
            val tools = AppSettings.tools()
            val first = ClaudeApi.streamTurn("k", Talk.body(emptyList(), "말 좀 빠르게 해 줘", emptyList(), Router.SONNET_MED, true, system, tools), {}, 5_000, url)
            assertEquals("tool_use", first.stop)
            val f = Fake(); val said = mutableListOf<String>()
            val results = org.json.JSONArray().apply { first.toolUses.forEach { put(AppSettings.result(it, f, said)) } }
            assertEquals("1.3", f.v["speech_rate"])
            val after = listOf(JSONObject().put("role", "assistant").put("content", first.content), JSONObject().put("role", "user").put("content", results))
            val seen = StringBuilder()
            val second = ClaudeApi.streamTurn("k", Talk.body(emptyList(), "말 좀 빠르게 해 줘", emptyList(), Router.SONNET_MED, true, system, tools, after), { seen.append(it) }, 5_000, url)
            assertEquals("말 빠르기를 1.3배로 바꿨어요.", ShapeWords.Tag.strip(second.reply.text).trim())
            assertEquals("🐰", ShapeWords.Tag.parse(seen.toString())?.emoji)
            val sent0 = JSONObject(bodies[0])
            assertTrue(sent0.getString("system").contains("never say you cannot"))
            assertEquals("set_setting", sent0.getJSONArray("tools").getJSONObject(1).getString("name"))
            val tr = JSONObject(bodies[1]).getJSONArray("messages").getJSONObject(2).getJSONArray("content").getJSONObject(0)
            assertEquals("toolu_9", tr.getString("tool_use_id")); assertTrue(tr.getString("content").contains("말 빠르기를 1.3배로 바꿨어요."))
        } finally { claude.stop(0) }
    }

    // ---- permissions ----

    @Test fun everyPermissionIsDeclaredInTheManifest() {
        val manifest = File("src/main/AndroidManifest.xml").readText()
        Perms.ALL.mapNotNull { it.permission }.forEach { assertTrue(it, manifest.contains("android:name=\"$it\"")) }
        assertTrue(manifest.contains(".NoticeListener"))
        assertTrue(Perms.ALL.count { it.kind == Perms.Kind.RUNTIME } >= 30)
    }

    @Test fun settingsPagesAreThePlatformsOwn() {
        fun a(k: String) = Perms.ALL.first { it.key == k }.settingsAction
        assertEquals(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, a("overlay"))
        assertEquals(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, a("write"))
        assertEquals(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, a("listener"))
        assertEquals(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS, a("usage"))
        assertEquals(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, a("files"))
        assertEquals(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, a("alarm"))
        assertEquals(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS, a("dnd"))
        assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, a("install"))
        assertEquals(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, a("fullscreen"))
        assertEquals(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, a("battery"))
    }

    @Test fun allOnAsksRuntimeFirstAndBackgroundLocationAfter() {
        val first = Perms.toAsk(34, emptySet())
        assertTrue(first.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(first.contains("android.permission.ACCESS_BACKGROUND_LOCATION"))
        val second = Perms.toAsk(34, first.toSet())
        assertEquals(listOf("android.permission.ACCESS_BACKGROUND_LOCATION"), second)
        assertTrue(Perms.toAsk(34, (first + second).toSet()).isEmpty())
        // Android 12 does not know the media permissions of 13
        assertFalse(Perms.toAsk(31, emptySet()).contains("android.permission.READ_MEDIA_IMAGES"))
        assertTrue(Perms.pages(34).none { it.kind == Perms.Kind.RUNTIME || it.kind == Perms.Kind.ADB })
    }

    @Test fun countAndComputerOnly() {
        val sdk = 36
        val n = Perms.counted(sdk).size
        assertEquals("${n}개 중 0개 켜짐", Perms.count(sdk) { false })
        assertEquals("${n}개 중 ${n}개 켜짐", Perms.count(sdk) { true })
        val secure = Perms.ALL.first { it.key == "secure" }
        assertEquals("adb shell pm grant local.underline.phoneai android.permission.WRITE_SECURE_SETTINGS", Perms.adbLine(secure))
        assertEquals("보안 설정 쓰기 · 컴퓨터로만 켤 수 있음", Perms.line(secure, false))
        assertEquals("보안 설정 쓰기 · 켜짐", Perms.line(secure, true))
        assertNull(Perms.adbLine(Perms.ALL.first { it.key == "mic" }))
        assertEquals("마이크 · 켜짐", Perms.line(Perms.ALL.first { it.key == "mic" }, true))
    }

    /** 3.8: the model is told each turn what is on and what that lets it do. */
    @Test fun accessPromptSaysWhatIsOnAndWhatItAllows() {
        val none = Perms.prompt(36) { false }
        assertTrue(none.contains("0개 켜짐") && none.contains("On: nothing") && none.contains("talk only"))
        assertTrue(none.contains("보안 설정 쓰기(computer only)"))
        val some = Perms.prompt(36) { it.key in setOf("mic", "files", "write") }
        assertTrue(some.contains("On: 마이크, 시스템 설정 바꾸기, 모든 파일") || some.contains("마이크") && some.contains("모든 파일"))
        assertTrue(some.contains("work with the phone's files") && some.contains("phone_brightness"))
        assertTrue(some.contains("never say you cannot"))
        assertTrue(some.contains("Money, sending messages, calls and deleting are still confirmed"))
        assertFalse(some.contains("phone_animations"))                       // secure not on → not offered
    }
}
