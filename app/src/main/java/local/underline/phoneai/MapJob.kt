package local.underline.phoneai

import java.net.URLEncoder

/**
 * Map job (1.4): one sentence → a Naver Map app link.
 * Naver only; Kakao is not used; no Google content with Naver (Google Maps Platform terms (e)). Pure, JVM-tested.
 *
 * Official page: NAVER Cloud "지도 앱 연동 URL Scheme", https://guide.ncloud-docs.com/docs/application-maps-url-scheme-vpc
 * (updated 2026-11-24, read 2026-11-30 through a web reader; a direct request got HTTP 403). What it says:
 *  - scheme "nmap://" + actionPath + parameters; every URL must carry appname = the Android applicationId;
 *  - nmap://search?query=…  (query required, URL-encoded); nmap://search/bus?query=… (bus number);
 *  - nmap://place?lat=…&lng=…&name=… (all required); nmap://map?lat&lng&zoom (optional);
 *  - nmap://route/{public|car|walk|bicycle}?dlat&dlng (required) [&dname, slat, slng, sname] — origin defaults to here;
 *  - Android: no app → market://details?id=com.nhn.android.nmap.
 * A sentence has a name, not coordinates, and we have no geocoder that may be shown with Naver, so a route sentence opens
 * Naver's own search for the destination and remembers the travel mode for the screen; routeUri() is ready for coordinates.
 */
object MapJob {
    const val PACKAGE = "com.nhn.android.nmap"
    const val STORE = "market://details?id=$PACKAGE"
    const val STORE_WEB = "https://play.google.com/store/apps/details?id=$PACKAGE"

    enum class Kind { SEARCH, BUS, ROUTE }
    enum class Mode(val path: String, val korean: String) {
        PUBLIC("public", "대중교통"), CAR("car", "자동차"), WALK("walk", "걷기"), BICYCLE("bicycle", "자전거")
    }

    data class Req(val kind: Kind, val query: String, val mode: Mode?)

    /** Words that make the home box pick the map job (Picker). */
    val WORDS = listOf("지도", "길찾기", "길 찾기", "가는 길", "가는 법", "어떻게 가", "가려면", "근처", "주변", "버스", "지하철", "위치 알려", "어디 있어", "어디에 있어")

    private val MODE_WORDS = listOf(
        Mode.PUBLIC to listOf("대중교통", "지하철", "전철", "버스로"),
        Mode.CAR to listOf("차로", "자동차", "운전", "택시"),
        Mode.WALK to listOf("걸어서", "걷기", "도보", "걸어"),
        Mode.BICYCLE to listOf("자전거"),
    )
    private val ROUTE_WORDS = listOf("가는 길", "가는 법", "어떻게 가", "가려면", "길찾기", "길 찾기", "까지")

    /** Request words removed from the query so Naver gets the place name; order matters (longest first). */
    private val FILLER = listOf("길찾기", "길 찾기", "가는 길", "가는 법", "어떻게 가", "가려면", "알려 줘", "알려줘", "알려 주세요",
        "보여 줘", "보여줘", "찾아 줘", "찾아줘", "지도에서", "지도로", "지도", "대중교통으로", "대중교통", "자동차로", "차로", "운전해서",
        "택시로", "걸어서", "도보로", "자전거로", "지하철로", "전철로", "버스로", "위치 알려", "어디에 있어", "어디 있어", "까지", "?", "요")

    fun parse(text: String): Req {
        val t = text.trim()
        val mode = MODE_WORDS.firstOrNull { (_, ws) -> ws.any { it in t } }?.first
        val busNo = Regex("(\\d{1,4}(?:-\\d{1,2})?)\\s*번?\\s*버스|버스\\s*(\\d{1,4}(?:-\\d{1,2})?)\\s*번?").find(t)
        if (busNo != null) return Req(Kind.BUS, busNo.groupValues.drop(1).first { it.isNotEmpty() }, null)
        var q = t
        FILLER.forEach { q = q.replace(it, " ") }
        q = q.replace(Regex("\\s+"), " ").trim().trimEnd('에', '로', ',', '.').trim()
        val route = ROUTE_WORDS.any { it in t } || mode != null
        return Req(if (route) Kind.ROUTE else Kind.SEARCH, q.ifEmpty { t }, if (route) (mode ?: Mode.PUBLIC) else null)
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The link opened now: search (also for ROUTE, see class note) or bus search. */
    fun uri(r: Req, appname: String): String = when (r.kind) {
        Kind.BUS -> "nmap://search/bus?query=${enc(r.query)}&appname=${enc(appname)}"
        else -> "nmap://search?query=${enc(r.query)}&appname=${enc(appname)}"
    }

    /** Route with known destination coordinates (origin = current location, the page's default). */
    fun routeUri(mode: Mode, dlat: Double, dlng: Double, dname: String, appname: String): String =
        "nmap://route/${mode.path}?dlat=$dlat&dlng=$dlng&dname=${enc(dname)}&appname=${enc(appname)}"

    fun why(r: Req): String = when (r.kind) {
        Kind.BUS -> "${r.query}번 버스를 네이버 지도에서 찾아요"
        Kind.SEARCH -> "${Josa.after("‘${r.query}’", "을를")} 네이버 지도에서 찾아요"
        Kind.ROUTE -> "${Josa.after("‘${r.query}’", "을를")} 찾은 뒤 네이버 지도의 길찾기에서 ${Josa.after(r.mode!!.korean, "을를")} 골라요"
    }
}
