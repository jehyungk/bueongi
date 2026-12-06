package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mirrors the Python map router's 7 test cases on the Kotlin port, plus the Naver link format. */
class MapRouterTest {
    private val app = "local.underline.phoneai"
    private fun r(t: String) = MapRouter.route(t, app)

    @Test fun earthJobs() {
        assertEquals("history", r("서울 10년 전 옛날 모습").job)
        assertEquals("google_earth", r("남산타워 입체로 보기").app)
        // 3.9.3: Earth opens on the web (was the app, uri null)
        assertEquals("https://earth.google.com/web/search/%EB%82%A8%EC%82%B0%ED%83%80%EC%9B%8C", r("남산타워 입체로 보기").uri)
    }

    @Test fun naverJobs() {
        val a = r("강남역에서 지하철로 가는 법")
        assertEquals("naver" to "transit", a.app to a.job)
        assertTrue(a.uri!!.startsWith("nmap://search?query="))
        assertTrue(a.fallbacks.first().startsWith("geo:0,0?q="))
        assertEquals("hiking", r("북한산 등산 코스").job)
        assertEquals("indoor", r("코엑스 실내 지도").job)
    }

    @Test fun defaultSearchAndEncoding() {
        val a = r("광화문 맛집")
        assertEquals("naver" to "search", a.app to a.job)
        assertFalse(a.uri!!.contains(" "))
        assertTrue(a.uri!!.endsWith("&appname=$app"))
    }

    @Test fun neverKakaoNeverMixed() {
        listOf("카카오맵으로 강남역", "로드뷰 보여줘", "위성 사진", "버스 노선").forEach { t ->
            val a = r(t)
            assertTrue(a.app in setOf("naver", "google_earth"))
            assertFalse((a.uri ?: "").lowercase().contains("kakao"))
            assertFalse(a.fallbacks.any { it.contains("kakao") })
        }
    }

    @Test fun unconfirmedKept() = assertTrue(r("위성 사진").unconfirmed.isNotEmpty())

    @Test fun placeKeepsBothEnds() = assertEquals("강남역 코엑스", MapRouter.place("강남역에서 버스로 코엑스 가는 길"))

    @Test fun streetviewGoesToEarth() = assertEquals("google_earth", r("광화문 거리뷰").app)

    // 3.9.3: the fallback is Earth on the web in any browser (was the Earth app's Play page)
    @Test fun earthFallbackIsTheWeb() = assertEquals("https://earth.google.com/web/", r("위성 사진").fallbacks.first())

    @Test fun pickerSendsEarthWordsToMap() = assertEquals(Picker.Job.MAP, Picker.pick("광화문 거리뷰 보여 줘").job)

    @Test fun carTripWords() {
        assertTrue(MapRouter.carTrip("부산역까지 차로 가는 길"))
        assertFalse(MapRouter.carTrip("강남역 지하철로 가는 법"))
    }

    /** 3.9.1 (on the Fold7 with 3.9 the map searched "서울역 찾아 줘" and found nothing): only the place is searched. */
    @Test fun requestWordsAreNotSearched() {
        assertEquals("서울역", MapRouter.place("서울역 가는 길 찾아 줘"))
        assertEquals("서울역", MapRouter.place("서울역 가는 길 찾아줘"))
        assertEquals("강남역", MapRouter.place("강남역 가는 길 알려 줘"))
        assertEquals("부산역", MapRouter.place("부산역 길 좀 찾아 주세요"))
        assertTrue(MapRouter.route("부엉아, 서울역 가는 길 찾아 줘".removePrefix("부엉아, "), "local.underline.phoneai").uri!!.contains("query=%EC%84%9C%EC%9A%B8%EC%97%AD&"))
    }

    /** 3.9.3 (Google Earth opens as a website in the browser, not the app): Earth jobs carry the Earth web address, never the app. */
    @Test fun earthOpensOnTheWeb() {
        val a = MapRouter.route("구글 어스로 남산타워 보여 줘", "local.underline.phoneai")
        assertEquals("google_earth", a.app)
        assertEquals("https://earth.google.com/web/search/%EB%82%A8%EC%82%B0%ED%83%80%EC%9B%8C", a.uri)
        assertEquals("https://earth.google.com/web/search/%EA%B4%91%ED%99%94%EB%AC%B8", MapRouter.route("광화문 거리뷰", "x").uri)
        assertEquals(MapRouter.EARTH_WEB, MapRouter.route("구글 어스 열어 줘", "x").uri)
        assertFalse(a.fallbacks.any { it.contains("market://") || it.contains("play.google.com") })
        assertEquals("com.android.chrome", MapRouter.CHROME)
    }
}
