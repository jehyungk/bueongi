package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 3.9: nickname 부엉이, message for 총괄, always-on service, ElevenLabs voice. Pure JVM; nothing here calls ElevenLabs. */
class OwlTest {
    /** The 34 collected ways of calling the owl by its nickname. */
    @Test fun nickname() {
        for (t in listOf("부엉아", "부엉아~", "부엉!", "부엉이~", "부엉이야", "부엉부엉", "부엉아 부엉아", "부엉 아", "야 부엉아", "저기, 부엉아!", "부엉님"))
            assertEquals(t, "", Owl.wake(t))
        assertEquals("길 찾아 줘", Owl.wake("부엉아, 길 찾아 줘"))
        assertEquals("오늘 날씨 어때?", Owl.wake("부엉이~ 오늘 날씨 어때?"))
        assertEquals("지도 열어", Owl.wake("부엉! 지도 열어"))
        for (t in listOf("오늘 부엉이 봤어", "부엉이가 뭐야", "길 찾아 줘", "부엉이들 사진", "야구 보자")) assertNull(t, Owl.wake(t))
    }

    @Test fun notCalled() {
        for (t in listOf("아니야", "아니", "아니에요.", "아냐~", "너 안 불렀어", "안불렀어요", "너 부른 거 아니야", "부엉아 아니야", "부엉! 너 안 불렀어"))
            assertTrue(t, Owl.dismiss(t))
        for (t in listOf("아니야, 길 찾아 줘", "아니 근데 지도 열어 줘", "부엉아", "안녕", "불렀어", "아니면 내일 해"))
            assertFalse(t, Owl.dismiss(t))
    }

    @Test fun messageForTheCoordinator() {
        assertEquals("내일 회의 미뤄", Owl.courier("총괄에게 전해 줘 내일 회의 미뤄"))
        assertEquals("빛 모양 좋아", Owl.courier("총괄한테 전해줘: 빛 모양 좋아"))
        assertEquals("내일 회의 미루", Owl.courier("내일 회의 미루라고 총괄한테 전해 줘"))
        assertNull(Owl.courier("총괄 불러 줘"))
        assertNull(Owl.courier("엄마한테 전해 줘 밥 먹었어"))
        val t = Owl.courierText("내일 회의 미뤄", "2026-12-01T10:00:00Z")
        assertTrue(t.startsWith("[휴대폰 앱에서 사용자가 총괄에게 전하는 말 · 2026-12-01T10:00:00Z]") && t.endsWith("내일 회의 미뤄"))
        assertFalse(Regex("총괄\\s*\\d").containsMatchIn(t))                 // never a coordinator number
    }

    @Test fun alwaysOnServiceIsDeclaredTheOfficialWay() {
        val m = File("src/main/AndroidManifest.xml").readText()
        assertTrue(m.contains("android:name=\".GuardService\"") && m.contains("android:foregroundServiceType=\"specialUse\""))
        assertTrue(m.contains("android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"))
        assertTrue(m.contains("FOREGROUND_SERVICE_SPECIAL_USE") && m.contains("RECEIVE_BOOT_COMPLETED") && m.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(m.contains("android.intent.action.ASSIST"))
        // the microphone service is not the one started at boot
        val guard = m.substringAfter("android:name=\".GuardService\"").substringBefore("</service>")
        assertFalse(guard.contains("microphone"))
        assertTrue(AppSettings.SPECS.any { it.key == "guard" } && AppSettings.SPECS.any { it.key == "voice_provider" })
    }

    /** 3.9.1: the owl voice is the default until the person picks another (no Context needed for the constants). */
    @Test fun owlVoiceIsTheDefault() {
        assertEquals("YOUR_VOICE_ID", ElevenVoice.OWL_VOICE_ID)
        assertEquals("부엉이 - 차분한 남자 안내", ElevenVoice.OWL_VOICE_NAME)
    }

    @Test fun elevenLabsRequestsFollowTheDocs() {
        assertEquals("https://api.elevenlabs.io/v1/text-to-speech/abc123/stream?output_format=mp3_44100_128", ElevenVoice.speakUrl("abc123"))
        assertEquals("https://api.elevenlabs.io/v2/voices?page_size=100&search=%ED%83%9C%EC%A4%80", ElevenVoice.voicesUrl("태준"))
        val b = org.json.JSONObject(ElevenVoice.body("안녕하세요"))
        assertEquals("안녕하세요", b.getString("text")); assertEquals("eleven_v4", b.getString("model_id"))
        val v = ElevenVoice.parseVoices("""{"voices":[{"voice_id":"v1","name":"태준"},{"voice_id":"v2","name":"태준 차분"},{"name":"no id"}],"has_more":false,"total_count":3}""")
        assertEquals(listOf("v1" to "태준", "v2" to "태준 차분"), v)
        assertEquals("v1", ElevenVoice.pick(v, "태준")?.first)
        assertEquals("v2", ElevenVoice.pick(v, "차분")?.first)
        assertNull(ElevenVoice.pick(v, "민지"))
        assertTrue(ElevenVoice.parseVoices("not json").isEmpty())
    }

    /** A local stand-in for ElevenLabs: the key goes in xi-api-key, an error falls back to null (the phone voice speaks). */
    @Test fun elevenLabsStandIn() {
        var seenKey = ""; var seenPath = ""
        val srv = com.sun.net.httpserver.HttpServer.create(java.net.InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { ex ->
                seenKey = ex.requestHeaders.getFirst("xi-api-key").orEmpty(); seenPath = ex.requestURI.toString()
                val ok = ex.requestURI.path.contains("good")
                val out = if (ok) ByteArray(1000) { 1 } else "{\"detail\":\"bad\"}".toByteArray()
                ex.sendResponseHeaders(if (ok) 200 else 401, out.size.toLong()); ex.responseBody.use { it.write(out) }
            }
            start()
        }
        try {
            val base = "http://127.0.0.1:${srv.address.port}"
            assertEquals(1000, ElevenVoice.synth("k-1", "good", "안녕", base = base)?.size)
            assertEquals("k-1", seenKey); assertTrue(seenPath.startsWith("/v1/text-to-speech/good/stream"))
            assertNull(ElevenVoice.synth("k-1", "bad", "안녕", base = base))
        } finally { srv.stop(0) }
    }
}
