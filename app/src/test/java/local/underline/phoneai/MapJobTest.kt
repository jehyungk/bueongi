package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Map job: sentence → Naver Map URL-scheme link (NAVER Cloud "지도 앱 연동 URL Scheme"). No network. */
class MapJobTest {
    private val app = "local.underline.phoneai"

    @Test fun routeSentenceSearchesDestinationAndKeepsMode() {
        val r = MapJob.parse("강남역 가는 길 알려 줘")
        assertEquals(MapJob.Kind.ROUTE, r.kind); assertEquals("강남역", r.query); assertEquals(MapJob.Mode.PUBLIC, r.mode)
        assertEquals("nmap://search?query=%EA%B0%95%EB%82%A8%EC%97%AD&appname=local.underline.phoneai", MapJob.uri(r, app))
    }

    @Test fun modeWords() {
        assertEquals(MapJob.Mode.WALK, MapJob.parse("서울역까지 걸어서").mode)
        assertEquals(MapJob.Mode.CAR, MapJob.parse("부산역 차로 가는 길").mode)
        assertEquals(MapJob.Mode.BICYCLE, MapJob.parse("한강공원 자전거로 가려면").mode)
    }

    @Test fun plainSearch() {
        val r = MapJob.parse("근처 약국 지도로 보여 줘")
        assertEquals(MapJob.Kind.SEARCH, r.kind); assertEquals("근처 약국", r.query)
    }

    @Test fun busNumber() {
        val r = MapJob.parse("472번 버스 어디 있어")
        assertEquals(MapJob.Kind.BUS, r.kind); assertEquals("472", r.query)
        assertTrue(MapJob.uri(r, app).startsWith("nmap://search/bus?query=472&appname="))
    }

    @Test fun everyLinkHasAppname() {
        listOf("강남역", "472번 버스", "서울역 가는 길").forEach { assertTrue(MapJob.uri(MapJob.parse(it), app).contains("&appname=$app")) }
    }

    @Test fun routeWithCoordinates() {
        assertEquals("nmap://route/walk?dlat=37.4979&dlng=127.0276&dname=%EA%B0%95%EB%82%A8%EC%97%AD&appname=local.underline.phoneai",
            MapJob.routeUri(MapJob.Mode.WALK, 37.4979, 127.0276, "강남역", app))
    }

    @Test fun storeFallbackIsNaverMap() = assertEquals("market://details?id=com.nhn.android.nmap", MapJob.STORE)

    @Test fun pickerSendsMapSentences() {
        assertEquals(Picker.Job.MAP, Picker.pick("강남역 가는 길 알려 줘").job)
        assertEquals(Picker.Job.MAP, Picker.pick("근처 약국 지도로 보여 줘").job)
        assertEquals(Picker.Job.INTERPRET, Picker.pick("버스 기사님과 일본어로 통역").job)
    }
}
