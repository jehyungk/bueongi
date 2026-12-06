package local.underline.phoneai

import org.junit.Assert.assertEquals
import org.junit.Test

class JosaTest {
    @Test fun particleFollowsTheLastSound() {
        assertEquals("‘스톱워치’를", Josa.after("‘스톱워치’", "을를"))
        assertEquals("‘버튼’을", Josa.after("‘버튼’", "을를"))
        assertEquals("‘강남역’이", Josa.after("‘강남역’", "이가"))
        assertEquals("서울로", Josa.after("서울", "으로로"))
        assertEquals("부산으로", Josa.after("부산", "으로로"))
        assertEquals("1로", Josa.after("1", "으로로"))      // 일: final ㄹ
        assertEquals("3으로", Josa.after("3", "으로로"))    // 삼
        assertEquals("photo.jpg를", Josa.after("photo.jpg", "을를"))   // cannot tell: vowel form
    }

    @Test fun bothFormsInAFinishedLineAreSettled() {
        assertEquals("뒤 화면에서 ‘스톱워치’를 누를게요", Josa.fix("뒤 화면에서 ‘스톱워치’을(를) 누를게요"))
        assertEquals("‘닫기’가 안 보임", Josa.fix("‘닫기’이(가) 안 보임"))
        assertEquals("통역 모델을 claude-sonnet-5-5로 바꿀까요?", Josa.fix("통역 모델을 claude-sonnet-5-5(으)로 바꿀까요?"))
        assertEquals("모델을 opus(으)로 바꿀까요?", Josa.fix("모델을 opus(으)로 바꿀까요?"))   // Latin end: left as it was
        assertEquals("길에서 대중교통을 골라요", Josa.fix("길에서 대중교통을(를) 골라요"))
        assertEquals("말 그대로", Josa.fix("말 그대로"))
    }

    @Test fun controlAndMapLinesReadNaturally() {
        assertEquals("뒤 화면에서 ‘스톱워치’를 누를게요", Control.describe(Control.Action(Control.Kind.CLICK, "스톱워치")))
        assertEquals("‘강남역’을 네이버 지도에서 찾아요", MapJob.why(MapJob.Req(MapJob.Kind.SEARCH, "강남역", null)))
    }
}
