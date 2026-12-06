package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Things to try, and asking where before opening the map. */
class SuggestTest {
    // 3.9: the first three, then call, order, booking.
    @Test fun theSixSentences() = assertEquals(listOf("길 찾아 줘", "영어 통역해 줘", "이거 뭐야?", "가게에 전화해서 물어봐 줘", "배달 주문해 줘", "식당 예약해 줘"), Suggest.CHIPS)

    @Test fun aWayRequestWithoutAPlaceAsksWhere() {
        listOf("길 찾아 줘", "길 찾아줘", "지도", "지도 보여 줘", "길 좀 알려 줘", "길찾기").forEach { assertTrue(it, Suggest.asksWhere(it)) }
        listOf("강남역 가는 길", "서울역까지 길 찾아 줘", "영어 통역해 줘", "이거 뭐야?", "오늘 날씨", "").forEach { assertFalse(it, Suggest.asksWhere(it)) }
    }

    @Test fun theNextSentenceBecomesAWayTheRouterReads() {
        assertEquals("강남역 가는 길", Suggest.wayTo("강남역"))
        assertEquals("route", MapRouter.route(Suggest.wayTo("강남역"), "local.underline.phoneai").job)
        assertEquals("강남역", MapRouter.place(Suggest.wayTo("강남역")))
        assertEquals("transit", MapRouter.route(Suggest.wayTo("버스로 강남역"), "local.underline.phoneai").job)
    }

    /** Particles follow the last syllable ("길찾기를", "네이버 지도가", "사진을"). */
    @Test fun particlesFollowTheWord() {
        assertEquals("네이버 지도가", Ui.josa("네이버 지도", "이가"))
        assertEquals("길찾기를", Ui.josa("길찾기", "을를"))
        assertEquals("사진을", Ui.josa("사진", "을를"))
        assertEquals("책은", Ui.josa("책", "은는"))
        assertEquals("서울로", Ui.josa("서울", "으로로"))
        assertEquals("부산으로", Ui.josa("부산", "으로로"))
        assertEquals("photo.jpg를", Ui.josa("photo.jpg", "을를"))
    }

    @Test fun thePersonCanDropIt() {
        assertTrue(Suggest.dropsIt("아니 됐어"))
        assertFalse(Suggest.dropsIt("강남역"))
    }

    @Test fun theChipsGoWhereTheyShould() {
        assertEquals(Picker.Job.INTERPRET, Picker.pick(Suggest.CHIPS[1]).job)
        assertEquals(Picker.Job.CAMERA, Picker.pick(Suggest.CHIPS[2]).job)
        assertTrue(Suggest.asksWhere(Suggest.CHIPS[0]))   // handled before the picker: the app asks where first
        assertEquals("가게", CallHelper.parse(Suggest.CHIPS[3])?.who)
        assertTrue(Errand.asks(Suggest.CHIPS[4]) && Errand.asks(Suggest.CHIPS[5]))
    }
}
