package local.underline.phoneai

import java.net.URLEncoder

/**
 * 2.7 map router — Kotlin port of a tested Python reference router: one sentence → the ONE map app that does that job
 * best. Pure, JVM-tested (MapRouterTest mirrors the Python tests).
 *  - Kakao: not used — nothing here calls, links to or opens Kakao.
 *  - Google content is never shown with Naver (Google Maps Platform terms (e)); Earth jobs open the Earth app alone.
 *  - Naver: NAVER Cloud "지도 앱 연동 URL Scheme" (updated 2026-11-24, read 2026-11-30):
 *    "필수. 모든 URL에는 appname 파라미터가 반드시 포함되어야 함", Android value "앱의
 *    applicationId", example nmap://search?query=%EA%B0%95%EB%82%A8%EC%97%AD&appname=…, no app →
 *    market://details?id=com.nhn.android.nmap. If no Naver app: Android "Common intents" geo:0,0?q=… ("All strings passed in
 *    the geo URI must be encoded") lets the person pick any map app.
 *  - Google Earth: package com.google.earth (Google Play listing "Google 어스", Google LLC, read 2026-11-30). No official
 *    "open at this place" link read → opens the app's main screen (getLaunchIntentForPackage), else its Play page.
 */
object MapRouter {
    data class Action(val job: String, val app: String, val strength: String, val uri: String?, val fallbacks: List<String>, val unconfirmed: List<String>)

    const val EARTH_PACKAGE = "com.google.earth"
    /**
     * 3.9.3: Earth jobs open Google Earth on the
     * web in Chrome (package [CHROME]), else the default browser. The page address earth.google.com/web/ is Google's; the
     * "search/<place>" part that lands on a place is our reading, 확인 안 됨 (no official page read for it).
     */
    const val EARTH_WEB = "https://earth.google.com/web/"
    const val CHROME = "com.android.chrome"
    fun earthWeb(place: String): String = if (place.isBlank()) EARTH_WEB else EARTH_WEB + "search/" + enc(place.trim())

    val NAVER = mapOf("transit" to "대중교통 노선·정류장 겹쳐 보기", "bicycle" to "자전거 길", "hiking" to "등산로·등고선",
        "traffic" to "실시간 교통", "indoor" to "실내 지도", "route" to "길찾기", "search" to "장소·주소 찾기")
    val EARTH = mapOf("globe3d" to "수백 도시의 입체 지형·건물", "satellite" to "선명한 위성 사진",
        "history" to "옛날 사진으로 시간 거슬러 보기(컴퓨터용 프로)", "tour" to "비행 투어 녹화", "streetview" to "거리뷰 360° 둘러보기")

    /** Our keyword lists (same as the Python reference). Order matters: first match wins. */
    private val JOBS = listOf(
        Triple("history", EARTH, listOf("옛날", "예전", "과거", "몇 년 전")),
        Triple("tour", EARTH, listOf("투어", "날아", "비행")),
        Triple("globe3d", EARTH, listOf("구글 어스", "구글어스", "3d", "입체", "건물 모양", "하늘에서", "지구")),
        Triple("satellite", EARTH, listOf("위성")),
        Triple("streetview", EARTH, listOf("로드뷰", "거리뷰", "거리 사진", "길거리 모습")),
        Triple("indoor", NAVER, listOf("실내", "건물 안", "지하상가", "몇 층")),
        Triple("hiking", NAVER, listOf("등산", "산길", "둘레길")),
        Triple("bicycle", NAVER, listOf("자전거")),
        Triple("traffic", NAVER, listOf("막히", "교통 상황", "정체")),
        Triple("transit", NAVER, listOf("지하철", "버스", "대중교통", "정류장")),
        Triple("route", NAVER, listOf("가는 길", "길찾기", "어떻게 가", "까지")),
    )

    /** Earth words specific enough for the home box to pick the map job (generic ones like "옛날" stay inside the map job). */
    val PICKER_WORDS = listOf("위성", "거리뷰", "로드뷰", "입체 지도", "3d 지도", "구글 어스")

    // 3.9.1: request words are cut too, longest first, so only the place goes to the map's search
    // (otherwise "서울역 가는 길 찾아 줘" searched "서울역 찾아 줘" and found nothing).
    private val FILLER = listOf("구글 어스로", "구글어스로", "구글 어스에서", "구글어스에서", "열어 주세요", "열어 줘", "열어줘", "안내해 주세요", "안내해 줘", "안내해줘", "찾아 주세요", "찾아 줘", "찾아줘", "알려 주세요", "알려 줘", "알려줘",
        "보여 주세요", "보여 줘", "보여줘", "데려가 줘", "가 줘", "가줘", "보기", "로 가는 법", "가는 법", "으로", "모습", "코스", "지도", "에서")

    fun place(text: String): String {
        var out = text
        JOBS.forEach { (_, _, keys) -> keys.forEach { out = out.replace(it, " ") } }
        FILLER.forEach { out = out.replace(it, " ") }
        val w = out.split(Regex("\\s+")).filter { it.isNotBlank() && it !in setOf("로", "으로", "에", "을", "를", "길", "좀", "줘", "주세요") }
        return w.joinToString(" ").ifEmpty { text.trim() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** 3.0: a sentence about going by car (the light then shows its car shape). Our word list. */
    fun carTrip(text: String) = listOf("자동차", "차로", "운전", "드라이브", "택시").any { it in text }

    fun route(text: String, appname: String): Action {
        val low = text.lowercase()
        val hit = JOBS.firstOrNull { (_, _, keys) -> keys.any { it in low } }
        val job = hit?.first ?: "search"
        val p = place(text)
        if (hit?.second === EARTH) return Action(job, "google_earth", EARTH.getValue(job), earthWeb(p.takeIf { it != text.trim() } ?: ""),
            listOf(EARTH_WEB), listOf("구글 어스 웹에서 그 자리로 바로 가는 주소(search/…, 공식 쪽에서 읽지 못함)"))
        return Action(job, "naver", NAVER.getValue(job), "nmap://search?query=${enc(p)}&appname=${enc(appname)}",
            listOf("geo:0,0?q=${enc(p)}", MapJob.STORE, MapJob.STORE_WEB),
            if (job == "search") emptyList() else listOf("네이버 앱에서 '${NAVER.getValue(job)}'까지 바로 켜는 주소(공식 쪽에 없음, 찾기로 엶)"))
    }
}
